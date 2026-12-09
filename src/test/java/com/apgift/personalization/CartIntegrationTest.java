package com.apgift.personalization;

import static com.apgift.personalization.PersonalizationTestSupport.as;
import static com.apgift.personalization.PersonalizationTestSupport.body;
import static com.apgift.personalization.PersonalizationTestSupport.cartCookie;
import static com.apgift.personalization.PersonalizationTestSupport.createProduct;
import static com.apgift.personalization.PersonalizationTestSupport.guest;
import static com.apgift.personalization.PersonalizationTestSupport.num;
import static com.apgift.personalization.PersonalizationTestSupport.product;
import static com.apgift.personalization.PersonalizationTestSupport.setCookieHeader;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.catalog.category.CategoryRepository;
import com.apgift.common.exception.ApiException;
import com.apgift.personalization.PersonalizationTestSupport.Account;
import com.apgift.personalization.api.CartCheckoutService;
import com.apgift.personalization.api.CheckoutDraft;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/** Module 3 cart tests on an isolated local PostgreSQL database (each test is rolled back). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = PersonalizationTestSupport.LOCAL_ONLY)
class CartIntegrationTest {

    private static final String CART = "/api/v1/cart";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PersonalizationTestSupport.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private CartCheckoutService checkout;

    private Account owner;
    private long category;
    /** made-to-order fixed price, two variants: 1500.00 and 1800.00 */
    private long[] bear;
    /** stocked fixed price, gift box eligible: 950.00 */
    private long bunny;
    /** quotation-required product */
    private long cake;
    /** fixed-price mug with personalization fields: 1200.00 */
    private long mug;

    @BeforeEach
    void setUp() throws Exception {
        owner = PersonalizationTestSupport.account(mockMvc, users, encoder, UserRole.OWNER);
        category = categories.findBySlug("teddy-bears").orElseThrow().getId();
        String n = Long.toString(System.nanoTime());
        bear = createProduct(mockMvc, owner.token(), product(category, "Cart Bear " + n, "FIXED_PRICE",
                "MADE_TO_ORDER", true, "[{\"size\":\"Small\",\"price\":\"1500.00\"},{\"size\":\"Large\",\"price\":\"1800.00\"}]",
                "[]"));
        bunny = createProduct(mockMvc, owner.token(), product(category, "Cart Bunny " + n, "FIXED_PRICE", "STOCKED",
                true, "[{\"color\":\"Pink\",\"price\":\"950.00\"}]", "[]"))[0];
        cake = createProduct(mockMvc, owner.token(), product(category, "Cart Cake " + n, "QUOTATION_REQUIRED",
                "MADE_TO_ORDER", false, "[{\"size\":\"1 kg\"}]", "[]"))[0];
        mug = createProduct(mockMvc, owner.token(), product(category, "Cart Mug " + n, "FIXED_PRICE", "MADE_TO_ORDER",
                false, "[{\"color\":\"White\",\"price\":\"1200.00\"}]", """
                [{"key":"name","label":"Name to print","type":"TEXT","required":true,"maxLength":20},
                 {"key":"style","label":"Style","type":"SELECT","required":false,"options":["Floral","Simple"]},
                 {"key":"artwork","label":"Reference image","type":"IMAGE_UPLOAD","required":false}]
                """))[0];
    }

    private MvcResult add(String cartToken, long variantId, int quantity) throws Exception {
        return mockMvc.perform(guest(post(CART + "/items"), cartToken)
                .content("{\"variantId\":%d,\"quantity\":%d}".formatted(variantId, quantity))).andReturn();
    }

    private void stock(long variantId, int quantity) throws Exception {
        mockMvc.perform(as(post("/api/v1/admin/inventory/adjustments"), owner.token()).content(
                "{\"variantId\":%d,\"quantityChange\":%d,\"reason\":\"OPENING_STOCK\",\"unitCost\":\"400.00\"}"
                        .formatted(variantId, quantity))).andExpect(status().is2xxSuccessful());
    }

    @Test
    void guestCartIsSecuredByHttpOnlyCookieAndCannotBeReachedByOthers() throws Exception {
        mockMvc.perform(guest(get(CART), null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.itemCount").value(0)).andExpect(jsonPath("$.guest").value(true));

        MvcResult first = add(null, bear[0], 2);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        String tokenA = cartCookie(first);
        assertThat(tokenA).hasSizeGreaterThan(40);
        assertThat(setCookieHeader(first)).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/api/v1");
        long itemId = num(first.getResponse().getContentAsString(), "$.standardItems[0].itemId");

        // another guest gets a separate cart and cannot touch the first one
        MvcResult other = add(null, bunny, 1);
        assertThat(other.getResponse().getStatus()).isEqualTo(422); // stocked and no stock yet
        String tokenB = cartCookie(mockMvc.perform(guest(post(CART + "/gift-boxes"), null)).andReturn());
        assertThat(tokenB).isNotEqualTo(tokenA);
        mockMvc.perform(guest(delete(CART + "/items/" + itemId), tokenB)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CART_ITEM_NOT_FOUND"));
        mockMvc.perform(guest(get(CART), tokenB)).andExpect(jsonPath("$.standardItems.length()").value(0));

        // forged or unknown token: no access to cart A
        mockMvc.perform(guest(get(CART), tokenA.substring(1) + "x")).andExpect(jsonPath("$.itemCount").value(0));
        // cross-site style request without the X-Requested-With header is rejected
        mockMvc.perform(post(CART + "/items").cookie(new Cookie("apg_cart", tokenA))
                .contentType("application/json").content("{\"variantId\":%d,\"quantity\":1}".formatted(bear[0])))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
        // the owner account cannot use carts
        mockMvc.perform(as(get(CART), owner.token())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CART_NOT_FOR_OWNER"));

        mockMvc.perform(guest(get(CART), tokenA)).andExpect(jsonPath("$.standardItems[0].quantity").value(2))
                .andExpect(jsonPath("$.standardItems[0].lineTotal").value("3000.00"));
    }

    @Test
    void quantitiesVariantsAndLiveAvailabilityAreValidated() throws Exception {
        MvcResult out = add(null, bunny, 1);
        assertThat(JsonPath.<String>read(out.getResponse().getContentAsString(), "$.code")).isEqualTo("OUT_OF_STOCK");
        String token = cartCookie(out);
        stock(bunny, 3);
        assertThat(JsonPath.<String>read(add(token, bunny, 4).getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INSUFFICIENT_STOCK");
        String cart = add(token, bunny, 2).getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(cart, "$.standardItems[0].availability")).isEqualTo("LOW_STOCK");
        long line = num(cart, "$.standardItems[0].itemId");
        // adding the same variant combines the line, then exceeds stock
        assertThat(JsonPath.<String>read(add(token, bunny, 2).getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INSUFFICIENT_STOCK");
        mockMvc.perform(guest(patch(CART + "/items/" + line), token).content("{\"quantity\":3}"))
                .andExpect(jsonPath("$.standardItems[0].quantity").value(3));
        assertThat(JsonPath.<String>read(add(token, bear[0], 21).getResponse().getContentAsString(), "$.code"))
                .isEqualTo("QUANTITY_LIMIT");
        mockMvc.perform(guest(post(CART + "/items"), token).content("{\"variantId\":%d,\"quantity\":0}".formatted(bear[0])))
                .andExpect(status().isBadRequest());

        // variant editing: Small -> Large changes the price; another product's variant is refused
        String withBear = add(token, bear[0], 1).getResponse().getContentAsString();
        long bearLine = ((Number) JsonPath.<List<Object>>read(withBear,
                "$.standardItems[?(@.variantId==" + bear[0] + ")].itemId").get(0)).longValue();
        mockMvc.perform(guest(patch(CART + "/items/" + bearLine), token).content("{\"variantId\":%d}".formatted(bear[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.standardItems[?(@.variantId==" + bear[1] + ")].unitPrice").value("1800.00"));
        mockMvc.perform(guest(patch(CART + "/items/" + bearLine), token).content("{\"variantId\":%d}".formatted(bunny)))
                .andExpect(jsonPath("$.code").value("VARIANT_NOT_OF_PRODUCT"));

        // stock drops after the item was added: the cart flags it and checkout is blocked
        mockMvc.perform(as(post("/api/v1/admin/inventory/adjustments"), owner.token()).content(
                "{\"variantId\":%d,\"quantityChange\":-3,\"reason\":\"DAMAGED\"}".formatted(bunny)))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(guest(get(CART), token))
                .andExpect(jsonPath("$.standardItems[?(@.variantId==" + bunny + ")].issues[0].code").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.summary.checkoutReady").value(false));
        // nothing was reserved by the cart
        mockMvc.perform(as(get("/api/v1/admin/inventory/variants/" + bunny), owner.token()))
                .andExpect(jsonPath("$.reservedQuantity").value(0));
    }

    @Test
    void customizationIsValidatedPersistedAndUnknownPricesAreNeverZero() throws Exception {
        MvcResult first = add(null, bear[0], 2);
        String token = cartCookie(first);
        // required personalization
        mockMvc.perform(guest(post(CART + "/items"), token).content("{\"variantId\":%d,\"quantity\":1}".formatted(mug)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CUSTOMIZATION_REQUIRED"));
        mockMvc.perform(guest(post(CART + "/items"), token).content(
                "{\"variantId\":%d,\"quantity\":1,\"customization\":{\"name\":\"Amaya\",\"style\":\"Neon\"}}".formatted(mug)))
                .andExpect(jsonPath("$.code").value("INVALID_CUSTOMIZATION"));
        mockMvc.perform(guest(post(CART + "/items"), token).content(
                "{\"variantId\":%d,\"quantity\":1,\"customization\":{\"name\":\"Amaya\",\"colour\":\"x\"}}".formatted(mug)))
                .andExpect(jsonPath("$.code").value("UNKNOWN_CUSTOMIZATION_FIELD"));

        // reference image upload: only usable by the cart that uploaded it
        String upload = mockMvc.perform(multipart(CART + "/uploads").file(new MockMultipartFile("file", "idea.png",
                "image/png", PersonalizationTestSupport.PNG)).cookie(new Cookie("apg_cart", token))
                .header("X-Requested-With", "XMLHttpRequest")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String fileId = JsonPath.read(upload, "$.id");
        mockMvc.perform(multipart(CART + "/uploads").file(new MockMultipartFile("file", "x.txt", "image/png",
                "not an image".getBytes())).cookie(new Cookie("apg_cart", token))
                .header("X-Requested-With", "XMLHttpRequest")).andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED"));
        String otherCart = cartCookie(add(null, bear[0], 1));
        mockMvc.perform(guest(get(CART + "/uploads/" + fileId), otherCart)).andExpect(status().isNotFound());
        mockMvc.perform(guest(get("/api/v1/files/" + fileId), null)).andExpect(status().isNotFound());
        mockMvc.perform(guest(get(CART + "/uploads/" + fileId), token)).andExpect(status().isOk());
        mockMvc.perform(guest(post(CART + "/items"), otherCart).content(
                "{\"variantId\":%d,\"quantity\":1,\"customization\":{\"name\":\"Amaya\",\"artwork\":\"%s\"}}".formatted(mug, fileId)))
                .andExpect(jsonPath("$.code").value("REFERENCE_IMAGE_NOT_FOUND"));

        mockMvc.perform(guest(post(CART + "/items"), token).content(
                "{\"variantId\":%d,\"quantity\":1,\"customization\":{\"name\":\" Amaya \",\"style\":\"Floral\",\"artwork\":\"%s\"}}"
                        .formatted(mug, fileId))).andExpect(status().isOk());
        add(token, cake, 1);
        String cart = mockMvc.perform(guest(get(CART), token)).andReturn().getResponse().getContentAsString();

        assertThat(num(cart, "$.itemCount")).isEqualTo(3);
        assertThat(JsonPath.<String>read(cart, "$.summary.standardSubtotal")).isEqualTo("3000.00");
        assertThat(JsonPath.<String>read(cart, "$.summary.knownStandardTotal")).isEqualTo("3000.00");
        assertThat(JsonPath.<String>read(cart, "$.summary.customKnownSubtotal")).isEqualTo("1200.00");
        assertThat(JsonPath.<Boolean>read(cart, "$.summary.quotationRequired")).isTrue();
        assertThat(JsonPath.<String>read(cart, "$.summary.deliveryCharge")).isEqualTo("CALCULATED_AT_CHECKOUT");
        assertThat(JsonPath.<List<String>>read(cart, "$.summary.pendingCharges"))
                .contains("Customization charge", "Item price (quotation required)");
        List<Object> cakePrice = JsonPath.read(cart, "$.customRequests[?(@.type=='QUOTATION_PRODUCT')].product.unitPrice");
        assertThat(cakePrice).containsExactly((Object) null);
        List<Object> cakeKnown = JsonPath.read(cart, "$.customRequests[?(@.type=='QUOTATION_PRODUCT')].knownSubtotal");
        assertThat(cakeKnown).containsExactly((Object) null);
        List<String> values = JsonPath.read(cart, "$.customRequests[?(@.type=='CUSTOMIZED_PRODUCT')].product.customization[*].value");
        assertThat(values).contains("Amaya", "Floral");
        List<String> files = JsonPath.read(cart, "$.customRequests[?(@.type=='CUSTOMIZED_PRODUCT')].product.customization[?(@.key=='artwork')].file.id");
        assertThat(files).containsExactly(fileId);

        // personalized lines stay separate from identical standard lines
        long mugLine = ((Number) JsonPath.<List<Object>>read(cart, "$.customRequests[?(@.type=='CUSTOMIZED_PRODUCT')].itemId").get(0)).longValue();
        mockMvc.perform(guest(patch(CART + "/items/" + mugLine), token).content("{\"customization\":{\"name\":\"Nimal\"}}"))
                .andExpect(jsonPath("$.customRequests[?(@.type=='CUSTOMIZED_PRODUCT')].product.customization[0].value").value("Nimal"));
        mockMvc.perform(guest(delete(CART + "/items/" + mugLine), token)).andExpect(jsonPath("$.itemCount").value(2));
    }

    @Test
    void giftBoxCompositionRulesAndReview() throws Exception {
        MvcResult start = mockMvc.perform(guest(post(CART + "/gift-boxes"), null)).andReturn();
        String token = cartCookie(start);
        long box = num(start.getResponse().getContentAsString(), "$.itemId");
        // starting again returns the same draft
        mockMvc.perform(guest(post(CART + "/gift-boxes"), token)).andExpect(jsonPath("$.itemId").value(box));
        mockMvc.perform(guest(get(CART + "/gift-boxes/current"), token)).andExpect(jsonPath("$.state").value("DRAFT"));

        mockMvc.perform(guest(post(CART + "/gift-boxes/" + box + "/items"), token)
                .content("{\"variantId\":%d,\"quantity\":1}".formatted(mug)))
                .andExpect(jsonPath("$.code").value("NOT_GIFT_BOX_ELIGIBLE"));
        mockMvc.perform(guest(post(CART + "/gift-boxes/" + box + "/items"), token)
                .content("{\"variantId\":%d,\"quantity\":1}".formatted(cake)))
                .andExpect(jsonPath("$.code").value("NOT_GIFT_BOX_ELIGIBLE"));
        String boxJson = mockMvc.perform(guest(post(CART + "/gift-boxes/" + box + "/items"), token)
                .content("{\"variantId\":%d,\"quantity\":2}".formatted(bear[0]))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long component = num(boxJson, "$.items[0].itemId");
        assertThat(JsonPath.<String>read(boxJson, "$.knownSubtotal")).isEqualTo("3000.00");
        mockMvc.perform(guest(patch(CART + "/gift-boxes/" + box + "/items/" + component), token).content("{\"quantity\":13}"))
                .andExpect(jsonPath("$.code").value("GIFT_BOX_FULL"));
        mockMvc.perform(guest(post(CART + "/gift-boxes/" + box + "/items"), token)
                .content("{\"variantId\":%d,\"quantity\":11}".formatted(bear[1])))
                .andExpect(jsonPath("$.code").value("GIFT_BOX_FULL"));

        // not in the cart yet, and incomplete boxes cannot be added
        mockMvc.perform(guest(get(CART), token)).andExpect(jsonPath("$.itemCount").value(0));
        mockMvc.perform(guest(post(CART + "/gift-boxes/" + box + "/add-to-cart"), token))
                .andExpect(jsonPath("$.code").value("GIFT_BOX_INCOMPLETE"));
        mockMvc.perform(guest(put(CART + "/gift-boxes/" + box + "/personalization"), token)
                .content("{\"occasion\":\"Moon landing\",\"boxStyle\":\"Ribbon Gift Box\"}"))
                .andExpect(jsonPath("$.code").value("INVALID_OPTION"));
        mockMvc.perform(guest(put(CART + "/gift-boxes/" + box + "/personalization"), token).content("""
                {"occasion":"Birthday","relationship":"Friend","recipientName":"Amaya","boxStyle":"Ribbon Gift Box",
                 "boxColour":"Rose pink","wrappingStyle":"Cream tissue and rose ribbon",
                 "giftMessage":"Happy Birthday! Hope this little surprise makes your day special."}
                """)).andExpect(jsonPath("$.readyForCart").value(true));
        mockMvc.perform(guest(put(CART + "/gift-boxes/" + box + "/personalization"), token)
                .content("{\"occasion\":\"Birthday\",\"boxStyle\":\"Ribbon Gift Box\",\"giftMessage\":\"%s\"}".formatted("x".repeat(251))))
                .andExpect(status().isBadRequest());

        // special item inside the box: pending quotation, not zero
        mockMvc.perform(guest(post(CART + "/special-requests"), token).content("""
                {"giftBoxId":%d,"itemName":"Pastel music box","categoryId":%d,"quantity":1,
                 "description":"A small pastel blue music box that plays a lullaby.","budget":"2500.00"}
                """.formatted(box, category))).andExpect(status().isOk());
        String added = mockMvc.perform(guest(post(CART + "/gift-boxes/" + box + "/add-to-cart"), token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(num(added, "$.itemCount")).isEqualTo(1);
        assertThat(JsonPath.<String>read(added, "$.customRequests[0].type")).isEqualTo("GIFT_BOX");
        assertThat(JsonPath.<String>read(added, "$.customRequests[0].knownSubtotal")).isEqualTo("3000.00");
        assertThat(JsonPath.<String>read(added, "$.customRequests[0].giftBox.specialItems[0].status"))
                .isEqualTo("AWAITING_OWNER_REVIEW");
        assertThat(JsonPath.<List<String>>read(added, "$.customRequests[0].pendingCharges"))
                .contains("Packaging", "Customization charge", "Special item price and availability");
        assertThat(JsonPath.<String>read(added, "$.summary.standardSubtotal")).isEqualTo("0.00");
        mockMvc.perform(guest(get(CART + "/gift-boxes/current"), token)).andExpect(status().isNoContent());

        // standalone special sourcing request
        mockMvc.perform(guest(post(CART + "/special-requests"), token).content("""
                {"itemName":"Plush rabbit","categoryId":%d,"quantity":1,"description":"short"}
                """.formatted(category))).andExpect(status().isBadRequest());
        mockMvc.perform(guest(post(CART + "/special-requests"), token).content("""
                {"itemName":"Plush rabbit","categoryId":%d,"quantity":1,
                 "description":"Looking for a small plush rabbit in pastel blue."}
                """.formatted(category))).andExpect(jsonPath("$.itemCount").value(2))
                .andExpect(jsonPath("$.customRequests[1].type").value("SPECIAL_REQUEST"))
                .andExpect(jsonPath("$.customRequests[1].knownSubtotal").doesNotExist());
    }

    @Test
    void guestCartMergesIntoCustomerCartAfterLogin() throws Exception {
        Account customer = PersonalizationTestSupport.account(mockMvc, users, encoder, UserRole.CUSTOMER);
        mockMvc.perform(as(post(CART + "/items"), customer.token())
                .content("{\"variantId\":%d,\"quantity\":19}".formatted(bear[0]))).andExpect(status().isOk());

        String token = cartCookie(add(null, bear[0], 3));
        mockMvc.perform(guest(post(CART + "/items"), token).content(
                "{\"variantId\":%d,\"quantity\":1,\"customization\":{\"name\":\"Amaya\"}}".formatted(mug)));
        mockMvc.perform(guest(post("/api/v1/bulk-inquiries"), token).content("{\"organizationName\":\"School\"}"))
                .andExpect(status().isCreated());

        // login is required only for checkout
        mockMvc.perform(guest(get(CART + "/checkout-draft"), token)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));

        MvcResult merged = mockMvc.perform(as(post(CART + "/merge"), customer.token())
                .cookie(new Cookie("apg_cart", token))).andExpect(status().isOk()).andReturn();
        String cart = merged.getResponse().getContentAsString();
        assertThat(cartCookie(merged)).isEmpty(); // guest cookie cleared
        assertThat(JsonPath.<Boolean>read(cart, "$.guest")).isFalse();
        assertThat(num(cart, "$.standardItems[0].quantity")).isEqualTo(20); // 19 + 3 capped at 20
        assertThat(JsonPath.<List<String>>read(cart, "$.notices[*].code")).contains("CART_MERGED", "QUANTITY_LIMITED");
        assertThat(num(cart, "$.customRequests.length()")).isEqualTo(1);
        mockMvc.perform(as(get("/api/v1/bulk-inquiries"), customer.token())).andExpect(jsonPath("$.length()").value(1));

        // the old guest token no longer opens anything
        mockMvc.perform(guest(get(CART), token)).andExpect(jsonPath("$.itemCount").value(0));

        // checkout draft for Member 4 and removal only of submitted items inside the order transaction
        CheckoutDraft draft = checkout.draftFor(customer.id());
        assertThat(draft.standardItems()).hasSize(1);
        assertThat(draft.customRequests()).hasSize(1);
        assertThat(draft.readyForCheckout()).isTrue();
        long standardId = draft.standardItems().get(0).itemId();
        assertThatThrownBy(() -> checkout.removeCheckedOutItems(customer.id(), draft.cartRevision() - 1,
                List.of(standardId))).isInstanceOf(ApiException.class).hasMessageContaining("changed");
        assertThat(checkout.removeCheckedOutItems(customer.id(), draft.cartRevision(), List.of(standardId)))
                .isEqualTo(1);
        mockMvc.perform(as(get(CART), customer.token())).andExpect(jsonPath("$.standardItems.length()").value(0))
                .andExpect(jsonPath("$.customRequests.length()").value(1));
        mockMvc.perform(as(get(CART + "/checkout-draft"), customer.token())).andExpect(status().isOk())
                .andExpect(jsonPath("$.customRequests.length()").value(1));
    }
}
