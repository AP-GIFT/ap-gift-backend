package com.apgift.catalog.dashboard;

import com.apgift.catalog.category.CategoryRepository;
import com.apgift.catalog.dashboard.DashboardData.CatalogSummary;
import com.apgift.catalog.dashboard.DashboardData.DashboardResponse;
import com.apgift.catalog.dashboard.DashboardData.Section;
import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.integration.StockStatus;
import com.apgift.catalog.product.AvailabilityResolver;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.catalog.product.Product;
import com.apgift.catalog.product.ProductRepository;
import com.apgift.catalog.product.ProductStatus;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.BusinessTime;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner dashboard (A02). Catalog figures come from this module; every other block is read from the owning
 * module through {@link DashboardSources}. Missing modules are reported as UNAVAILABLE, never as zero.
 */
@Service
public class DashboardService {

    private static final Logger log = LoggerFactory.getLogger(DashboardService.class);
    static final int MAX_RANGE_DAYS = 366;
    static final int RECENT_ORDERS = 5;
    static final int UPCOMING_DAYS = 7;

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final AvailabilityResolver availability;
    private final BusinessTime businessTime;
    private final Clock clock;
    private final ObjectProvider<DashboardSources.Orders> orders;
    private final ObjectProvider<DashboardSources.Finance> finance;
    private final ObjectProvider<DashboardSources.Deliveries> deliveries;
    private final ObjectProvider<DashboardSources.Inventory> inventory;
    private final ObjectProvider<DashboardSources.Quotations> quotations;
    private final ObjectProvider<DashboardSources.DesignApprovals> designs;

    public DashboardService(ProductRepository products, CategoryRepository categories,
            AvailabilityResolver availability, BusinessTime businessTime, Clock clock,
            ObjectProvider<DashboardSources.Orders> orders, ObjectProvider<DashboardSources.Finance> finance,
            ObjectProvider<DashboardSources.Deliveries> deliveries,
            ObjectProvider<DashboardSources.Inventory> inventory,
            ObjectProvider<DashboardSources.Quotations> quotations,
            ObjectProvider<DashboardSources.DesignApprovals> designs) {
        this.products = products;
        this.categories = categories;
        this.availability = availability;
        this.businessTime = businessTime;
        this.clock = clock;
        this.orders = orders;
        this.finance = finance;
        this.deliveries = deliveries;
        this.inventory = inventory;
        this.quotations = quotations;
        this.designs = designs;
    }

    @Transactional(readOnly = true)
    public DashboardResponse dashboard(LocalDate requestedFrom, LocalDate requestedTo) {
        LocalDate today = businessTime.today();
        LocalDate to = requestedTo == null ? today : requestedTo;
        LocalDate from = requestedFrom == null ? to.minusDays(6) : requestedFrom;
        if (from.isAfter(to)) {
            throw new BusinessRuleException("INVALID_DATE_RANGE", "The start date must be on or before the end date.");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throw new BusinessRuleException("DATE_RANGE_TOO_LONG", "Choose a range of at most one year.");
        }
        return new DashboardResponse(from, to, Instant.now(clock),
                Section.available("M2_CATALOG", catalogSummary()),
                section("M4_ORDERS", orders, "Orders are not connected yet (Module 4).",
                        s -> () -> s.summary(from, to, RECENT_ORDERS)),
                section("M7_FINANCE", finance, "Sales and payment figures are not connected yet (Module 7).",
                        s -> () -> s.summary(from, to)),
                section("M8_DELIVERY", deliveries, "Deliveries are not connected yet (Module 8).",
                        s -> () -> s.upcoming(today, UPCOMING_DAYS, RECENT_ORDERS)),
                section("M6_INVENTORY", inventory, "Stock alerts are not connected yet (Module 6).",
                        s -> () -> s.lowStock(RECENT_ORDERS)),
                section("M5_QUOTATIONS", quotations,
                        "Custom requests and outsourced jobs are not connected yet (Module 5).",
                        s -> () -> s.summary(today)),
                section("M3_PERSONALIZATION", designs, "Design approvals are not connected yet (Module 3).",
                        s -> s::summary));
    }

    /** Catalog figures; also used by the Products and Categories summary cards. */
    @Transactional(readOnly = true)
    public CatalogSummary catalogSummary() {
        long active = products.countByStatus(ProductStatus.ACTIVE);
        long inactive = products.countByStatus(ProductStatus.INACTIVE);
        long archived = products.countByStatus(ProductStatus.ARCHIVED);
        long activeCategories = categories.findByActiveTrueOrderByDisplayOrderAscNameAsc().size();
        Long outOfStock = null;
        boolean connected = availability.inventoryConnected();
        if (connected) {
            List<Product> stocked = products.findAll((root, q, cb) -> cb.and(
                    cb.notEqual(root.get("status"), ProductStatus.ARCHIVED),
                    cb.equal(root.get("fulfilmentType"), FulfilmentType.STOCKED)));
            Map<Long, StockAvailability> stock = availability.lookup(stocked);
            outOfStock = stocked.stream().filter(p -> !p.activeVariants().isEmpty() && p.activeVariants().stream()
                    .allMatch(v -> stock.get(v.getId()) != null
                            && stock.get(v.getId()).status() == StockStatus.OUT_OF_STOCK))
                    .count();
        }
        return new CatalogSummary(active + inactive, active, inactive, archived, products.countQuotationProducts(),
                products.countPersonalisableProducts(), activeCategories, outOfStock, connected);
    }

    private <S, T> Section<T> section(String source, ObjectProvider<S> provider, String unavailableMessage,
            java.util.function.Function<S, Supplier<T>> call) {
        S s = provider.getIfAvailable();
        if (s == null) {
            return Section.unavailable(source, unavailableMessage);
        }
        try {
            return Section.available(source, call.apply(s).get());
        } catch (RuntimeException ex) {
            log.warn("Dashboard source {} failed", source, ex);
            return Section.error(source);
        }
    }
}
