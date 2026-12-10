package com.apgift.personalization.bulk;

import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.CategorySnapshot;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.response.PageResponse;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.personalization.bulk.BulkInquiryDtos.BulkInquiryRequest;
import com.apgift.delivery.api.DeliveryValidationService;
import com.apgift.personalization.bulk.BulkInquiryDtos.BulkInquiryRules;
import com.apgift.personalization.bulk.BulkInquiryDtos.BulkInquiryView;
import com.apgift.personalization.cart.Cart;
import com.apgift.personalization.cart.CartAccess;
import com.apgift.personalization.cart.CartFileService;
import com.apgift.personalization.cart.CartService;
import com.apgift.personalization.config.PersonalizationProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bulk purchase inquiry drafts and submission (C05.6). Guests can prepare a draft in their cart; submitting needs
 * a customer login. No discount, price or availability is calculated: the owner (Module 5) reviews and quotes.
 */
@Service
public class BulkInquiryService {

    private static final int MAX_DRAFTS_PER_CART = 5;

    private final BulkInquiryRepository inquiries;
    private final CartService carts;
    private final CartAccess access;
    private final CartFileService files;
    private final CatalogLookupService catalog;
    private final PersonalizationProperties properties;
    private final BusinessTime businessTime;
    private final AuditLogService auditLog;
    private final Clock clock;
    private final DeliveryValidationService delivery;

    public BulkInquiryService(BulkInquiryRepository inquiries, CartService carts, CartAccess access,
            CartFileService files, CatalogLookupService catalog, PersonalizationProperties properties,
            BusinessTime businessTime, AuditLogService auditLog, Clock clock, DeliveryValidationService delivery) {
        this.inquiries = inquiries;
        this.carts = carts;
        this.access = access;
        this.files = files;
        this.catalog = catalog;
        this.properties = properties;
        this.businessTime = businessTime;
        this.auditLog = auditLog;
        this.clock = clock;
        this.delivery = delivery;
    }

    public BulkInquiryRules rules() {
        boolean sundays = delivery.sundayDeliveries();
        return new BulkInquiryRules(properties.bulkMinQuantity(), earliestDate(sundays),
                properties.minLeadWorkingDays(), sundays);
    }

    @Transactional
    public List<BulkInquiryView> list(HttpServletRequest request, HttpServletResponse response) {
        Cart cart = carts.resolve(request, response, false).cart();
        Long customer = access.customerIdOrNull();
        if (cart == null && customer == null) {
            return List.of();
        }
        return inquiries.findVisible(cart == null ? -1L : cart.getId(), customer).stream().map(this::view).toList();
    }

    @Transactional
    public BulkInquiryView get(HttpServletRequest request, HttpServletResponse response, UUID id) {
        return view(visible(request, response, id));
    }

    @Transactional
    public BulkInquiryView create(HttpServletRequest request, HttpServletResponse response, BulkInquiryRequest body) {
        access.assertSameSite(request);
        Cart cart = carts.resolve(request, response, true).cart();
        if (inquiries.countByCartIdAndStatus(cart.getId(), BulkInquiry.Status.DRAFT) >= MAX_DRAFTS_PER_CART) {
            throw new BusinessRuleException("BULK_DRAFT_LIMIT", "You already have " + MAX_DRAFTS_PER_CART
                    + " inquiry drafts. Submit or delete one first.");
        }
        BulkInquiry inquiry = new BulkInquiry(cart.getId(), Instant.now(clock));
        apply(cart, inquiry, body);
        return view(inquiries.save(inquiry));
    }

    @Transactional
    public BulkInquiryView update(HttpServletRequest request, HttpServletResponse response, UUID id,
            BulkInquiryRequest body) {
        access.assertSameSite(request);
        Cart cart = carts.resolve(request, response, true).cart();
        BulkInquiry inquiry = draftOf(cart, id);
        apply(cart, inquiry, body);
        return view(inquiry);
    }

    @Transactional
    public void delete(HttpServletRequest request, HttpServletResponse response, UUID id) {
        access.assertSameSite(request);
        Cart cart = carts.resolve(request, response, true).cart();
        inquiries.delete(draftOf(cart, id));
    }

    /** Submits a draft for owner review. Needs a customer login (401 LOGIN_REQUIRED for guests). */
    @Transactional
    public BulkInquiryView submit(HttpServletRequest request, HttpServletResponse response, UUID id) {
        access.assertSameSite(request);
        long customer = access.requireCustomer();
        Cart cart = carts.resolve(request, response, true).cart();
        BulkInquiry inquiry = draftOf(cart, id);
        requireComplete(inquiry);
        Instant now = Instant.now(clock);
        String reference = "AP-B-%d-%04d".formatted(businessTime.today().getYear(), inquiries.nextReferenceNumber());
        inquiry.submit(customer, reference, now);
        auditLog.record("BULK_INQUIRY_SUBMITTED", "bulk_inquiry", reference, Map.of("quantity", inquiry.getQuantity()));
        return view(inquiry);
    }

    // ----- owner (read-only; Module 5 owns quotations)

    @Transactional(readOnly = true)
    public PageResponse<BulkInquiryView> ownerList(BulkInquiry.Status status, int page, int size) {
        var result = inquiries.findByStatus(status == null ? BulkInquiry.Status.SUBMITTED : status,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                        Sort.by(Sort.Direction.DESC, "submittedAt", "updatedAt")));
        return PageResponse.from(result.map(this::view));
    }

    @Transactional(readOnly = true)
    public BulkInquiryView ownerGet(UUID id) {
        return inquiries.findByPublicId(id).filter(i -> i.getStatus() == BulkInquiry.Status.SUBMITTED)
                .map(this::view).orElseThrow(BulkInquiryService::notFound);
    }

    // ----- helpers

    private BulkInquiry visible(HttpServletRequest request, HttpServletResponse response, UUID id) {
        Cart cart = carts.resolve(request, response, false).cart();
        Long customer = access.customerIdOrNull();
        return inquiries.findByPublicId(id).filter(i -> (cart != null && i.getStatus() == BulkInquiry.Status.DRAFT
                && i.getCartId().equals(cart.getId())) || (customer != null && customer.equals(i.getCustomerUserId())))
                .orElseThrow(BulkInquiryService::notFound);
    }

    private BulkInquiry draftOf(Cart cart, UUID id) {
        BulkInquiry inquiry = inquiries.findByPublicId(id).filter(i -> i.getCartId().equals(cart.getId()))
                .orElseThrow(BulkInquiryService::notFound);
        if (inquiry.getStatus() != BulkInquiry.Status.DRAFT) {
            throw new ApiException(HttpStatus.CONFLICT, "BULK_INQUIRY_SUBMITTED",
                    "This inquiry was already submitted and can no longer be changed.");
        }
        return inquiry;
    }

    private void apply(Cart cart, BulkInquiry inquiry, BulkInquiryRequest body) {
        String phone = null;
        if (CartServiceText.has(body.contactPhone())) {
            phone = ContactNormalizer.phone(body.contactPhone());
            if (phone == null) {
                throw new BusinessRuleException("INVALID_PHONE", "Enter a valid Sri Lankan phone number.");
            }
        }
        Long categoryId = null;
        if (body.categoryId() != null) {
            categoryId = catalog.findCategory(body.categoryId()).filter(CategorySnapshot::active)
                    .map(CategorySnapshot::id).orElseThrow(() -> new BusinessRuleException("CATEGORY_NOT_FOUND",
                            "Choose a product category."));
        }
        if (body.preferredDate() != null && body.preferredDate().isBefore(businessTime.today())) {
            throw new BusinessRuleException("INVALID_PREFERRED_DATE", "The preferred date cannot be in the past.");
        }
        inquiry.update(CartServiceText.trim(body.organizationName()), ContactNormalizer.email(
                CartServiceText.trim(body.contactEmail())), phone, categoryId,
                CartServiceText.trim(body.requestedProducts()), body.quantity(), body.preferredDate(),
                CartServiceText.trim(body.deliveryArea()), Money.of(body.budget()),
                CartServiceText.trim(body.requirements()), files.requireOwnedFile(cart, body.referenceImageId()),
                Instant.now(clock));
    }

    private void requireComplete(BulkInquiry inquiry) {
        if (inquiry.getOrganizationName() == null || inquiry.getContactEmail() == null
                || inquiry.getContactPhone() == null || inquiry.getCategoryId() == null
                || inquiry.getRequestedProducts() == null || inquiry.getQuantity() == null
                || inquiry.getPreferredDate() == null || inquiry.getDeliveryArea() == null) {
            throw new BusinessRuleException("BULK_INQUIRY_INCOMPLETE", "Complete the required fields before submitting.");
        }
        if (inquiry.getQuantity() < properties.bulkMinQuantity()) {
            throw new BusinessRuleException("BULK_QUANTITY_TOO_LOW",
                    "Bulk inquiries start at " + properties.bulkMinQuantity() + " items.");
        }
        boolean sundays = delivery.sundayDeliveries();
        if (inquiry.getPreferredDate().isBefore(earliestDate(sundays))
                || (!sundays && inquiry.getPreferredDate().getDayOfWeek() == DayOfWeek.SUNDAY)) {
            throw new BusinessRuleException("INVALID_PREFERRED_DATE", "Choose a date at least "
                    + properties.minLeadWorkingDays() + " working days ahead."
                    + (sundays ? "" : " Sundays are unavailable."));
        }
    }

    /**
     * Earliest preferred date: the given number of working days after today, Sundays excluded unless the owner has
     * turned Sunday deliveries on (Module 8 setting). Public holidays and owner-blocked dates are Module 8's delivery
     * calendar; the owner confirms feasibility on review.
     */
    LocalDate earliestDate(boolean sundayDeliveries) {
        LocalDate date = businessTime.today();
        int counted = 0;
        while (counted < properties.minLeadWorkingDays()) {
            date = date.plusDays(1);
            if (sundayDeliveries || date.getDayOfWeek() != DayOfWeek.SUNDAY) {
                counted++;
            }
        }
        while (!sundayDeliveries && date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.plusDays(1);
        }
        return date;
    }

    private BulkInquiryView view(BulkInquiry i) {
        String categoryName = i.getCategoryId() == null ? null
                : catalog.findCategory(i.getCategoryId()).map(CategorySnapshot::name).orElse(null);
        return new BulkInquiryView(i.getPublicId(), i.getReference(), i.getStatus().name(), i.getOrganizationName(),
                i.getContactEmail(), i.getContactPhone(), i.getCategoryId(), categoryName, i.getRequestedProducts(),
                i.getQuantity(), i.getPreferredDate(), i.getDeliveryArea(), Money.of(i.getBudget()),
                i.getRequirements(), files.ref(i.getReferenceFileId()), i.getSubmittedAt(), i.getUpdatedAt());
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "BULK_INQUIRY_NOT_FOUND", "This inquiry was not found.");
    }

    /** Small text helpers. */
    private static final class CartServiceText {
        static boolean has(String value) {
            return value != null && !value.isBlank();
        }

        static String trim(String value) {
            return has(value) ? value.trim() : null;
        }
    }
}
