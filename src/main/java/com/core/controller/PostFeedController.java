package com.core.controller;

import com.common.dto.ApiResponse;
import com.core.dto.customer.CustomerDeliveryDtos.DeliveryRequest;
import com.core.dto.customer.CustomerDeliveryDtos.FeedPage;
import com.core.dto.customer.CustomerDeliveryDtos.FeedPost;
import com.core.dto.customer.CustomerDeliveryDtos.OfferCommand;
import com.core.dto.customer.CustomerDeliveryDtos.OfferUpdate;
import com.core.dto.customer.CustomerPostCommentRequest;
import com.core.dto.customer.CustomerPostCommentResponse;
import com.core.dto.review.ReviewDtos.ReviewPage;
import com.core.service.customer.CarrierReviewService;
import com.core.service.customer.PostOfferService;
import com.core.service.security.SecurityService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * Owners: the post feed and their offers · customers: the offers on their posts
 * (docs/task/enhanment/customer-owner-sync/design.md §4–§5).
 */
@RestController
@RequestMapping("/endpoint-core-service/api")
@Tag(name = "Post feed and offers")
@RequiredArgsConstructor
public class PostFeedController {
    private final PostOfferService offers;
    private final CarrierReviewService carrierReviews;
    private final SecurityService security;

    /** province absent = the owner's shop province · province="" = every province. */
    @GetMapping("/carrier-post-feed")
    public ApiResponse<FeedPage> feed(@RequestHeader("Authorization") String auth,
                                      @RequestParam(required = false) String province,
                                      @RequestParam(required = false) String district,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam(required = false) String vehicle,
                                      @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.success(offers.feed(username(auth), province, province == null, district, from, to, vehicle, page));
    }

    @GetMapping("/carrier-post-feed/{postId}/comments")
    public ApiResponse<List<CustomerPostCommentResponse>> comments(@RequestHeader("Authorization") String auth,
                                                                   @PathVariable Long postId) {
        return ApiResponse.success(offers.comments(username(auth), postId));
    }

    @PostMapping("/carrier-post-feed/{postId}/comments")
    public ResponseEntity<ApiResponse<CustomerPostCommentResponse>> addComment(@RequestHeader("Authorization") String auth,
                                                                               @PathVariable Long postId,
                                                                               @Valid @RequestBody CustomerPostCommentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(offers.addComment(username(auth), postId, request), "Commented"));
    }

    @DeleteMapping("/carrier-post-feed/{postId}/comments/{commentId}")
    public ApiResponse<Void> deleteComment(@RequestHeader("Authorization") String auth, @PathVariable Long postId,
                                           @PathVariable Long commentId) {
        offers.deleteComment(username(auth), postId, commentId);
        return ApiResponse.success(null);
    }

    /** Reviews owners gave this post's customer (profile sheet) — 10 a page, newest first. */
    @GetMapping("/carrier-post-feed/{postId}/customer-reviews")
    public ApiResponse<ReviewPage> customerReviews(@RequestHeader("Authorization") String auth, @PathVariable Long postId,
                                                   @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.success(offers.customerReviews(username(auth), postId, page));
    }

    /** Rate the customer of a post I delivered (until 14 days after delivery; saving again edits). */
    @PutMapping("/carrier-post-feed/{postId}/customer-review")
    public ApiResponse<com.core.dto.review.ReviewDtos.MyReview> reviewCustomer(@RequestHeader("Authorization") String auth,
                                                                              @PathVariable Long postId,
                                                                              @RequestBody com.core.dto.review.ReviewDtos.ReviewRequest request) {
        return ApiResponse.success(carrierReviews.reviewCustomer(username(auth), postId, request));
    }

    @GetMapping("/carrier-post-feed/{postId}")
    public ApiResponse<FeedPost> feedPost(@RequestHeader("Authorization") String auth, @PathVariable Long postId) {
        return ApiResponse.success(offers.feedPost(username(auth), postId));
    }

    @GetMapping("/carrier-post-offers")
    public ApiResponse<List<DeliveryRequest>> myOffers(@RequestHeader("Authorization") String auth) {
        return ApiResponse.success(offers.myOffers(username(auth)));
    }

    @PostMapping("/carrier-post-offers")
    public ApiResponse<DeliveryRequest> offer(@RequestHeader("Authorization") String auth, @Valid @RequestBody OfferCommand command) {
        return ApiResponse.success(offers.offer(username(auth), command));
    }

    @PutMapping("/carrier-post-offers/{requestId}")
    public ApiResponse<DeliveryRequest> updateOffer(@RequestHeader("Authorization") String auth, @PathVariable Long requestId,
                                                    @RequestBody OfferUpdate update) {
        return ApiResponse.success(offers.updateOffer(username(auth), requestId, update));
    }

    @PatchMapping("/carrier-post-offers/{requestId}/withdraw")
    public ApiResponse<DeliveryRequest> withdrawOffer(@RequestHeader("Authorization") String auth, @PathVariable Long requestId) {
        return ApiResponse.success(offers.withdrawOffer(username(auth), requestId));
    }

    @GetMapping("/customer-post-offers")
    public ApiResponse<List<DeliveryRequest>> customerOffers(@RequestHeader("Authorization") String auth) {
        return ApiResponse.success(offers.customerOffers(username(auth)));
    }

    @PostMapping("/customer-post-offers/{requestId}/accept")
    public ApiResponse<DeliveryRequest> acceptOffer(@RequestHeader("Authorization") String auth, @PathVariable Long requestId) {
        return ApiResponse.success(offers.acceptOffer(username(auth), requestId));
    }

    @PostMapping("/customer-post-offers/{requestId}/decline")
    public ApiResponse<DeliveryRequest> declineOffer(@RequestHeader("Authorization") String auth, @PathVariable Long requestId) {
        return ApiResponse.success(offers.declineOffer(username(auth), requestId));
    }

    private String username(String auth) {
        return security.extractUsernameFromToken(auth);
    }
}
