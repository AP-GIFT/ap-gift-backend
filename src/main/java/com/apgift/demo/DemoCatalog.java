package com.apgift.demo;

import com.apgift.catalog.product.CustomizationFieldType;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.catalog.product.Occasion;
import com.apgift.catalog.product.PricingMode;
import com.apgift.catalog.product.ProductDtos.CustomizationFieldRequest;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** The sample products added by DEMO_SEED. Prices are in LKR and are examples, not business values. */
final class DemoCatalog {

    private DemoCatalog() {
    }

    /** One option of a demo product: size/color, LKR price (null for quotation products), opening stock and unit cost. */
    record Option(String size, String color, String price, int openingStock, String unitCost) {

        BigDecimal priceValue() {
            return price == null ? null : new BigDecimal(price);
        }

        BigDecimal unitCostValue() {
            return unitCost == null ? null : new BigDecimal(unitCost);
        }
    }

    /** A demo product. images are keys of bundled files demo/images/apgift-demo-{key}.webp. */
    record Item(String categorySlug, String name, String shortDescription, String description,
            PricingMode pricingMode, FulfilmentType fulfilmentType, int preparationDays, boolean giftBoxEligible,
            boolean featured, Set<Occasion> occasions, List<Option> options, List<CustomizationFieldRequest> fields,
            List<String> images) {
    }

    private static final PricingMode FIXED = PricingMode.FIXED_PRICE;
    private static final PricingMode QUOTE = PricingMode.QUOTATION_REQUIRED;
    private static final FulfilmentType STOCKED = FulfilmentType.STOCKED;
    private static final FulfilmentType MADE = FulfilmentType.MADE_TO_ORDER;

    private static Option opt(String size, String color, String price, int stock, String cost) {
        return new Option(size, color, price, stock, cost);
    }

    private static CustomizationFieldRequest text(String key, String label, boolean required, int max, String help) {
        return new CustomizationFieldRequest(key, label, CustomizationFieldType.TEXT, required, max, null, help);
    }

    private static CustomizationFieldRequest longText(String key, String label, boolean required, String help) {
        return new CustomizationFieldRequest(key, label, CustomizationFieldType.LONG_TEXT, required, 1000, null, help);
    }

    private static CustomizationFieldRequest photo(String key, String label, boolean required, String help) {
        return new CustomizationFieldRequest(key, label, CustomizationFieldType.IMAGE_UPLOAD, required, null, null,
                help);
    }

    private static CustomizationFieldRequest select(String key, String label, List<String> options) {
        return new CustomizationFieldRequest(key, label, CustomizationFieldType.SELECT, true, null, options, null);
    }

    static final List<Item> ITEMS = List.of(
            new Item("teddy-bears", "Classic Teddy Bear",
                    "A soft, huggable teddy with a satin bow.",
                    "Our best-loved teddy bear with plush fur, a stitched smile and a satin bow. Choose the size and "
                            + "colour that suits them best. Lovely on its own or inside a gift box.",
                    FIXED, STOCKED, 0, true, true,
                    Set.of(Occasion.BIRTHDAY, Occasion.VALENTINES, Occasion.ANNIVERSARY),
                    List.of(opt("Small (30 cm)", "Brown", "1950.00", 8, "850.00"),
                            opt("Medium (45 cm)", "Brown", "2950.00", 6, "1300.00"),
                            opt("Large (60 cm)", "Brown", "4500.00", 3, "2100.00"),
                            opt("Small (30 cm)", "Pink", "1950.00", 8, "850.00"),
                            opt("Medium (45 cm)", "Pink", "2950.00", 5, "1300.00")),
                    List.of(), List.of("teddy-brown", "teddy-pink")),
            new Item("teddy-bears", "Giant Hug Teddy (90 cm)",
                    "A big cream teddy for the biggest hugs.",
                    "A 90 cm cream teddy bear with a rose bow. Too big for a gift box, so it is delivered on its own.",
                    FIXED, STOCKED, 0, false, true, Set.of(Occasion.BIRTHDAY, Occasion.ANNIVERSARY),
                    List.of(opt(null, "Cream", "9500.00", 3, "4800.00")), List.of(), List.of("teddy-cream")),
            new Item("teddy-bears", "Valentine Heart Teddy",
                    "A little bear holding a velvet heart.",
                    "A sweet 25 cm teddy hugging a soft velvet heart. Perfect for Valentine's Day and anniversaries.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.VALENTINES, Occasion.ANNIVERSARY),
                    List.of(opt(null, null, "2750.00", 2, "1200.00")), List.of(), List.of("teddy-heart")),
            new Item("soft-toys", "Snuggle Bunny",
                    "A cuddly bunny with long floppy ears.",
                    "A 30 cm bunny soft toy in soft cream plush with a rose bow. Safe for little ones.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.BIRTHDAY, Occasion.OTHER),
                    List.of(opt(null, "Cream", "1650.00", 8, "700.00")), List.of(), List.of("bunny")),
            new Item("customized-mugs", "Personalised Name Mug",
                    "A white mug printed with their name.",
                    "A 330 ml ceramic mug printed with the name you choose and a little heart. We send you the design "
                            + "to approve before printing.",
                    FIXED, MADE, 3, false, true, Set.of(Occasion.BIRTHDAY, Occasion.MOTHERS_DAY, Occasion.FATHERS_DAY),
                    List.of(opt(null, "White", "1450.00", 0, null)),
                    List.of(text("name", "Name to print", true, 14, "Up to 14 letters, for example Amaya."),
                            select("print_colour", "Print colour", List.of("Rose", "Black", "Gold"))),
                    List.of("mug-name")),
            new Item("customized-mugs", "Photo Memory Mug",
                    "Your favourite photo on a mug.",
                    "Upload a clear photo and add a short message. We prepare the design and send it for approval "
                            + "before printing.",
                    FIXED, MADE, 3, false, false, Set.of(Occasion.BIRTHDAY, Occasion.ANNIVERSARY, Occasion.OTHER),
                    List.of(opt(null, "White", "1850.00", 0, null)),
                    List.of(photo("photo", "Your photo", true, "A clear JPG or PNG works best."),
                            text("message", "Short message", false, 30, "Optional, up to 30 characters.")),
                    List.of("mug-photo")),
            new Item("customized-mugs", "Couple Mug Set",
                    "Two matching heart mugs in a gift box.",
                    "A set of two 330 ml mugs with a heart design, packed in a gift box. Ready to send.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.VALENTINES, Occasion.WEDDING, Occasion.ANNIVERSARY),
                    List.of(opt(null, null, "2900.00", 5, "1250.00")), List.of(), List.of("mug-couple")),
            new Item("ribbon-bouquets", "Ribbon Rose Bouquet",
                    "Hand-made satin ribbon roses that last forever.",
                    "Roses hand-folded from satin ribbon, wrapped in paper and tied with a bow. Made after you order.",
                    FIXED, MADE, 2, false, true,
                    Set.of(Occasion.VALENTINES, Occasion.GRADUATION, Occasion.ANNIVERSARY, Occasion.MOTHERS_DAY),
                    List.of(opt("12 roses", "Red", "3200.00", 0, null), opt("24 roses", "Red", "5800.00", 0, null),
                            opt("12 roses", "Pink", "3200.00", 0, null), opt("24 roses", "Pink", "5800.00", 0, null)),
                    List.of(text("card_message", "Card message", false, 80, "Optional note on the gift card.")),
                    List.of("bouquet-red", "bouquet-pink")),
            new Item("chocolates", "Sweet Joy Chocolate Box",
                    "Ten assorted chocolates in a keepsake box.",
                    "Ten milk, dark and white chocolates, some heart-shaped, in a rose keepsake box.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.BIRTHDAY, Occasion.VALENTINES, Occasion.OTHER),
                    List.of(opt(null, null, "2400.00", 10, "1100.00")), List.of(), List.of("chocolates")),
            new Item("gift-boxes", "Ready Gift Box",
                    "A wrapped gift box, ready to give.",
                    "A sturdy gift box with a satin ribbon and bow, filled with a mini teddy, chocolates and a card. "
                            + "Pick the colour you like.",
                    FIXED, STOCKED, 0, false, false, Set.of(Occasion.BIRTHDAY, Occasion.CHRISTMAS, Occasion.OTHER),
                    List.of(opt(null, "Rose & Gold", "3950.00", 4, "1900.00"),
                            opt(null, "Green & Gold", "3950.00", 3, "1900.00")),
                    List.of(), List.of("giftbox-rose", "giftbox-green")),
            new Item("photo-frames", "Personalised Photo Frame",
                    "A wooden frame with your photo and words.",
                    "A wooden table frame with your photo printed and a short caption under it.",
                    FIXED, MADE, 3, false, false, Set.of(Occasion.ANNIVERSARY, Occasion.WEDDING, Occasion.GRADUATION),
                    List.of(opt("5 x 7 in", null, "2200.00", 0, null), opt("8 x 10 in", null, "3400.00", 0, null)),
                    List.of(photo("photo", "Your photo", true, "A clear JPG or PNG works best."),
                            text("caption", "Caption", false, 40, "For example Forever & always.")),
                    List.of("frame")),
            new Item("customized-cakes", "Custom Celebration Cake",
                    "A cake designed for your celebration (nearby delivery only).",
                    "Tell us the occasion, flavour and design you would like. The owner checks the details and sends "
                            + "you a quotation. Cakes are delivered to nearby areas only.",
                    QUOTE, MADE, 3, false, false, Set.of(Occasion.BIRTHDAY, Occasion.ANNIVERSARY, Occasion.WEDDING),
                    List.of(opt("1 kg", null, null, 0, null), opt("2 kg", null, null, 0, null)),
                    List.of(longText("design", "Design and flavour", true, "Theme, colours, flavour and any allergies."),
                            text("cake_message", "Message on the cake", false, 30, null),
                            photo("reference", "Reference picture", false, "Optional: a picture of a cake you like.")),
                    List.of("cake")),
            new Item("gift-boxes", "Custom Gift Hamper",
                    "A hamper put together for you, priced by quotation.",
                    "Tell us your budget and what to include (teddy, flowers, mugs, chocolates and more). The owner "
                            + "sends a quotation before anything is prepared.",
                    QUOTE, MADE, 4, false, false, Set.of(Occasion.BIRTHDAY, Occasion.CHRISTMAS, Occasion.OTHER),
                    List.of(opt(null, null, null, 0, null)),
                    List.of(longText("contents", "What to include", true, "Items, colours and your budget.")),
                    List.of("hamper")),
            new Item("seasonal-gifts", "Festive Gift Set",
                    "Two wrapped boxes of season's treats.",
                    "A festive pair of gift boxes with chocolates and a small ornament. Limited seasonal stock.",
                    FIXED, STOCKED, 0, false, false, Set.of(Occasion.CHRISTMAS, Occasion.NEW_YEAR),
                    List.of(opt(null, null, "4800.00", 5, "2300.00")), List.of(), List.of("seasonal")),
            new Item("other-gifts", "Greeting Card & Gift Wrap",
                    "A heart greeting card with matching wrap.",
                    "A blank heart greeting card with an envelope and a sheet of matching gift wrap.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.OTHER),
                    List.of(opt(null, null, "350.00", 30, "120.00")), List.of(), List.of("card")));
}
