package com.core.service.review;

import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.MyReview;
import com.core.dto.review.ReviewDtos.RatingSummary;
import com.core.dto.review.ReviewDtos.ReviewRequest;
import com.core.repository.UserReviewRepository;
import com.core.repository.UserReviewRepository.StoredReview;
import com.core.service.review.ReviewService.ReviewTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-09T08:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    @Mock private UserReviewRepository repository;
    @Mock private com.authen.repository.UserRepository users;
    @Mock private com.core.service.notification.NotificationPublisher notifications;

    private ReviewService service;

    @BeforeEach
    void setUp() {
        service = new ReviewService(repository, users, notifications, CLOCK);
    }

    private static ReviewTarget target(LocalDateTime deadline) {
        return new ReviewTarget(ReviewOptions.SUBJECT_CUSTOMER_POST, 10L, 1, ReviewOptions.ROLE_CUSTOMER,
                2, ReviewOptions.ROLE_OWNER, deadline);
    }

    @Test
    void should_save_rating_tags_and_comment_when_inside_review_window() {
        //GIVEN
        LocalDateTime deadline = NOW.plusDays(3);
        when(repository.find(ReviewOptions.SUBJECT_CUSTOMER_POST, 10L, 1, 2)).thenReturn(Optional.of(new StoredReview(
                5L, 10L, 2, 5, "ON_TIME,POLITE", "ส่งไว", "VISIBLE", deadline, NOW, null)));
        //WHEN
        MyReview saved = service.save(target(deadline), new ReviewRequest(5, List.of("on_time", "POLITE", "ON_TIME"), "  ส่งไว  "));
        //THEN
        verify(repository).upsert(ReviewOptions.SUBJECT_CUSTOMER_POST, 10L, 1, ReviewOptions.ROLE_CUSTOMER, 2,
                ReviewOptions.ROLE_OWNER, 5, "ON_TIME,POLITE", "ส่งไว", deadline, NOW);
        assertThat(saved.rating()).isEqualTo(5);
        assertThat(saved.tags()).containsExactly("ON_TIME", "POLITE");
        assertThat(saved.editableUntil()).isEqualTo(deadline);
    }

    @Test
    void should_notifyReviewee_when_reviewIsSavedForTheFirstTime() {
        //GIVEN
        LocalDateTime deadline = NOW.plusDays(3);
        StoredReview stored = new StoredReview(5L, 10L, 2, 4, null, null, "VISIBLE", deadline, NOW, null);
        when(repository.find(ReviewOptions.SUBJECT_CUSTOMER_POST, 10L, 1, 2))
                .thenReturn(Optional.empty())          // before the upsert: no review yet
                .thenReturn(Optional.of(stored));      // after the upsert
        com.authen.entity.User owner = new com.authen.entity.User();
        owner.setUserId(2);
        owner.setUsername("anucha");
        com.authen.entity.User customer = new com.authen.entity.User();
        customer.setUserId(1);
        customer.setFirstName("มาลัย");
        customer.setLastName("ใจดี");
        when(users.findById(2)).thenReturn(Optional.of(owner));
        when(users.findById(1)).thenReturn(Optional.of(customer));
        //WHEN
        service.save(target(deadline), new ReviewRequest(4, null, null));
        //THEN
        org.mockito.ArgumentCaptor<com.core.entity.Notification> sent = org.mockito.ArgumentCaptor.forClass(com.core.entity.Notification.class);
        verify(notifications).publish(sent.capture());
        assertThat(sent.getValue().getRecipientUsername()).isEqualTo("anucha");
        assertThat(sent.getValue().getNotificationType()).isEqualTo(com.core.constant.NotificationType.REVIEW_RECEIVED);
        assertThat(sent.getValue().getTitle()).contains("4 ดาว");
        assertThat(sent.getValue().getMessage()).startsWith("มาลัย จ.");
    }

    @Test
    void should_notNotifyAgain_when_existingReviewIsEdited() {
        //GIVEN
        LocalDateTime deadline = NOW.plusDays(3);
        when(repository.find(ReviewOptions.SUBJECT_CUSTOMER_POST, 10L, 1, 2)).thenReturn(Optional.of(new StoredReview(
                5L, 10L, 2, 2, null, null, "VISIBLE", deadline, NOW, null)));
        //WHEN
        service.save(target(deadline), new ReviewRequest(2, null, null));
        //THEN
        verify(notifications, never()).publish(any());
    }

    @Test
    void should_accept_review_when_now_is_exactly_the_deadline() {
        //GIVEN
        when(repository.find(anyString(), any(), any(), any())).thenReturn(Optional.of(new StoredReview(
                5L, 10L, 2, 3, null, null, "VISIBLE", NOW, NOW, null)));
        //WHEN
        MyReview saved = service.save(target(NOW), new ReviewRequest(3, null, null));
        //THEN
        assertThat(saved.rating()).isEqualTo(3);
    }

    @Test
    void should_reject_review_when_deadline_has_passed() {
        //GIVEN
        ReviewTarget late = target(NOW.minusSeconds(1));
        ReviewRequest request = new ReviewRequest(4, null, null);
        //WHEN
        //THEN
        assertThatThrownBy(() -> service.save(late, request))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(ReviewService.WINDOW_CLOSED);
        verify(repository, never()).upsert(anyString(), any(), any(), anyString(), any(), anyString(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void should_reject_praise_tag_when_rating_is_three_or_less() {
        //GIVEN
        ReviewRequest request = new ReviewRequest(2, List.of("ON_TIME"), null);
        //WHEN
        //THEN
        assertThatThrownBy(() -> service.save(target(NOW.plusDays(1)), request))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(ReviewService.TAG_INVALID);
    }

    @Test
    void should_store_no_tags_and_no_comment_when_both_are_blank() {
        //GIVEN
        LocalDateTime deadline = NOW.plusDays(1);
        when(repository.find(anyString(), any(), any(), any())).thenReturn(Optional.of(new StoredReview(
                5L, 10L, 2, 1, null, null, "VISIBLE", deadline, NOW, null)));
        //WHEN
        service.save(target(deadline), new ReviewRequest(1, List.of(" ", ""), "   "));
        //THEN
        verify(repository).upsert(anyString(), any(), any(), anyString(), any(), anyString(), eq(1), isNull(), isNull(), any(), any());
    }

    @Test
    void should_reject_comment_when_longer_than_300_characters() {
        //GIVEN
        String exactly300 = "ก".repeat(300);
        //WHEN
        //THEN
        assertThat(ReviewService.comment(exactly300)).hasSize(300);
        assertThatThrownBy(() -> ReviewService.comment(exactly300 + "ข"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(ReviewService.COMMENT_TOO_LONG);
    }

    @Test
    void should_shorten_reviewer_name_when_last_name_starts_with_a_thai_leading_vowel() {
        //GIVEN
        //WHEN
        //THEN
        assertThat(ReviewService.shortName("สมชาย", "ใจดี")).isEqualTo("สมชาย จ.");
        assertThat(ReviewService.shortName("Ann", "lee")).isEqualTo("Ann l.");
        assertThat(ReviewService.shortName("สมชาย", null)).isEqualTo("สมชาย");
        assertThat(ReviewService.shortName(" ", "ใจดี")).isEqualTo("ผู้ใช้");
    }

    @Test
    void should_return_zero_stars_when_someone_has_no_review_yet() {
        //GIVEN
        when(repository.summarize(Set.of(2, 3), ReviewOptions.ROLE_OWNER)).thenReturn(Map.of(2, new RatingSummary(4.5, 2)));
        //WHEN
        Map<Integer, RatingSummary> result = service.summaries(List.of(2, 3), ReviewOptions.ROLE_OWNER);
        //THEN
        assertThat(result).containsEntry(2, new RatingSummary(4.5, 2)).containsEntry(3, RatingSummary.NONE);
    }

    private static com.authen.entity.User account(int id, String roleName) {
        com.authen.entity.Role role = new com.authen.entity.Role();
        role.setRoleName(roleName);
        com.authen.entity.User user = new com.authen.entity.User();
        user.setUserId(id);
        user.setRole(role);
        return user;
    }

    @Test
    void should_list_my_reviews_as_owner_with_what_was_reviewed_when_account_is_an_owner_role() {
        //GIVEN
        when(users.findByUsername("anucha")).thenReturn(Optional.of(account(2, "USER_VIP_0")));
        when(repository.listVisible(2, ReviewOptions.ROLE_OWNER, 11, 0)).thenReturn(List.of(new UserReviewRepository.ReviewRow(
                5L, 5, "ON_TIME", "ดีมาก", "มาลัย", "ใจดี", NOW, null, "ข้าวสาร 10 กระสอบ")));
        when(repository.summarize(List.of(2), ReviewOptions.ROLE_OWNER)).thenReturn(Map.of(2, new RatingSummary(5, 1)));
        when(repository.starCounts(2, ReviewOptions.ROLE_OWNER)).thenReturn(List.of(0L, 0L, 0L, 0L, 1L));
        //WHEN
        var page = service.received("anucha", 0);
        //THEN
        assertThat(page.summary()).isEqualTo(new RatingSummary(5, 1));
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.reviewerName()).isEqualTo("มาลัย จ.");
            assertThat(item.subjectLabel()).isEqualTo("ข้าวสาร 10 กระสอบ");
        });
    }

    @Test
    void should_return_empty_page_when_account_is_admin() {
        //GIVEN
        when(users.findByUsername("admin")).thenReturn(Optional.of(account(1, "ADMIN")));
        //WHEN
        var page = service.received("admin", 0);
        //THEN
        assertThat(page.summary()).isEqualTo(RatingSummary.NONE);
        assertThat(page.items()).isEmpty();
        verify(repository, never()).listVisible(any(), anyString(), anyInt(), anyInt());
    }
}
