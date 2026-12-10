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

    /**
     * A demo product. images are keys of bundled files demo/images/apgift-demo-{key}.webp; the first one is the
     * cover photo.
     */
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

    /** The four photos of one product (front, three-quarter, close-up, styled), cover first. */
    static List<String> photos(String set) {
        return List.of(set + "-1", set + "-2", set + "-3", set + "-4");
    }

    static final List<Item> ITEMS = List.of(
            new Item("teddy-bears", "Classic Brown Teddy Bear",
                    "A soft, huggable brown teddy with stitched paws.",
                    "Our best-loved teddy bear with fluffy brown fur, suede-touch paws and a stitched smile. Lovely on "
                            + "its own or inside a gift box. Pick the size that suits them best.",
                    FIXED, STOCKED, 0, true, true,
                    Set.of(Occasion.BIRTHDAY, Occasion.VALENTINES, Occasion.ANNIVERSARY),
                    List.of(opt("Small (30 cm)", "Brown", "2450.00", 6, "1050.00"),
                            opt("Medium (40 cm)", "Brown", "3450.00", 8, "1500.00"),
                            opt("Large (60 cm)", "Brown", "5950.00", 3, "2700.00")),
                    List.of(), photos("01-brown-teddy")),
            new Item("teddy-bears", "Snow White Teddy with Red Bow",
                    "A cloud-soft white teddy with a red satin bow.",
                    "A snow white teddy bear with a big red satin bow. The 60 cm size is a showstopper for "
                            + "anniversaries and Valentine's Day.",
                    FIXED, STOCKED, 0, false, true, Set.of(Occasion.VALENTINES, Occasion.ANNIVERSARY, Occasion.WEDDING),
                    List.of(opt("Medium (40 cm)", "White", "3650.00", 5, "1600.00"),
                            opt("Large (60 cm)", "White", "5950.00", 4, "2700.00")),
                    List.of(), photos("02-white-teddy")),
            new Item("teddy-bears", "Blush Pink Teddy Bear",
                    "A sweet 30 cm pink teddy with a satin bow.",
                    "A blush pink 30 cm teddy with soft fur and a matching satin bow. A little hug for little ones.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.BIRTHDAY, Occasion.VALENTINES, Occasion.OTHER),
                    List.of(opt("Small (30 cm)", "Pink", "2450.00", 2, "1050.00")), List.of(),
                    photos("03-pink-teddy")),
            new Item("soft-toys", "Snuggle Bunny",
                    "A cuddly cream bunny with long floppy ears.",
                    "A 30 cm bunny soft toy in cream plush with pink ears and a satin bow. Safe for little ones.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.BIRTHDAY, Occasion.OTHER),
                    List.of(opt("30 cm", "Cream", "2250.00", 7, "950.00")), List.of(), photos("04-cream-bunny")),
            new Item("customized-mugs", "Personalised Name Mug",
                    "A white mug with their name in gold script.",
                    "A 330 ml ceramic mug printed with the name you choose in elegant script. We send you the design "
                            + "to approve before printing.",
                    FIXED, MADE, 3, true, true, Set.of(Occasion.BIRTHDAY, Occasion.MOTHERS_DAY, Occasion.FATHERS_DAY),
                    List.of(opt(null, "White", "1650.00", 0, null)),
                    List.of(text("name", "Name to print", true, 14, "Up to 14 letters, for example Amaya."),
                            select("print_colour", "Print colour", List.of("Gold", "Rose", "Black"))),
                    photos("05-name-mug")),
            new Item("customized-mugs", "Photo Memory Mug",
                    "Your favourite photo printed on a mug.",
                    "Upload a clear photo and add a short message. We prepare the design and send it for approval "
                            + "before printing.",
                    FIXED, MADE, 3, true, false, Set.of(Occasion.BIRTHDAY, Occasion.ANNIVERSARY, Occasion.OTHER),
                    List.of(opt(null, "White", "1950.00", 0, null)),
                    List.of(photo("photo", "Your photo", true, "A clear JPG or PNG works best."),
                            text("message", "Short message", false, 30, "Optional, up to 30 characters.")),
                    photos("06-photo-mug")),
            new Item("customized-mugs", "Couple Mug Set",
                    "Two matching heart mugs, ready to gift.",
                    "A pink and a white 330 ml mug, each with a gold-edged heart. Packed together and ready to send.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.VALENTINES, Occasion.WEDDING, Occasion.ANNIVERSARY),
                    List.of(opt(null, null, "3200.00", 5, "1400.00")), List.of(), photos("07-couple-mugs")),
            new Item("ribbon-bouquets", "Red Rose Bouquet",
                    "Deep red roses with baby's breath in pink wrap.",
                    "Red roses with baby's breath and eucalyptus, wrapped in soft pink paper and tied with a satin "
                            + "ribbon. Made fresh after you order.",
                    FIXED, MADE, 1, false, true,
                    Set.of(Occasion.VALENTINES, Occasion.ANNIVERSARY, Occasion.MOTHERS_DAY, Occasion.GRADUATION),
                    List.of(opt("12 roses", "Red", "4500.00", 0, null), opt("24 roses", "Red", "7900.00", 0, null)),
                    List.of(text("card_message", "Card message", false, 80, "Optional note on the gift card.")),
                    photos("08-rose-bouquet")),
            new Item("chocolates", "Sweet Joy Chocolate Box",
                    "Sixteen assorted chocolates in a keepsake box.",
                    "Sixteen milk, dark and white chocolates, some heart-shaped, in a dusty pink keepsake box.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.BIRTHDAY, Occasion.VALENTINES, Occasion.OTHER),
                    List.of(opt("16 pieces", null, "3200.00", 10, "1500.00")), List.of(),
                    photos("09-chocolate-box")),
            new Item("gift-boxes", "Pink Delight Gift Box",
                    "A mini teddy, pink mug and sweets in a keepsake box.",
                    "A cream keepsake box filled with a mini teddy bear, a pink mug, a jar of sweets and a satin "
                            + "ribbon. Ready to give.",
                    FIXED, STOCKED, 0, false, true, Set.of(Occasion.BIRTHDAY, Occasion.MOTHERS_DAY, Occasion.OTHER),
                    List.of(opt(null, "Pink", "6950.00", 4, "3300.00")), List.of(), photos("10-gift-box")),
            new Item("photo-frames", "Personalised Photo Frame",
                    "A wooden frame with your favourite photo.",
                    "A natural wood table frame with your photo printed and mounted. We send a preview before "
                            + "printing.",
                    FIXED, MADE, 3, true, false, Set.of(Occasion.ANNIVERSARY, Occasion.WEDDING, Occasion.GRADUATION),
                    List.of(opt("5 x 7 in", null, "2200.00", 0, null), opt("8 x 10 in", null, "3400.00", 0, null)),
                    List.of(photo("photo", "Your photo", true, "A clear JPG or PNG works best."),
                            text("caption", "Caption", false, 40, "For example Forever & always.")),
                    photos("11-photo-frame")),
            new Item("seasonal-gifts", "Christmas Gift Set",
                    "A festive mug, treats and pine cones in a red box.",
                    "A red Christmas tree mug, jars of festive treats and pine cones in a red gift box with a green "
                            + "bow. Limited seasonal stock.",
                    FIXED, STOCKED, 0, false, true, Set.of(Occasion.CHRISTMAS, Occasion.NEW_YEAR),
                    List.of(opt(null, "Red", "5450.00", 5, "2600.00")), List.of(), photos("12-christmas-set")),
            new Item("other-gifts", "Floral Greeting Card",
                    "A blank pink flower card with an envelope.",
                    "A blank greeting card with a hand-painted pink flower design and a matching envelope. We can "
                            + "write your message inside.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.BIRTHDAY, Occasion.MOTHERS_DAY, Occasion.OTHER),
                    List.of(opt(null, "Pink", "450.00", 30, "150.00")),
                    List.of(text("card_message", "Message inside", false, 120, "Optional. Leave empty for blank.")),
                    photos("13-greeting-card")),
            new Item("customized-cakes", "Custom Celebration Cake",
                    "A cake designed for your celebration (nearby delivery only).",
                    "Tell us the occasion, flavour and design you would like. The owner checks the details and sends "
                            + "you a quotation. Cakes are delivered to nearby areas only.",
                    QUOTE, MADE, 3, false, false, Set.of(Occasion.BIRTHDAY, Occasion.ANNIVERSARY, Occasion.WEDDING),
                    List.of(opt("1 kg", null, null, 0, null), opt("2 kg", null, null, 0, null)),
                    List.of(longText("design", "Design and flavour", true, "Theme, colours, flavour and any allergies."),
                            text("cake_message", "Message on the cake", false, 30, null),
                            photo("reference", "Reference picture", false, "Optional: a picture of a cake you like.")),
                    photos("14-celebration-cake")),
            new Item("gift-boxes", "Custom Gift Hamper",
                    "A fruit and treats hamper, priced by quotation.",
                    "Tell us your budget and what to include (fruit, chocolates, teddy, flowers and more). The owner "
                            + "sends a quotation before anything is prepared.",
                    QUOTE, MADE, 2, false, false, Set.of(Occasion.BIRTHDAY, Occasion.CHRISTMAS, Occasion.OTHER),
                    List.of(opt(null, null, null, 0, null)),
                    List.of(longText("contents", "What to include", true, "Items, colours and your budget.")),
                    photos("15-gift-hamper")),
            new Item("teddy-bears", "Giant Hug Teddy (120 cm)",
                    "A 120 cm teddy for the biggest hugs.",
                    "A giant 120 cm honey-brown teddy bear with a chocolate bow. Too big for a gift box, so it is "
                            + "delivered on its own.",
                    FIXED, STOCKED, 0, false, true, Set.of(Occasion.BIRTHDAY, Occasion.ANNIVERSARY, Occasion.VALENTINES),
                    List.of(opt("120 cm", "Honey brown", "18500.00", 2, "9500.00")), List.of(),
                    photos("16-giant-teddy")),
            new Item("teddy-bears", "Teddy with Love Heart",
                    "A little bear hugging a red velvet heart.",
                    "A 30 cm teddy hugging a soft red velvet heart, with a red bow. Perfect for Valentine's Day and "
                            + "anniversaries.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.VALENTINES, Occasion.ANNIVERSARY),
                    List.of(opt("30 cm", null, "3950.00", 6, "1750.00")), List.of(), photos("17-heart-teddy")),
            new Item("ribbon-bouquets", "Pastel Blossom Bouquet",
                    "Pink roses, gerberas and lilies in pastel wrap.",
                    "A mixed bouquet of pink roses, gerberas, lilies and wax flowers in pastel wrap. Made fresh after "
                            + "you order.",
                    FIXED, MADE, 1, false, false, Set.of(Occasion.MOTHERS_DAY, Occasion.BIRTHDAY, Occasion.GRADUATION),
                    List.of(opt("Regular", null, "5200.00", 0, null), opt("Large", null, "7500.00", 0, null)),
                    List.of(text("card_message", "Card message", false, 80, "Optional note on the gift card.")),
                    photos("18-pastel-bouquet")),
            new Item("gift-boxes", "Birthday Surprise Box",
                    "Balloons, a mini cake and a teddy in a pink box.",
                    "A pink surprise box with balloons, a mini cake, a little teddy and party treats. Add the name "
                            + "for the birthday tag.",
                    FIXED, MADE, 2, false, true, Set.of(Occasion.BIRTHDAY),
                    List.of(opt(null, "Pink", "7950.00", 0, null)),
                    List.of(text("name", "Birthday name", false, 20, "Printed on the tag.")),
                    photos("19-birthday-box")),
            new Item("photo-frames", "Personalised Photo Cushion",
                    "A soft cushion printed with your photo.",
                    "A 40 x 40 cm linen-look cushion printed with your photo. We send a preview before printing.",
                    FIXED, MADE, 3, false, false, Set.of(Occasion.ANNIVERSARY, Occasion.VALENTINES, Occasion.BIRTHDAY),
                    List.of(opt("40 x 40 cm", null, "3450.00", 0, null)),
                    List.of(photo("photo", "Your photo", true, "A clear JPG or PNG works best.")),
                    photos("20-photo-cushion")),
            new Item("other-gifts", "Scented Candle Gift Set",
                    "A candle, reed diffuser and dried flowers in a box.",
                    "A soy wax candle, a reed diffuser and dried flowers in a pink gift box. Choose your scent.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.MOTHERS_DAY, Occasion.BIRTHDAY, Occasion.OTHER),
                    List.of(opt(null, "Rose & Peony", "4250.00", 6, "2000.00"),
                            opt(null, "Vanilla", "4250.00", 3, "2000.00")),
                    List.of(), photos("21-candle-set")),
            new Item("other-gifts", "Leather Wallet Gift Box",
                    "A brown leather wallet in a ribboned gift box.",
                    "A genuine leather bifold wallet in rich brown, presented in a cream gift box with a satin ribbon.",
                    FIXED, STOCKED, 0, true, false, Set.of(Occasion.FATHERS_DAY, Occasion.BIRTHDAY, Occasion.ANNIVERSARY),
                    List.of(opt(null, "Brown", "5950.00", 4, "2900.00")), List.of(), photos("22-wallet-box")),
            new Item("chocolates", "Heart Chocolate Box",
                    "Twelve chocolates in a red heart box.",
                    "Twelve assorted chocolates and truffles in a red heart-shaped box with a pink bow.",
                    FIXED, STOCKED, 0, true, true, Set.of(Occasion.VALENTINES, Occasion.ANNIVERSARY),
                    List.of(opt("12 pieces", "Red", "2950.00", 12, "1350.00")), List.of(),
                    photos("23-heart-chocolates")),
            new Item("gift-boxes", "Baby Welcome Gift Set",
                    "A teddy, blanket and bottle to welcome a little one.",
                    "A cream teddy, a soft pink blanket and a baby bottle in a keepsake box. A sweet gift for a new "
                            + "arrival.",
                    FIXED, STOCKED, 0, false, false, Set.of(Occasion.OTHER),
                    List.of(opt(null, "Pink", "6450.00", 3, "3100.00")), List.of(), photos("24-baby-set")));
}
