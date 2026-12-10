package com.apgift.delivery.tracking;

import com.apgift.accounts.messaging.SmsSender;
import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.Actor;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.ratelimit.RateLimitExceededException;
import com.apgift.common.ratelimit.RateLimiter;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.SecureTokens;
import com.apgift.delivery.config.TrackingProperties;
import com.apgift.delivery.record.Delivery;
import com.apgift.delivery.record.DeliveryEvent;
import com.apgift.delivery.record.DeliveryEventRepository;
import com.apgift.delivery.record.DeliveryRepository;
import com.apgift.delivery.record.DeliveryStatus;
import com.apgift.delivery.tracking.TrackingDtos.AccessResponse;
import com.apgift.delivery.tracking.TrackingDtos.CourierInfo;
import com.apgift.delivery.tracking.TrackingDtos.LookupResponse;
import com.apgift.delivery.tracking.TrackingDtos.TrackingEvent;
import com.apgift.delivery.tracking.TrackingDtos.TrackingItem;
import com.apgift.delivery.tracking.TrackingDtos.TrackingView;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderQueryService;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Secure order tracking (C11). Order reference plus phone number only start a verification: a six-digit code is sent
 * through Module 1's {@link SmsSender} to the phone number stored on the order, and only the right code gives a
 * short-lived, order-scoped tracking authorization. Answers are identical whether or not the details matched, codes
 * are stored as HMACs, attempts and lookups are rate limited, and the signed-in customer who owns the order (or the
 * owner) can open tracking without a code.
 */
@Service
public class TrackingService {

    static final int CODE_LENGTH = 6;
    private static final Pattern REFERENCE = Pattern.compile("[A-Z0-9-]{4,30}");
    private static final String GENERIC = "If the order reference and phone number match an order, we sent a"
            + " 6-digit code to the phone number on that order. It expires in 10 minutes.";

    private final TrackingVerificationRepository verifications;
    private final TrackingTokenRepository tokens;
    private final OrderQueryService orders;
    private final DeliveryRepository deliveries;
    private final DeliveryEventRepository events;
    private final PaymentObligationService payments;
    private final com.apgift.delivery.courier.CourierRepository couriers;
    private final SmsSender sms;
    private final RateLimiter limiter;
    private final TrackingProperties props;
    private final BusinessTime time;
    private final AuditLogService audit;
    private final byte[] hmacKey;

    public TrackingService(TrackingVerificationRepository verifications, TrackingTokenRepository tokens,
            OrderQueryService orders, DeliveryRepository deliveries, DeliveryEventRepository events,
            PaymentObligationService payments, com.apgift.delivery.courier.CourierRepository couriers, SmsSender sms, RateLimiter limiter, TrackingProperties props,
            BusinessTime time, AuditLogService audit, SecretKey jwtSigningKey) {
        this.verifications = verifications;
        this.tokens = tokens;
        this.orders = orders;
        this.deliveries = deliveries;
        this.events = events;
        this.payments = payments;
        this.couriers = couriers;
        this.sms = sms;
        this.limiter = limiter;
        this.props = props;
        this.time = time;
        this.audit = audit;
        // separate key derived from the server secret, as in Module 1 phone verification
        this.hmacKey = SecureTokens.hmacSha256Hex(jwtSigningKey.getEncoded(), "ap-gift:order-tracking:v1")
                .getBytes(StandardCharsets.UTF_8);
    }

    /** Step 1: reference + phone. Always the same answer; a code is sent only when both match the order. */
    @Transactional(noRollbackFor = RateLimitExceededException.class)
    public LookupResponse lookup(String rawReference, String rawPhone, String clientIp) {
        String reference = normalizeReference(rawReference);
        String ip = clientIp == null ? "unknown" : clientIp;
        limiter.consume("tracking-lookup-ip", ip, props.lookupsPerIpPer15Min(), Duration.ofMinutes(15),
                "TOO_MANY_TRACKING_LOOKUPS", "Too many tracking requests. Please try again later.");
        limiter.consume("tracking-lookup-ref", reference, props.lookupsPerReferencePerHour(), Duration.ofHours(1),
                "TOO_MANY_TRACKING_LOOKUPS", "Too many tracking requests. Please try again later.");
        if (!sms.available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SMS_PROVIDER_NOT_CONFIGURED",
                    "Order tracking verification is not available yet. Please sign in to see your orders, or"
                            + " contact the shop.");
        }
        String phone = ContactNormalizer.phone(rawPhone);
        if (phone == null) {
            throw new BusinessRuleException("INVALID_PHONE", "Enter a valid Sri Lankan phone number.");
        }
        Optional<OrderSummary> order = orders.findByReference(reference);
        String orderPhone = order.map(o -> ContactNormalizer.phone(o.customerPhone())).orElse(null);
        boolean matched = orderPhone != null && SecureTokens.constantTimeEquals(orderPhone, phone);
        Instant now = time.now();
        TrackingVerification v = verifications.save(new TrackingVerification(reference,
                matched ? order.get().orderId() : null, matched, props.maxAttempts(), now,
                now.plus(props.codeLifetime()), ip));
        if (matched) {
            String code = SecureTokens.numericCode(CODE_LENGTH);
            v.setCodeHash(hash(v, code));
            sms.send(orderPhone, "Your AP Gift order tracking code for " + reference + " is " + code
                    + ". It expires in 10 minutes. Do not share it.");
            audit.record("TRACKING_CODE_SENT", "ORDER", order.get().orderId(), Map.of("reference", reference));
        }
        verifications.saveAndFlush(v);
        return new LookupResponse(v.getId(), v.getExpiresAt(), CODE_LENGTH, sms.channel().name(), GENERIC);
    }

    /** Step 2: the code. Wrong codes count; a lookup that did not match can never succeed. */
    @Transactional(noRollbackFor = ApiException.class)
    public AccessResponse confirm(UUID verificationId, String rawCode, String clientIp) {
        limiter.consume("tracking-confirm-ip", clientIp == null ? "unknown" : clientIp, props.confirmsPerIpPer15Min(),
                Duration.ofMinutes(15), "TOO_MANY_TRACKING_ATTEMPTS", "Too many attempts. Please try again later.");
        Instant now = time.now();
        TrackingVerification v = verifications.lockById(verificationId).orElseThrow(TrackingService::expired);
        if (v.getConsumedAt() != null || !now.isBefore(v.getExpiresAt())) {
            throw expired();
        }
        if (v.getAttempts() >= v.getMaxAttempts()) {
            throw new RateLimitExceededException("VERIFICATION_LOCKED", "Too many wrong codes. Start again.", 1);
        }
        String code = rawCode == null ? "" : rawCode.replaceAll("\\s", "");
        boolean ok = v.isPhoneMatched() && v.getCodeHash() != null
                && SecureTokens.constantTimeEquals(hash(v, code), v.getCodeHash());
        if (!ok) {
            v.recordFailedAttempt();
            verifications.saveAndFlush(v);
            int remaining = v.getMaxAttempts() - v.getAttempts();
            if (remaining <= 0) {
                throw new RateLimitExceededException("VERIFICATION_LOCKED", "Too many wrong codes. Start again.", 1);
            }
            throw new BusinessRuleException("VERIFICATION_CODE_INVALID",
                    "The code is incorrect. " + remaining + (remaining == 1 ? " attempt" : " attempts") + " left.");
        }
        v.consume(now);
        verifications.saveAndFlush(v);
        String token = SecureTokens.urlToken(32);
        Instant expires = now.plus(props.accessLifetime());
        tokens.save(new TrackingToken(SecureTokens.sha256Hex(token), v.getOrderId(), v.getOrderReference(), now,
                expires));
        audit.record("TRACKING_VERIFIED", "ORDER", v.getOrderId(), Map.of("reference", v.getOrderReference()));
        return new AccessResponse(v.getOrderReference(), token, expires);
    }

    /** Step 3: tracking details with a valid tracking token, or as the signed-in owner of the order. */
    @Transactional(readOnly = true)
    public TrackingView view(String rawReference, String token) {
        String reference = normalizeReference(rawReference);
        Instant now = time.now();
        Instant accessExpires = null;
        OrderSummary order = null;
        if (token != null && !token.isBlank()) {
            var t = tokens.findById(SecureTokens.sha256Hex(token.trim()))
                    .filter(x -> x.getOrderReference().equals(reference) && now.isBefore(x.getExpiresAt()));
            if (t.isPresent()) {
                accessExpires = t.get().getExpiresAt();
                order = orders.findById(t.get().getOrderId()).orElse(null);
            }
        }
        if (order == null) {
            Actor actor = AuditLogService.currentActor();
            if (actor.userId() != null) {
                Optional<OrderSummary> o = orders.findByReference(reference);
                if (o.isPresent() && ("OWNER".equals(actor.role()) || o.get().customerId() == actor.userId())) {
                    order = o.get();
                }
            }
        }
        if (order == null) {
            // same answer for unknown orders, other people's orders and expired authorizations
            throw new ApiException(HttpStatus.FORBIDDEN, "TRACKING_VERIFICATION_REQUIRED",
                    "Verify your phone number to see this order's tracking details.");
        }
        return build(order, accessExpires);
    }

    private TrackingView build(OrderSummary o, Instant accessExpires) {
        Delivery d = deliveries.findByOrderId(o.orderId()).orElse(null);
        List<TrackingEvent> timeline = new ArrayList<>();
        orders.customerTimeline(o.orderId()).forEach(t -> timeline.add(new TrackingEvent("ORDER", t.status(),
                t.label(), t.note(), t.at())));
        if (d != null) {
            for (DeliveryEvent e : events.findByDeliveryIdOrderByOccurredAtAscIdAsc(d.getId())) {
                if (e.isCustomerVisible()) {
                    DeliveryStatus s = e.getToStatus();
                    timeline.add(new TrackingEvent("DELIVERY", s == null ? null : s.name(),
                            e.getType() == DeliveryEvent.Type.STATUS_CHANGED && s != null ? s.label()
                                    : "Delivery update", e.getCustomerMessage(), e.getOccurredAt()));
                }
            }
        }
        timeline.sort(Comparator.comparing(TrackingEvent::at));
        boolean closed = "CANCELLED".equals(o.status()) || "DECLINED".equals(o.status());
        DeliveryStatus status = d == null ? (closed ? DeliveryStatus.CANCELLED : o.confirmedDeliveryDate() == null
                ? DeliveryStatus.PENDING : DeliveryStatus.SCHEDULED)
                : closed && d.getHandedOverAt() == null && !DeliveryStatus.TERMINAL.contains(d.getStatus())
                        ? DeliveryStatus.CANCELLED : d.getStatus();
        CourierInfo courier = d == null || d.getHandedOverAt() == null || d.getCourierName() == null ? null
                : new CourierInfo(d.getCourierName(), d.getTrackingReference(), trackingUrl(d),
                        d.getHandedOverAt());
        var payment = payments.summaryForOrder(o.orderId(), o.reference());
        var zone = time.zone();
        return new TrackingView(o.reference(), o.orderType(), o.placedAt() == null ? null
                : o.placedAt().atZone(zone).toLocalDate(),
                o.lines().stream().map(l -> new TrackingItem(l.title(), l.quantity())).toList(), o.status(),
                label(o.status()), payment.status().name(), o.paymentMethod(),
                o.deliveryAreaId() == null ? null : status.name(), o.deliveryAreaId() == null ? null : status.label(),
                o.deliveryAreaName(), o.requestedDeliveryDate(),
                d != null && d.getConfirmedDate() != null ? d.getConfirmedDate() : o.confirmedDeliveryDate(), courier,
                d == null ? null : d.getCustomerMessage(), d == null ? null : d.getDeliveredAt(), timeline,
                accessExpires);
    }

    /** Courier tracking link from the owner's template; null when the courier has none. */
    private String trackingUrl(Delivery d) {
        if (d.getCourierId() == null || d.getTrackingReference() == null) {
            return null;
        }
        return couriers.findById(d.getCourierId()).map(c -> c.getTrackingUrl())
                .filter(u -> u != null && u.contains("{reference}"))
                .map(u -> u.replace("{reference}", java.net.URLEncoder.encode(d.getTrackingReference(),
                        StandardCharsets.UTF_8)))
                .orElse(null);
    }

    private String hash(TrackingVerification v, String code) {
        return SecureTokens.hmacSha256Hex(hmacKey, v.getId() + ":" + v.getOrderReference() + ":" + code);
    }

    static String normalizeReference(String raw) {
        String ref = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!REFERENCE.matcher(ref).matches()) {
            throw new BusinessRuleException("INVALID_ORDER_REFERENCE", "Enter the order reference, for example"
                    + " APG-2026-00125.");
        }
        return ref;
    }

    private static String label(String status) {
        String s = status.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static BusinessRuleException expired() {
        return new BusinessRuleException("VERIFICATION_EXPIRED", "This code has expired. Start the lookup again.");
    }
}
