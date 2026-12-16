package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.constant.CustomerPostStatus;
import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.MyReview;
import com.core.dto.review.ReviewDtos.ReviewPage;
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
 * A customer rates the owner who delivered their post (docs/task/enhanment/review/design.md).
 * Allowed only for an own post that is COMPLETED with a linked owner, until 14 days after it was delivered;
 * the same call edits the review inside that window.
 */
@Service
@RequiredArgsConstructor
public class CustomerReviewService {

    static final String NOT_REVIEWABLE = "รีวิวได้เมื่อเจ้าของรถส่งของเสร็จแล้ว";
    static final String CARRIER_GONE = "ไม่พบบัญชีเจ้าของรถของโพสนี้";

    private final CustomerAccess access;
    private final CustomerPostRepository posts;
    private final UserRepository users;
    private final CustomerFavoriteCarrierService carriers;
    private final ReviewService reviews;

    @Transactional
    public MyReview reviewPost(String username, Long postId, ReviewRequest request) {
        User me = access.requireCustomer(username);
        CustomerPost post = posts.findMine(postId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(CustomerPostService.POST_NOT_FOUND));
        LocalDateTime deadline = reviewDeadline(post);
        if (deadline == null) {
            throw new IllegalArgumentException(NOT_REVIEWABLE);
        }
        Integer carrierId = post.getAcceptedByUserId();
        users.findById(carrierId).filter(user -> user.getDeletedAt() == null)
                .orElseThrow(() -> new IllegalArgumentException(CARRIER_GONE));
        return reviews.save(new ReviewTarget(ReviewOptions.SUBJECT_CUSTOMER_POST, post.getPostId(), me.getUserId(),
                ReviewOptions.ROLE_CUSTOMER, carrierId, ReviewOptions.ROLE_OWNER, deadline), request);
    }

    /** Reviews other customers gave an active owner — any customer may read them (to choose a carrier). */
    @Transactional(readOnly = true)
    public ReviewPage carrierReviews(String username, Integer carrierId, int page) {
        access.requireCustomer(username);
        carriers.findCarrier(carrierId);
        return reviews.page(carrierId, ReviewOptions.ROLE_OWNER, page);
    }

    /**
     * Last moment to review / edit: delivered time + 14 days. closed_at is the delivered time of a COMPLETED post;
     * without it, the end of the delivery day counts. null = this post cannot be reviewed.
     */
    public static LocalDateTime reviewDeadline(CustomerPost post) {
        if (post == null || !CustomerPostStatus.COMPLETED.equals(post.getPostStatus()) || post.getAcceptedByUserId() == null) {
            return null;
        }
        LocalDateTime delivered = post.getClosedAt() != null ? post.getClosedAt()
                : post.getDeliveryDate() == null ? null : post.getDeliveryDate().plusDays(1).atStartOfDay();
        return delivered == null ? null : delivered.plusDays(ReviewOptions.WINDOW_DAYS);
    }
}
