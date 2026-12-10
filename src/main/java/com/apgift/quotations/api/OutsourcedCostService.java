package com.apgift.quotations.api;

import com.apgift.quotations.api.QuotationContracts.JobCost;
import com.apgift.quotations.api.QuotationContracts.OrderJobCosts;
import com.apgift.quotations.api.QuotationContracts.ProviderInfo;
import com.apgift.quotations.job.JobStatus;
import com.apgift.quotations.job.OutsourcedJob;
import com.apgift.quotations.job.OutsourcedJobRepository;
import com.apgift.quotations.provider.ServiceProvider;
import com.apgift.quotations.provider.ServiceProviderRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only cost contract for Module 7 (order costing, profit, provider payments). Module 7 never reads the job or
 * provider tables; Module 5 never records payments.
 */
@Service
public class OutsourcedCostService {

    private final OutsourcedJobRepository jobs;
    private final ServiceProviderRepository providers;

    public OutsourcedCostService(OutsourcedJobRepository jobs, ServiceProviderRepository providers) {
        this.jobs = jobs;
        this.providers = providers;
    }

    @Transactional(readOnly = true)
    public OrderJobCosts costsForOrder(long orderId) {
        return totals(orderId, toCosts(jobs.findByOrderIdOrderByIdAsc(orderId)));
    }

    /** costsForOrder for many orders with two queries; every requested order gets an entry. */
    @Transactional(readOnly = true)
    public Map<Long, OrderJobCosts> costsForOrders(java.util.Collection<Long> orderIds) {
        Map<Long, OrderJobCosts> result = new java.util.HashMap<>();
        if (orderIds == null || orderIds.isEmpty()) {
            return result;
        }
        Map<Long, List<JobCost>> byOrder = toCosts(jobs.findByOrderIdInOrderByIdAsc(orderIds)).stream()
                .collect(Collectors.groupingBy(JobCost::orderId));
        orderIds.forEach(id -> result.put(id, totals(id, byOrder.getOrDefault(id, List.of()))));
        return result;
    }

    private static OrderJobCosts totals(long orderId, List<JobCost> costs) {
        BigDecimal actual = costs.stream().map(JobCost::actualCost).filter(a -> a != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        List<JobCost> withoutActual = costs.stream()
                .filter(c -> c.actualCost() == null && !JobStatus.CANCELLED.name().equals(c.status())).toList();
        BigDecimal estimated = withoutActual.stream().map(JobCost::estimatedCost).filter(e -> e != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        return new OrderJobCosts(orderId, actual, estimated, withoutActual.size(), costs);
    }

    /** Actual costs recorded in [from, to), for expense and profit reports. */
    @Transactional(readOnly = true)
    public List<JobCost> actualCostsRecordedBetween(Instant from, Instant to) {
        return toCosts(jobs.findByActualCostRecordedAtGreaterThanEqualAndActualCostRecordedAtLessThan(from, to));
    }

    @Transactional(readOnly = true)
    public Optional<ProviderInfo> provider(long providerId) {
        return providers.findById(providerId).map(OutsourcedCostService::info);
    }

    @Transactional(readOnly = true)
    public List<ProviderInfo> providers() {
        return providers.findAll().stream().map(OutsourcedCostService::info).toList();
    }

    private List<JobCost> toCosts(List<OutsourcedJob> list) {
        Map<Long, ServiceProvider> byId = providers.findAllById(list.stream().map(OutsourcedJob::getProviderId)
                .filter(id -> id != null).distinct().toList()).stream()
                .collect(Collectors.toMap(ServiceProvider::getId, Function.identity()));
        return list.stream().map(j -> {
            ServiceProvider p = j.getProviderId() == null ? null : byId.get(j.getProviderId());
            return new JobCost(j.getId(), j.getReference(), j.getOrderId(), j.getOrderReference(),
                    j.getJobType().name(), j.getStatus().name(), j.getProviderId(), p == null ? null : p.getName(),
                    j.getEstimatedCost(), j.getActualCost(), j.getActualCostRecordedAt());
        }).toList();
    }

    private static ProviderInfo info(ServiceProvider p) {
        return new ProviderInfo(p.getId(), p.getName(), p.getServiceType().name(), p.getContactPerson(),
                p.getPhone(), p.getEmail(), p.isActive());
    }
}
