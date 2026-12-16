package com.core.service.review;

import com.core.constant.NotificationType;
import com.core.entity.Notification;
import com.core.service.notification.NotificationPublisher;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.PermissionDeniedException;
import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.MyReview;
import com.core.dto.review.ReviewDtos.RatingSummary;
import com.core.dto.review.ReviewDtos.ReviewItem;
import com.core.dto.review.ReviewDtos.ReviewPage;
import com.core.dto.review.ReviewDtos.ReviewRequest;
import com.core.repository.UserReviewRepository;
import com.core.repository.UserReviewRepository.ReviewRow;
import com.core.repository.UserReviewRepository.StoredReview;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Star ratings for every role (docs/task/enhanment/review/design.md). This class holds the rules every review shares:
 * rating 1–5, tags that fit the rating, comment ≤ 300, one review per reviewer per subject, editable until the deadline.
 * Who may review what (and the deadline) is decided by the caller, e.g. {@code CustomerReviewService} for customer posts;
 * the owner / driver rounds add their own caller and a new subject type.
 */
@Service
@RequiredArgsConstructor
public class ReviewService {

    static final String WINDOW_CLOSED = "หมดเวลารีวิวแล้ว — รีวิวได้ภายใน " + ReviewOptions.WINDOW_DAYS + " วันหลังส่งเสร็จ";
    static final String RATING_INVALID = "เลือกจำนวนดาว 1–5";
    static final String TAG_INVALID = "ป้ายรีวิวไม่ถูกต้อง";
    static final String TOO_MANY_TAGS = "เลือกป้ายได้ไม่เกิน " + ReviewOptions.MAX_TAGS + " ป้าย";
    static final String COMMENT_TOO_LONG = "ข้อความรีวิวยาวได้ไม่เกิน " + ReviewOptions.MAX_COMMENT + " ตัวอักษร";
    static final int PAGE_SIZE = 10;

    private static final String THAI_LEADING_VOWELS = "เแโใไ";

    private final UserReviewRepository reviews;
    private final UserRepository users;
    private final NotificationPublisher notifications;
    private final Clock clock;

    /** Who reviews whom, for which subject, and until when (the caller has checked the subject is reviewable). */
    public record ReviewTarget(String subjectType, Long subjectId, Integer reviewerId, String reviewerRole,
                               Integer revieweeId, String revieweeRole, LocalDateTime deadline) {}

    /** Create the review, or edit it when this reviewer already reviewed this subject. */
    @Transactional
    public MyReview save(ReviewTarget target, ReviewRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (target.deadline() == null || now.isAfter(target.deadline())) {
            throw new IllegalArgumentException(WINDOW_CLOSED);
        }
        int rating = rating(request.rating());
        String tags = tags(target.revieweeRole(), rating, request.tags());
        String comment = comment(request.comment());
        boolean isNew = reviews.find(target.subjectType(), target.subjectId(), target.reviewerId(), target.revieweeId()).isEmpty();
        // one statement: a second tap at the same time becomes an edit instead of a duplicate-key error
        reviews.upsert(target.subjectType(), target.subjectId(), target.reviewerId(), target.reviewerRole(),
                target.revieweeId(), target.revieweeRole(), rating, tags, comment, target.deadline(), now);
        if (isNew) {
            notifyReviewee(target, rating, now);
        }
        return reviews.find(target.subjectType(), target.subjectId(), target.reviewerId(), target.revieweeId())
                .map(ReviewService::toMine)
                .orElseThrow();
    }

    /** The reviewer's own reviews of these subjects, keyed by subject id. */
    @Transactional(readOnly = true)
    public Map<Long, MyReview> mine(String subjectType, Collection<Long> subjectIds, Integer reviewerId) {
        return reviews.findByReviewer(subjectType, subjectIds, reviewerId).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> toMine(entry.getValue())));
    }

    /** Stars of several people in one role. Everyone asked is in the map ({@link RatingSummary#NONE} = no review yet). */
    @Transactional(readOnly = true)
    public Map<Integer, RatingSummary> summaries(Collection<Integer> revieweeIds, String revieweeRole) {
        Set<Integer> ids = Set.copyOf(revieweeIds);
        Map<Integer, RatingSummary> found = reviews.summarize(ids, revieweeRole);
        return ids.stream().collect(Collectors.toMap(id -> id, id -> found.getOrDefault(id, RatingSummary.NONE)));
    }

    /** One page (0-based) of someone's visible reviews in one role, newest first, with the star breakdown. */
    @Transactional(readOnly = true)
    public ReviewPage page(Integer revieweeId, String revieweeRole, int page) {
        return page(revieweeId, revieweeRole, page, false);
    }

    /** My own received reviews in my current role — also says what each review was about. ADMIN = empty page. */
    @Transactional(readOnly = true)
    public ReviewPage received(String username, int page) {
        User me = users.findByUsername(username).orElseThrow(() -> new PermissionDeniedException("ไม่พบบัญชีผู้ใช้"));
        String role = ReviewOptions.roleOf(me.getRole() == null ? null : me.getRole().getRoleName());
        if (role == null) {
            return new ReviewPage(RatingSummary.NONE, List.of(0L, 0L, 0L, 0L, 0L), List.of(), false);
        }
        return page(me.getUserId(), role, page, true);
    }

    private ReviewPage page(Integer revieweeId, String revieweeRole, int page, boolean withSubject) {
        int safePage = Math.max(page, 0);
        List<ReviewRow> rows = reviews.listVisible(revieweeId, revieweeRole, PAGE_SIZE + 1, safePage * PAGE_SIZE);
        List<ReviewItem> items = rows.stream().limit(PAGE_SIZE).map(row -> new ReviewItem(row.reviewId(), row.rating(),
                splitTags(row.tags()), row.comment(), shortName(row.firstName(), row.lastName()),
                row.createdAt(), row.updatedAt() != null, withSubject ? row.subjectLabel() : null)).toList();
        RatingSummary summary = reviews.summarize(List.of(revieweeId), revieweeRole).getOrDefault(revieweeId, RatingSummary.NONE);
        return new ReviewPage(summary, reviews.starCounts(revieweeId, revieweeRole), items, rows.size() > PAGE_SIZE);
    }

    /** First save only (edits do not ring again): the reviewee is told they got stars — opens "รีวิวของฉัน". */
    private void notifyReviewee(ReviewTarget target, int rating, LocalDateTime now) {
        User reviewee = users.findById(target.revieweeId()).orElse(null);
        if (reviewee == null || reviewee.getDeletedAt() != null) {
            return;
        }
        User reviewer = users.findById(target.reviewerId()).orElse(null);
        String who = reviewer == null ? "มีคน" : shortName(reviewer.getFirstName(), reviewer.getLastName());
        boolean post = ReviewOptions.SUBJECT_CUSTOMER_POST.equals(target.subjectType());
        notifications.publish(Notification.builder()
                .recipientUsername(reviewee.getUsername())
                .notificationType(NotificationType.REVIEW_RECEIVED)
                .title("คุณได้รับรีวิวใหม่ " + rating + " ดาว")
                .message(who + " ให้คะแนนคุณ " + rating + " ดาว — ดูได้ที่โปรไฟล์ → รีวิวของฉัน")
                .postId(post && ReviewOptions.ROLE_CUSTOMER.equals(target.revieweeRole()) ? target.subjectId() : null)
                .dedupeKey(NotificationType.REVIEW_RECEIVED + ":" + target.subjectType() + ":" + target.subjectId() + ":"
                        + target.reviewerId() + ":" + target.revieweeId())
                .build());
    }

    // ---- rules ----

    static int rating(Integer value) {
        if (value == null || value < ReviewOptions.MIN_RATING || value > ReviewOptions.MAX_RATING) {
            throw new IllegalArgumentException(RATING_INVALID);
        }
        return value;
    }

    /** Tags must belong to the reviewee role and match the rating: 4–5 = praise, 1–3 = issue. Duplicates are dropped. */
    static String tags(String revieweeRole, int rating, List<String> raw) {
        if (raw == null || raw.isEmpty()) return null;
        Set<String> picked = raw.stream().filter(tag -> tag != null && !tag.isBlank())
                .map(tag -> tag.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (picked.isEmpty()) return null;
        if (picked.size() > ReviewOptions.MAX_TAGS) throw new IllegalArgumentException(TOO_MANY_TAGS);
        ReviewOptions.TagSet set = ReviewOptions.TAGS.get(revieweeRole);
        Set<String> allowed = set == null ? Set.of() : rating >= ReviewOptions.PRAISE_FROM ? set.praise() : set.issue();
        if (!allowed.containsAll(picked)) throw new IllegalArgumentException(TAG_INVALID);
        return String.join(",", picked);
    }

    static String comment(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String text = raw.strip();
        if (text.codePointCount(0, text.length()) > ReviewOptions.MAX_COMMENT) throw new IllegalArgumentException(COMMENT_TOO_LONG);
        return text;
    }

    /** First name + first letter of the last name: "สมชาย ใจดี" → "สมชาย จ." (Thai leading vowels skipped). No first name → "ผู้ใช้". */
    static String shortName(String firstName, String lastName) {
        String first = firstName == null ? "" : firstName.strip();
        if (first.isEmpty()) {
            return "ผู้ใช้";
        }
        String last = lastName == null ? "" : lastName.strip();
        int initial = last.codePoints().filter(cp -> THAI_LEADING_VOWELS.indexOf(cp) < 0 && !Character.isWhitespace(cp))
                .findFirst().orElse(-1);
        return initial < 0 ? first : first + " " + new String(Character.toChars(initial)) + ".";
    }

    static List<String> splitTags(String tags) {
        return tags == null || tags.isBlank() ? List.of() : Arrays.stream(tags.split(",")).filter(t -> !t.isBlank()).toList();
    }

    private static MyReview toMine(StoredReview row) {
        return new MyReview(row.reviewId(), row.rating(), splitTags(row.tags()), row.comment(), row.createdAt(),
                row.updatedAt(), row.editableUntil());
    }
}
