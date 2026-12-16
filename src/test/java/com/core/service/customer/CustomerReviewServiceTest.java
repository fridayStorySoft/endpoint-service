package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.CustomerPostStatus;
import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.ReviewRequest;
import com.core.entity.CustomerPost;
import com.core.repository.CustomerPostRepository;
import com.core.service.review.ReviewService;
import com.core.service.review.ReviewService.ReviewTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerReviewServiceTest {

    private static final String USERNAME = "customer1";
    private static final LocalDateTime DELIVERED = LocalDateTime.of(2026, 12, 5, 15, 0);

    @Mock private CustomerAccess access;
    @Mock private CustomerPostRepository posts;
    @Mock private UserRepository users;
    @Mock private CustomerFavoriteCarrierService carriers;
    @Mock private ReviewService reviews;

    private CustomerReviewService service;

    @BeforeEach
    void setUp() {
        service = new CustomerReviewService(access, posts, users, carriers, reviews);
        User me = new User();
        me.setUserId(1);
        lenient().when(access.requireCustomer(USERNAME)).thenReturn(me);
    }

    private static User carrier() {
        User carrier = new User();
        carrier.setUserId(2);
        return carrier;
    }

    @Test
    void should_rate_the_linked_owner_until_14_days_after_delivery_when_post_is_completed() {
        //GIVEN
        CustomerPost post = CustomerPost.builder().postId(10L).postStatus(CustomerPostStatus.COMPLETED)
                .acceptedByUserId(2).closedAt(DELIVERED).build();
        when(posts.findMine(10L, 1)).thenReturn(Optional.of(post));
        when(users.findById(2)).thenReturn(Optional.of(carrier()));
        ReviewRequest request = new ReviewRequest(5, null, null);
        //WHEN
        service.reviewPost(USERNAME, 10L, request);
        //THEN
        ArgumentCaptor<ReviewTarget> target = ArgumentCaptor.forClass(ReviewTarget.class);
        verify(reviews).save(target.capture(), any());
        assertThat(target.getValue()).isEqualTo(new ReviewTarget(ReviewOptions.SUBJECT_CUSTOMER_POST, 10L, 1,
                ReviewOptions.ROLE_CUSTOMER, 2, ReviewOptions.ROLE_OWNER, DELIVERED.plusDays(14)));
    }

    @Test
    void should_reject_review_when_post_is_not_delivered_yet() {
        //GIVEN
        CustomerPost post = CustomerPost.builder().postId(10L).postStatus(CustomerPostStatus.ACCEPTED).acceptedByUserId(2).build();
        when(posts.findMine(10L, 1)).thenReturn(Optional.of(post));
        ReviewRequest request = new ReviewRequest(5, null, null);
        //WHEN
        //THEN
        assertThatThrownBy(() -> service.reviewPost(USERNAME, 10L, request))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(CustomerReviewService.NOT_REVIEWABLE);
        verify(reviews, never()).save(any(), any());
    }

    @Test
    void should_reject_review_when_owner_account_was_deleted() {
        //GIVEN
        CustomerPost post = CustomerPost.builder().postId(10L).postStatus(CustomerPostStatus.COMPLETED)
                .acceptedByUserId(2).closedAt(DELIVERED).build();
        User deleted = carrier();
        deleted.setDeletedAt(DELIVERED);
        when(posts.findMine(10L, 1)).thenReturn(Optional.of(post));
        when(users.findById(2)).thenReturn(Optional.of(deleted));
        ReviewRequest request = new ReviewRequest(5, null, null);
        //WHEN
        //THEN
        assertThatThrownBy(() -> service.reviewPost(USERNAME, 10L, request))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(CustomerReviewService.CARRIER_GONE);
    }

    @Test
    void should_count_from_end_of_delivery_day_when_delivered_time_is_missing() {
        //GIVEN
        CustomerPost noTime = CustomerPost.builder().postStatus(CustomerPostStatus.COMPLETED).acceptedByUserId(2)
                .deliveryDate(LocalDate.of(2026, 12, 5)).build();
        CustomerPost noOwner = CustomerPost.builder().postStatus(CustomerPostStatus.COMPLETED).closedAt(DELIVERED).build();
        //WHEN
        //THEN
        assertThat(CustomerReviewService.reviewDeadline(noTime)).isEqualTo(LocalDateTime.of(2026, 12, 20, 0, 0));
        assertThat(CustomerReviewService.reviewDeadline(noOwner)).isNull();
    }
}
