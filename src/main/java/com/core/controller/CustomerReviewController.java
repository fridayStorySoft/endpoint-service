package com.core.controller;

import com.common.dto.ApiResponse;
import com.core.dto.review.ReviewDtos.MyReview;
import com.core.dto.review.ReviewDtos.ReviewPage;
import com.core.dto.review.ReviewDtos.ReviewRequest;
import com.core.service.customer.CustomerReviewService;
import com.core.service.security.SecurityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/endpoint-core-service/api")
@Tag(name = "Customer reviews")
@RequiredArgsConstructor
public class CustomerReviewController {
    private final CustomerReviewService reviews;
    private final SecurityService security;

    @PutMapping("/customer-posts/{postId}/review")
    @Operation(summary = "Rate (or edit the rating of) the owner who delivered my post")
    public ApiResponse<MyReview> review(@RequestHeader("Authorization") String auth, @PathVariable Long postId,
                                        @Valid @RequestBody ReviewRequest request) {
        return ApiResponse.success(reviews.reviewPost(security.extractUsernameFromToken(auth), postId, request));
    }

    @GetMapping("/customer-carriers/{carrierId}/reviews")
    @Operation(summary = "Star breakdown and reviews of an owner (newest first, 10 per page)")
    public ApiResponse<ReviewPage> carrierReviews(@RequestHeader("Authorization") String auth, @PathVariable Integer carrierId,
                                                  @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.success(reviews.carrierReviews(security.extractUsernameFromToken(auth), carrierId, page));
    }
}
