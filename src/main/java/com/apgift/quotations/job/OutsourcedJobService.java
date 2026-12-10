package com.apgift.quotations.job;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.orders.api.OrderContracts.OrderLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderQueryService;
import com.apgift.personalization.design.DesignApprovalService;
import com.apgift.personalization.design.DesignDtos.DesignSummary;
import com.apgift.quotations.job.JobDtos.CreateJobRequest;
import com.apgift.quotations.job.JobDtos.DesignRef;
import com.apgift.quotations.job.JobDtos.HistoryEntry;
import com.apgift.quotations.job.JobDtos.JobPage;
import com.apgift.quotations.job.JobDtos.JobRow;
import com.apgift.quotations.job.JobDtos.JobSummary;
import com.apgift.quotations.job.JobDtos.JobView;
import com.apgift.quotations.job.JobDtos.ProviderRef;
import com.apgift.quotations.job.JobDtos.UpdateJobRequest;
import com.apgift.quotations.provider.ServiceProvider;
import com.apgift.quotations.provider.ServiceProviderRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Internal and outsourced preparation jobs (A09). Rules:
 * <ul>
 *   <li>Jobs belong to an open order; MUG_PRINTING and CAKE_PREPARATION need an active external provider.</li>
 *   <li>Only MUG_DESIGN (internal artwork) may start before the order is confirmed.</li>
 *   <li>Design-dependent jobs (mug printing) start only when Module 3 reports the item's current design as
 *       approved; the approved version is stored on the job.</li>
 *   <li>Actual costs are recorded once; estimated costs can change until the job is closed.</li>
 * </ul>
 */
@Service
public class OutsourcedJobService {

    private static final Set<String> CONFIRMED_STAGE = Set.of("CONFIRMED", "PREPARING", "READY_FOR_DISPATCH",
            "DISPATCHED", "COMPLETED");
    private static final Set<String> CLOSED_ORDER = Set.of("CANCELLED", "DECLINED");

    private final OutsourcedJobRepository jobs;
    private final JobStatusHistoryRepository history;
    private final ServiceProviderRepository providers;
    private final OrderQueryService orders;
    private final DesignApprovalService designs;
    private final BusinessTime time;
    private final AuditLogService audit;

    public OutsourcedJobService(OutsourcedJobRepository jobs, JobStatusHistoryRepository history,
            ServiceProviderRepository providers, OrderQueryService orders, DesignApprovalService designs,
            BusinessTime time, AuditLogService audit) {
        this.jobs = jobs;
        this.history = history;
        this.providers = providers;
        this.orders = orders;
        this.designs = designs;
        this.time = time;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public JobPage list(String q, JobType type, String status, LocalDate dueOn, String orderReference, int page,
            int size) {
        LocalDate today = time.today();
        Map<Long, ProviderRef> providerRefs = providerRefs();
        List<OutsourcedJob> list = jobs.findAllByOrderByDueDateAscIdAsc();
        Map<String, DesignSummary> designsByItem = designs.findBySubjects(DesignApprovalService.SUBJECT_ORDER_ITEM,
                list.stream().map(OutsourcedJob::getOrderItemReference).filter(r -> r != null).distinct().toList());
        List<JobRow> all = list.stream().map(j -> row(j, providerRefs, today, designsByItem)).toList();
        String needle = q == null || q.isBlank() ? null : q.trim().toLowerCase();
        Predicate<JobRow> filter = r -> (needle == null || r.reference().toLowerCase().contains(needle)
                || r.orderReference().toLowerCase().contains(needle) || r.title().toLowerCase().contains(needle)
                || r.provider() != null && r.provider().name().toLowerCase().contains(needle))
                && (type == null || r.jobType().equals(type.name()))
                && (orderReference == null || orderReference.isBlank() || r.orderReference().equals(orderReference))
                && (dueOn == null || r.dueDate().equals(dueOn))
                && matchesStatus(r, status);
        List<JobRow> filtered = all.stream().filter(filter).toList();
        int s = Math.min(Math.max(size, 1), 100);
        int p = Math.max(page, 0);
        int from = Math.min(p * s, filtered.size());
        List<JobRow> content = filtered.subList(from, Math.min(from + s, filtered.size()));
        JobSummary summary = new JobSummary(
                all.stream().filter(r -> r.status().equals("PENDING")).count(),
                all.stream().filter(r -> r.displayStatus().equals("AWAITING_DESIGN_APPROVAL")).count(),
                all.stream().filter(r -> r.status().equals("IN_PROGRESS")).count(),
                all.stream().filter(JobRow::overdue).count());
        return new JobPage(content, p, s, filtered.size(), (filtered.size() + s - 1) / s, summary);
    }

    private static boolean matchesStatus(JobRow r, String status) {
        if (status == null || status.isBlank()) {
            return true;
        }
        return switch (status.trim().toUpperCase()) {
            case "OVERDUE" -> r.overdue();
            case "OPEN" -> r.status().equals("PENDING") || r.status().equals("IN_PROGRESS");
            case "AWAITING_DESIGN_APPROVAL" -> r.displayStatus().equals("AWAITING_DESIGN_APPROVAL");
            default -> r.status().equalsIgnoreCase(status.trim());
        };
    }

    @Transactional(readOnly = true)
    public JobView get(long id) {
        return view(require(id));
    }

    @Transactional(readOnly = true)
    public List<JobRow> forOrder(long orderId) {
        LocalDate today = time.today();
        Map<Long, ProviderRef> refs = providerRefs();
        return jobs.findByOrderIdOrderByIdAsc(orderId).stream().map(j -> row(j, refs, today)).toList();
    }

    // ------------------------------------------------------------------ commands

    @Transactional
    public JobView create(CreateJobRequest r, long ownerId) {
        OrderSummary order = orders.requireByReference(r.orderReference().trim());
        if (CLOSED_ORDER.contains(order.status()) || "COMPLETED".equals(order.status())) {
            throw new BusinessRuleException("ORDER_CLOSED", "Jobs cannot be added to a closed order.");
        }
        OrderLine line = null;
        if (r.orderItemReference() != null && !r.orderItemReference().isBlank()) {
            line = order.lines().stream().filter(l -> l.itemReference().equals(r.orderItemReference().trim()))
                    .findFirst().orElseThrow(() -> new BusinessRuleException("ORDER_ITEM_NOT_FOUND",
                            "This item does not belong to order " + order.reference() + "."));
        }
        JobType type = r.jobType();
        boolean designRequired = type.designApprovalRequired()
                || line != null && line.designRequired() && type != JobType.MUG_DESIGN;
        if (designRequired && line == null) {
            throw new BusinessRuleException("ORDER_ITEM_REQUIRED",
                    "Choose the personalized item this job prints, so its design approval can be checked.");
        }
        Long providerId = providerFor(type, r.providerId());
        LocalDate due = validateDue(r.dueDate(), order, true);
        String title = r.title() == null || r.title().isBlank() ? defaultTitle(type, line) : r.title().trim();
        OutsourcedJob job = new OutsourcedJob(nextReference(), order.orderId(), order.reference(),
                line == null ? null : line.itemReference(), type, designRequired);
        job.edit(title, blank(r.description()), providerId, r.quantity() == null
                ? (line == null ? 1 : line.quantity()) : r.quantity(), due, money(r.estimatedCost()));
        jobs.saveAndFlush(job);
        Instant now = time.now();
        history.save(new JobStatusHistory(job.getId(), null, JobStatus.PENDING,
                r.note() == null || r.note().isBlank() ? "Job created." : r.note().trim(), ownerId, now));
        audit.record("JOB_CREATED", "OUTSOURCED_JOB", job.getId(),
                Map.of("reference", job.getReference(), "order", order.reference(), "type", type.name()));
        return view(job);
    }

    @Transactional
    public JobView update(long id, UpdateJobRequest r, long ownerId) {
        OutsourcedJob job = jobs.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Job", id));
        if (r.version() != null && r.version() != job.getVersion()) {
            throw new ConflictException("STALE_DATA", "This job was changed by someone else. Reload and try again.");
        }
        OrderSummary order = orders.requireByReference(job.getOrderReference());
        Instant now = time.now();
        boolean edits = r.title() != null || r.description() != null || r.providerId() != null
                || Boolean.TRUE.equals(r.internal()) || r.quantity() != null || r.dueDate() != null
                || r.estimatedCost() != null;
        if (edits) {
            if (!job.getStatus().isOpen()) {
                throw new BusinessRuleException("JOB_CLOSED", "Completed or cancelled jobs cannot be edited.");
            }
            Long providerId = Boolean.TRUE.equals(r.internal()) ? null
                    : r.providerId() != null ? r.providerId() : job.getProviderId();
            if (Boolean.TRUE.equals(r.internal()) || r.providerId() != null) {
                providerId = providerFor(job.getJobType(), providerId);
            }
            LocalDate due = r.dueDate() == null ? job.getDueDate()
                    : validateDue(r.dueDate(), order, false);
            job.edit(r.title() == null ? job.getTitle() : nonBlank(r.title(), "title"),
                    r.description() == null ? job.getDescription() : blank(r.description()), providerId,
                    r.quantity() == null ? job.getQuantity() : r.quantity(), due,
                    r.estimatedCost() == null ? job.getEstimatedCost() : money(r.estimatedCost()));
        }
        if (r.actualCost() != null) {
            if (job.getStatus() == JobStatus.CANCELLED) {
                throw new BusinessRuleException("JOB_CANCELLED", "Cancelled jobs have no service cost.");
            }
            job.recordActualCost(money(r.actualCost()), now, ownerId);
            audit.record("JOB_ACTUAL_COST_RECORDED", "OUTSOURCED_JOB", job.getId(),
                    Map.of("reference", job.getReference(), "amount", job.getActualCost().toPlainString()));
        }
        if (r.status() != null && r.status() != job.getStatus()) {
            transition(job, r.status(), order, r.note(), ownerId, now);
        }
        jobs.saveAndFlush(job);
        return view(job);
    }

    private void transition(OutsourcedJob job, JobStatus to, OrderSummary order, String note, long ownerId,
            Instant now) {
        JobStatus from = job.getStatus();
        if (!from.mayMoveTo(to)) {
            throw new BusinessRuleException("JOB_TRANSITION_NOT_ALLOWED",
                    "A job cannot move from " + from.name() + " to " + to.name() + ".");
        }
        if (to == JobStatus.IN_PROGRESS) {
            Blocked blocked = startBlocked(job, order);
            if (blocked != null) {
                throw new BusinessRuleException(blocked.code(), blocked.message());
            }
            if (job.isDesignApprovalRequired()) {
                DesignSummary design = designs.findBySubject(DesignApprovalService.SUBJECT_ORDER_ITEM,
                        job.getOrderItemReference()).orElseThrow();
                job.recordPrintingDesignVersion(design.approvedVersion());
            }
        }
        if (to == JobStatus.COMPLETED && job.isDesignApprovalRequired() && job.getPrintingDesignVersion() == null) {
            throw new BusinessRuleException("DESIGN_APPROVAL_REQUIRED", "Printing never started for this job.");
        }
        job.moveTo(to, now);
        String text = note == null || note.isBlank() ? defaultNote(to, job) : note.trim();
        history.save(new JobStatusHistory(job.getId(), from, to, text, ownerId, now));
        audit.record("JOB_STATUS_CHANGED", "OUTSOURCED_JOB", job.getId(),
                Map.of("reference", job.getReference(), "from", from.name(), "to", to.name()));
    }

    private record Blocked(String code, String message) {
    }

    /** Why the job cannot start now, or null. Design-dependent jobs need Module 3's approval of the current design. */
    private Blocked startBlocked(OutsourcedJob job, OrderSummary order) {
        if (CLOSED_ORDER.contains(order.status())) {
            return new Blocked("ORDER_CLOSED",
                    "Order " + order.reference() + " is " + order.status().toLowerCase() + ".");
        }
        if (job.getJobType().needsConfirmedOrder() && !CONFIRMED_STAGE.contains(order.status())) {
            return new Blocked("ORDER_NOT_CONFIRMED", "Order " + order.reference() + " is not confirmed yet. "
                    + "Outsourced work starts after the customer accepts the quotation.");
        }
        if (job.isDesignApprovalRequired() && !designs.isApproved(DesignApprovalService.SUBJECT_ORDER_ITEM,
                job.getOrderItemReference())) {
            return new Blocked("DESIGN_APPROVAL_REQUIRED",
                    "Printing is blocked until the customer approves the current design version.");
        }
        return null;
    }

    // ------------------------------------------------------------------ helpers

    private Long providerFor(JobType type, Long providerId) {
        if (providerId == null) {
            if (type.providerRequired()) {
                throw new BusinessRuleException("PROVIDER_REQUIRED",
                        "Choose the external service provider for this job.");
            }
            return null;
        }
        if (type == JobType.MUG_DESIGN) {
            throw new BusinessRuleException("INTERNAL_JOB",
                    "Mug artwork is prepared by AP Gift. Leave the provider empty.");
        }
        ServiceProvider p = providers.findById(providerId)
                .orElseThrow(() -> new BusinessRuleException("PROVIDER_NOT_FOUND", "This provider does not exist."));
        if (!p.isActive()) {
            throw new BusinessRuleException("PROVIDER_INACTIVE", "This provider is inactive. Choose another provider.");
        }
        if (!type.acceptsProviderServiceType(p.getServiceType())) {
            throw new BusinessRuleException("PROVIDER_SERVICE_TYPE_MISMATCH",
                    "This provider does not offer the service required for this job.");
        }
        return p.getId();
    }

    private LocalDate validateDue(LocalDate due, OrderSummary order, boolean creating) {
        if (creating && due.isBefore(time.today())) {
            throw new BusinessRuleException("DUE_DATE_PAST", "The due date cannot be in the past.");
        }
        LocalDate delivery = order.confirmedDeliveryDate() != null ? order.confirmedDeliveryDate()
                : order.requestedDeliveryDate();
        if (delivery != null && due.isAfter(delivery)) {
            throw new BusinessRuleException("DUE_AFTER_DELIVERY",
                    "The job must be ready by the delivery date (" + delivery + ").");
        }
        return due;
    }

    private String nextReference() {
        return "JOB-" + time.today().getYear() + "-" + "%03d".formatted(jobs.nextReferenceNumber());
    }

    OutsourcedJob require(long id) {
        return jobs.findById(id).orElseThrow(() -> new ResourceNotFoundException("Job", id));
    }

    private Map<Long, ProviderRef> providerRefs() {
        Map<Long, ProviderRef> refs = new HashMap<>();
        providers.findAll().forEach(p -> refs.put(p.getId(), new ProviderRef(p.getId(), p.getName(),
                p.getServiceType().name(), p.getPhone(), p.isActive())));
        return refs;
    }

    JobRow row(OutsourcedJob j, Map<Long, ProviderRef> refs, LocalDate today) {
        return row(j, refs, today, null);
    }

    /** designsByItem: designs already loaded for a list of jobs; null to look up the design of this job. */
    private JobRow row(OutsourcedJob j, Map<Long, ProviderRef> refs, LocalDate today,
            Map<String, DesignSummary> designsByItem) {
        DesignRef design = null;
        if (j.getOrderItemReference() != null) {
            Optional<DesignSummary> d = designsByItem != null
                    ? Optional.ofNullable(designsByItem.get(j.getOrderItemReference()))
                    : designs.findBySubject(DesignApprovalService.SUBJECT_ORDER_ITEM, j.getOrderItemReference());
            design = d.map(s -> new DesignRef(s.id(), s.status(), s.currentVersion(), s.approvedVersion()))
                    .orElse(null);
        }
        String display = j.getStatus().name();
        if (j.getStatus() == JobStatus.PENDING && j.isDesignApprovalRequired()
                && (design == null || !"APPROVED".equals(design.status()))) {
            display = "AWAITING_DESIGN_APPROVAL";
        }
        return new JobRow(j.getId(), j.getReference(), j.getOrderReference(), j.getOrderItemReference(),
                j.getJobType().name(), j.getTitle(), j.getProviderId() == null ? null : refs.get(j.getProviderId()),
                j.getProviderId() == null, j.getQuantity(), j.getDueDate(), j.isOverdue(today), j.getStatus().name(),
                display, j.isDesignApprovalRequired(), design, j.getEstimatedCost(), j.getActualCost(),
                j.getUpdatedAt(), j.getVersion());
    }

    private JobView view(OutsourcedJob j) {
        OrderSummary order = orders.requireByReference(j.getOrderReference());
        JobRow row = row(j, providerRefs(), time.today());
        String itemTitle = j.getOrderItemReference() == null ? null : order.lines().stream()
                .filter(l -> l.itemReference().equals(j.getOrderItemReference())).map(OrderLine::title)
                .findFirst().orElse(null);
        List<String> allowed = j.getStatus().next().stream().map(Enum::name).sorted().toList();
        Blocked b = j.getStatus() == JobStatus.PENDING ? startBlocked(j, order) : null;
        String blocked = b == null ? null : b.message();
        List<HistoryEntry> entries = history.findByJobIdOrderByCreatedAtAscIdAsc(j.getId()).stream()
                .map(h -> new HistoryEntry(h.getFromStatus() == null ? null : h.getFromStatus().name(),
                        h.getToStatus().name(), h.getNote(), h.getCreatedAt())).toList();
        return new JobView(row, j.getDescription(), order.status(), itemTitle,
                order.confirmedDeliveryDate() != null ? order.confirmedDeliveryDate() : order.requestedDeliveryDate(),
                j.getPrintingDesignVersion(), j.getActualCostRecordedAt(), j.getStartedAt(), j.getCompletedAt(),
                j.getCancelledAt(), allowed, blocked, entries);
    }

    private static String defaultTitle(JobType type, OrderLine line) {
        String base = switch (type) {
            case MUG_DESIGN -> "Customized Mug Design";
            case MUG_PRINTING -> "Mug Printing";
            case CAKE_PREPARATION -> "Cake Preparation";
            case FLOWER_PREPARATION -> "Flower Bouquet Preparation";
            case OTHER_CUSTOMIZATION -> "Other Customization";
        };
        return line == null ? base : base + " · " + truncate(line.title(), 150);
    }

    private static String defaultNote(JobStatus to, OutsourcedJob job) {
        return switch (to) {
            case IN_PROGRESS -> job.isDesignApprovalRequired()
                    ? "Approved design version " + job.getPrintingDesignVersion() + " sent for printing."
                    : "Work started.";
            case COMPLETED -> "Job completed.";
            case CANCELLED -> "Job cancelled.";
            default -> to.name();
        };
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static BigDecimal money(BigDecimal v) {
        return v == null ? null : Money.of(v);
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String nonBlank(String v, String field) {
        if (v.isBlank()) {
            throw new BusinessRuleException("INVALID_" + field.toUpperCase(), "Enter the job " + field + ".");
        }
        return v.trim();
    }
}
