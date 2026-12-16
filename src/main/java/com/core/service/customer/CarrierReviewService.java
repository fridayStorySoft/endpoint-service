package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.MyReview;
import com.core.dto.review.ReviewDtos.ReviewRequest;
import com.core.entity.CustomerPost;
import com.core.repository.CustomerPostRepository;
import com.core.service.review.ReviewService;
import com.core.service.review.ReviewService.ReviewTarget;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * An owner rates the customer of a post they delivered (flow-gap fix 2026-12-12, review/design.md §6 round
 * "เจ้าของรถรีวิวลูกค้า"). Same subject and window as the customer's review: the COMPLETED post, until 14 days after
 * delivery; saving again inside the window edits it. These stars are what owners see on feed cards.
 */
@Service
@RequiredArgsConstructor
public class CarrierReviewService {

    static final String NOT_REVIEWABLE = "รีวิวลูกค้าได้เมื่อส่งของเสร็จแล้ว";
    static final String CUSTOMER_GONE = "ไม่พบบัญชีลูกค้าของโพสนี้";

    private final CustomerDeliveryRequestService requestService;
    private final CustomerPostRepository posts;
    private final UserRepository users;
    private final ReviewService reviews;

    @Transactional
    public MyReview reviewCustomer(String username, Long postId, ReviewRequest request) {
        User me = requestService.requireCarrier(username);
        CustomerPost post = posts.findById(postId)
                .filter(p -> p.getDeletedAt() == null && me.getUserId().equals(p.getAcceptedByUserId()))
                .orElseThrow(() -> new NotFoundException(CustomerPostService.POST_NOT_FOUND));
        LocalDateTime deadline = CustomerReviewService.reviewDeadline(post);
        if (deadline == null) {
            throw new IllegalArgumentException(NOT_REVIEWABLE);
        }
        users.findById(post.getCustomerUserId()).filter(user -> user.getDeletedAt() == null)
                .orElseThrow(() -> new IllegalArgumentException(CUSTOMER_GONE));
        return reviews.save(new ReviewTarget(ReviewOptions.SUBJECT_CUSTOMER_POST, post.getPostId(), me.getUserId(),
                ReviewOptions.ROLE_OWNER, post.getCustomerUserId(), ReviewOptions.ROLE_CUSTOMER, deadline), request);
    }
}
