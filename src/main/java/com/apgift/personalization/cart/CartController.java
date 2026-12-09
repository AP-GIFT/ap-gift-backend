package com.apgift.personalization.cart;

import com.apgift.common.files.FileStorageService.FileContent;
import com.apgift.common.web.ApiPaths;
import com.apgift.personalization.api.CheckoutDraft;
import com.apgift.personalization.cart.CartDtos.AddItemRequest;
import com.apgift.personalization.cart.CartDtos.BoxItemRequest;
import com.apgift.personalization.cart.CartDtos.BoxPersonalizationRequest;
import com.apgift.personalization.cart.CartDtos.CartView;
import com.apgift.personalization.cart.CartDtos.FileRef;
import com.apgift.personalization.cart.CartDtos.GiftBoxOptions;
import com.apgift.personalization.cart.CartDtos.GiftBoxView;
import com.apgift.personalization.cart.CartDtos.QuantityRequest;
import com.apgift.personalization.cart.CartDtos.SpecialRequestRequest;
import com.apgift.personalization.cart.CartDtos.UpdateItemRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Cart, gift box builder, special requests and reference images (Issue #4). Guests use the HttpOnly cart cookie,
 * customers their access token; the owner is refused. Responses always return the recalculated cart or box.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/cart")
public class CartController {

    private final CartService cart;
    private final CartAccess access;
    private final CartCheckoutSupport checkout;

    public CartController(CartService cart, CartAccess access, CartCheckoutSupport checkout) {
        this.cart = cart;
        this.access = access;
        this.checkout = checkout;
    }

    @GetMapping
    public CartView view(HttpServletRequest request, HttpServletResponse response) {
        return cart.view(request, response);
    }

    /** Merges the guest cart cookie into the signed-in customer's cart (call after login or registration). */
    @PostMapping("/merge")
    public CartView merge(HttpServletRequest request, HttpServletResponse response) {
        return cart.merge(request, response);
    }

    @PostMapping("/items")
    public CartView addItem(HttpServletRequest request, HttpServletResponse response,
            @Valid @RequestBody AddItemRequest body) {
        return cart.addItem(request, response, body);
    }

    @PatchMapping("/items/{itemId}")
    public CartView updateItem(HttpServletRequest request, HttpServletResponse response, @PathVariable long itemId,
            @Valid @RequestBody UpdateItemRequest body) {
        return cart.updateItem(request, response, itemId, body);
    }

    @DeleteMapping("/items/{itemId}")
    public CartView removeItem(HttpServletRequest request, HttpServletResponse response, @PathVariable long itemId) {
        return cart.removeItem(request, response, itemId);
    }

    /** Checkout draft for the signed-in customer (401 LOGIN_REQUIRED for guests). Nothing is reserved. */
    @GetMapping("/checkout-draft")
    @Transactional
    public CheckoutDraft checkoutDraft(HttpServletRequest request, HttpServletResponse response) {
        long customer = access.requireCustomer();
        cart.resolve(request, response, false); // merges a leftover guest cookie first
        return checkout.draft(customer);
    }

    @PostMapping(path = "/uploads", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileRef> upload(HttpServletRequest request, HttpServletResponse response,
            @RequestParam("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cart.upload(request, response, file));
    }

    @GetMapping("/uploads/{publicId}")
    public ResponseEntity<InputStreamResource> download(HttpServletRequest request, HttpServletResponse response,
            @PathVariable UUID publicId) {
        FileContent content = cart.openUpload(request, response, publicId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.file().getContentType()))
                .contentLength(content.file().getSizeBytes())
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(content.file().getOriginalName()).build().toString())
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .body(new InputStreamResource(content.stream()));
    }

    // ----- gift boxes

    @GetMapping("/gift-boxes/options")
    public GiftBoxOptions giftBoxOptions() {
        return cart.giftBoxOptions();
    }

    /** The gift box currently being built, or 204 when there is none. */
    @GetMapping("/gift-boxes/current")
    public ResponseEntity<GiftBoxView> currentBox(HttpServletRequest request, HttpServletResponse response) {
        GiftBoxView box = cart.currentBox(request, response);
        return box == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(box);
    }

    @PostMapping("/gift-boxes")
    public GiftBoxView startBox(HttpServletRequest request, HttpServletResponse response) {
        return cart.startBox(request, response);
    }

    @GetMapping("/gift-boxes/{boxId}")
    public GiftBoxView box(HttpServletRequest request, HttpServletResponse response, @PathVariable long boxId) {
        return cart.box(request, response, boxId);
    }

    @DeleteMapping("/gift-boxes/{boxId}")
    public CartView removeBox(HttpServletRequest request, HttpServletResponse response, @PathVariable long boxId) {
        return cart.removeItem(request, response, boxId);
    }

    @PostMapping("/gift-boxes/{boxId}/items")
    public GiftBoxView addBoxItem(HttpServletRequest request, HttpServletResponse response,
            @PathVariable long boxId, @Valid @RequestBody BoxItemRequest body) {
        return cart.addBoxItem(request, response, boxId, body);
    }

    @PatchMapping("/gift-boxes/{boxId}/items/{componentId}")
    public GiftBoxView updateBoxItem(HttpServletRequest request, HttpServletResponse response,
            @PathVariable long boxId, @PathVariable long componentId, @Valid @RequestBody QuantityRequest body) {
        return cart.updateBoxItem(request, response, boxId, componentId, body.quantity());
    }

    @DeleteMapping("/gift-boxes/{boxId}/items/{componentId}")
    public GiftBoxView removeBoxItem(HttpServletRequest request, HttpServletResponse response,
            @PathVariable long boxId, @PathVariable long componentId) {
        return cart.removeBoxItem(request, response, boxId, componentId);
    }

    @PutMapping("/gift-boxes/{boxId}/personalization")
    public GiftBoxView personalize(HttpServletRequest request, HttpServletResponse response,
            @PathVariable long boxId, @Valid @RequestBody BoxPersonalizationRequest body) {
        return cart.personalizeBox(request, response, boxId, body);
    }

    @PostMapping("/gift-boxes/{boxId}/add-to-cart")
    public CartView addBoxToCart(HttpServletRequest request, HttpServletResponse response,
            @PathVariable long boxId) {
        return cart.addBoxToCart(request, response, boxId);
    }

    // ----- special sourcing requests

    @PostMapping("/special-requests")
    public CartView addSpecialRequest(HttpServletRequest request, HttpServletResponse response,
            @Valid @RequestBody SpecialRequestRequest body) {
        return cart.addSpecialRequest(request, response, body);
    }

    @PutMapping("/special-requests/{itemId}")
    public CartView updateSpecialRequest(HttpServletRequest request, HttpServletResponse response,
            @PathVariable long itemId, @Valid @RequestBody SpecialRequestRequest body) {
        return cart.updateSpecialRequest(request, response, itemId, body);
    }
}
