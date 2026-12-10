package com.apgift.demo;

import com.apgift.catalog.Slugs;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.catalog.product.PricingMode;
import com.apgift.catalog.product.ProductAdminService;
import com.apgift.catalog.product.ProductDtos.AdminProduct;
import com.apgift.catalog.product.ProductDtos.AdminVariant;
import com.apgift.catalog.product.ProductDtos.ProductRequest;
import com.apgift.catalog.product.ProductDtos.VariantRequest;
import com.apgift.catalog.product.ProductRepository;
import com.apgift.catalog.product.ProductStatus;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.calendar.BlockedDateType;
import com.apgift.delivery.settings.DeliverySettingsService;
import com.apgift.delivery.web.DeliveryDtos.AreaRequest;
import com.apgift.delivery.web.DeliveryDtos.AreaResponse;
import com.apgift.delivery.web.DeliveryDtos.BlockedDateRequest;
import com.apgift.delivery.web.DeliveryDtos.BlockedDateResponse;
import com.apgift.demo.DemoCatalog.Item;
import com.apgift.demo.DemoCatalog.Option;
import com.apgift.inventory.stock.AdjustmentReason;
import com.apgift.inventory.stock.InventoryAdminService;
import com.apgift.inventory.stock.InventoryDtos.AdjustmentRequest;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opt-in demo content, controlled by DEMO_SEED (app.demo.seed):
 * <ul>
 *   <li>{@code false} (default): does nothing.</li>
 *   <li>{@code true}: adds the sample products of {@link DemoCatalog} through the normal catalog services (images
 *       uploaded through the validated upload path, products activated, opening stock recorded in the inventory
 *       ledger), plus sample delivery areas and blocked dates. Safe to run again: anything that already exists
 *       (same product name, area name or date) is skipped.</li>
 *   <li>{@code remove}: archives the demo products (identified by their bundled demo images), deactivates the
 *       demo delivery areas and deletes the demo blocked dates. Orders that used them keep their history.</li>
 * </ul>
 * Never loaded with the prod profile; ProductionSafetyCheck also refuses to start prod with DEMO_SEED set.
 */
@Component
@Profile("!prod")
public class DemoDataSeeder {

    static final String AREA_NOTE = "Sample area added by DEMO_SEED (demo data).";
    static final String DATE_SUFFIX = " (demo)";

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    /** What DEMO_SEED asks for. */
    public enum Mode {
        OFF, SEED, REMOVE;

        static Mode parse(String value) {
            String v = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
            return switch (v) {
                case "true", "on", "yes", "seed" -> SEED;
                case "remove" -> REMOVE;
                default -> OFF;
            };
        }
    }

    /** What a run did, for the log and tests. */
    public record Result(int productsAdded, int productsSkipped, int productsArchived, int areasChanged,
            int datesChanged) {
    }

    private final ProductAdminService products;
    private final ProductRepository productRepository;
    private final CategoryRepository categories;
    private final InventoryAdminService inventory;
    private final DeliverySettingsService delivery;
    private final BusinessTime businessTime;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Environment env;
    private final String setting;

    public DemoDataSeeder(ProductAdminService products, ProductRepository productRepository,
            CategoryRepository categories, InventoryAdminService inventory, DeliverySettingsService delivery,
            BusinessTime businessTime, JdbcTemplate jdbc, TransactionTemplate tx, Environment env,
            @Value("${app.demo.seed:false}") String setting) {
        this.products = products;
        this.productRepository = productRepository;
        this.categories = categories;
        this.inventory = inventory;
        this.delivery = delivery;
        this.businessTime = businessTime;
        this.jdbc = jdbc;
        this.tx = tx;
        this.env = env;
        this.setting = setting;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        Mode mode = Mode.parse(setting);
        if (mode == Mode.OFF) {
            return;
        }
        if (Arrays.asList(env.getActiveProfiles()).contains("prod")) {
            log.error("DEMO_SEED is ignored in production.");
            return;
        }
        try {
            Result r = run(mode);
            log.warn("DEMO_SEED={} finished: {}. Set DEMO_SEED=false (or remove it) when you are done.", setting, r);
        } catch (RuntimeException ex) {
            log.error("DEMO_SEED={} stopped: {}", setting, ex.getMessage(), ex);
        }
    }

    /** Runs the given mode now (used at start-up and by tests). */
    public Result run(Mode mode) {
        return switch (mode) {
            case OFF -> new Result(0, 0, 0, 0, 0);
            case SEED -> seed();
            case REMOVE -> remove();
        };
    }

    private Result seed() {
        Long ownerId = jdbc.query("select id from users where role = 'OWNER' order by id limit 1",
                rs -> rs.next() ? rs.getLong(1) : null);
        if (ownerId == null) {
            throw new IllegalStateException("Create the owner account first (OWNER_* settings), then start again.");
        }
        int added = 0;
        int skipped = 0;
        for (Item item : DemoCatalog.ITEMS) {
            if (productRepository.existsBySlug(Slugs.of(item.name(), 140))) {
                skipped++;
                continue;
            }
            tx.executeWithoutResult(status -> addProduct(item, ownerId));
            added++;
        }
        int areas = seedAreas();
        int dates = seedDates();
        return new Result(added, skipped, 0, areas, dates);
    }

    private void addProduct(Item item, long ownerId) {
        Long categoryId = categories.findBySlug(item.categorySlug())
                .orElseThrow(() -> new IllegalStateException("Category " + item.categorySlug() + " is missing."))
                .getId();
        boolean fixed = item.pricingMode() == PricingMode.FIXED_PRICE;
        List<VariantRequest> variants = item.options().stream()
                .map(o -> new VariantRequest(null, o.size(), o.color(), fixed ? o.priceValue() : null, true))
                .toList();
        AdminProduct created = products.create(new ProductRequest(categoryId, item.name(), item.shortDescription(),
                item.description(), item.pricingMode(), item.fulfilmentType(), item.preparationDays(),
                item.giftBoxEligible(), item.featured(), item.occasions(), variants, item.fields(), null));
        for (String key : item.images()) {
            products.addImage(created.id(), ClasspathImage.load(key), null, null, ownerId);
        }
        products.changeStatus(created.id(), ProductStatus.ACTIVE);
        for (Option o : item.options()) {
            if (o.openingStock() <= 0) {
                continue;
            }
            AdminVariant v = created.variants().stream()
                    .filter(x -> Objects.equals(x.size(), o.size()) && Objects.equals(x.color(), o.color()))
                    .findFirst().orElseThrow();
            inventory.adjust(new AdjustmentRequest(v.id(), o.openingStock(), AdjustmentReason.OPENING_STOCK,
                    "DEMO_SEED", "Opening stock for the demo", o.unitCostValue()));
        }
    }

    private int seedAreas() {
        List<String> existing = delivery.listAreas().stream().map(a -> a.name().toLowerCase(Locale.ROOT)).toList();
        List<AreaRequest> wanted = List.of(
                area("Kurunegala town", "Kurunegala", "Kurunegala", "350.00", true, 0),
                area("Kurunegala district", "Kurunegala", null, "550.00", true, 1),
                area("Colombo district", "Colombo", null, "750.00", false, 1),
                area("Kandy district", "Kandy", null, "700.00", false, 2));
        int count = 0;
        for (AreaRequest a : wanted) {
            if (!existing.contains(a.name().toLowerCase(Locale.ROOT))) {
                delivery.createArea(a);
                count++;
            }
        }
        return count;
    }

    private static AreaRequest area(String name, String district, String town, String charge, boolean cakes,
            int extraDays) {
        return new AreaRequest(name, district, town, new BigDecimal(charge), cakes, extraDays, true, AREA_NOTE, null);
    }

    private int seedDates() {
        LocalDate today = businessTime.today();
        LocalDate christmas = MonthDay.of(12, 25).atYear(today.getYear());
        if (christmas.isBefore(today)) {
            christmas = christmas.plusYears(1);
        }
        LocalDate stocktake = today.plusDays(12);
        if (stocktake.getDayOfWeek() == DayOfWeek.SUNDAY) {
            stocktake = stocktake.plusDays(1);
        }
        List<LocalDate> taken = delivery.listBlockedDates(today, today.plusYears(1)).stream()
                .map(BlockedDateResponse::date).toList();
        int count = 0;
        if (!taken.contains(christmas)) {
            delivery.addBlockedDate(new BlockedDateRequest(christmas, BlockedDateType.PUBLIC_HOLIDAY,
                    "Christmas Day" + DATE_SUFFIX));
            count++;
        }
        if (!taken.contains(stocktake) && !stocktake.equals(christmas)) {
            delivery.addBlockedDate(new BlockedDateRequest(stocktake, BlockedDateType.SHOP_CLOSURE,
                    "Shop closed for stocktaking" + DATE_SUFFIX));
            count++;
        }
        return count;
    }

    private Result remove() {
        List<Long> ids = jdbc.queryForList("""
                select distinct p.id from products p
                join product_images i on i.product_id = p.id
                join stored_files f on f.id = i.stored_file_id
                where f.original_name like ? and p.status <> 'ARCHIVED'
                """, Long.class, ClasspathImage.FILE_PREFIX + "%");
        for (Long id : ids) {
            products.changeStatus(id, ProductStatus.ARCHIVED);
        }
        int areas = 0;
        for (AreaResponse a : delivery.listAreas()) {
            if (AREA_NOTE.equals(a.notes()) && a.active()) {
                delivery.updateArea(a.id(), new AreaRequest(a.name(), a.district(), a.town(), a.deliveryCharge(),
                        a.cakeDeliveryAllowed(), a.extraLeadWorkingDays(), false, a.notes(), a.version()));
                areas++;
            }
        }
        LocalDate today = businessTime.today();
        int dates = 0;
        for (BlockedDateResponse d : delivery.listBlockedDates(today, today.plusYears(2))) {
            if (d.reason().endsWith(DATE_SUFFIX)) {
                delivery.deleteBlockedDate(d.id());
                dates++;
            }
        }
        return new Result(0, 0, ids.size(), areas, dates);
    }
}
