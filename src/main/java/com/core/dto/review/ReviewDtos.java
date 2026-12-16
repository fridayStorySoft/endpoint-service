package com.core.dto.review;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/** Reviews / star ratings — docs/task/enhanment/review/design.md. */
public final class ReviewDtos {
    private ReviewDtos() {}

    /** Create or edit my review (rating required, tags + comment optional). */
    public record ReviewRequest(
            @NotNull(message = "เลือกจำนวนดาว") @Min(value = 1, message = "เลือกจำนวนดาว 1–5")
            @Max(value = 5, message = "เลือกจำนวนดาว 1–5") Integer rating,
            @Size(max = 5, message = "เลือกป้ายได้ไม่เกิน 5 ป้าย") List<String> tags,
            @Size(max = 300, message = "ข้อความรีวิวยาวได้ไม่เกิน 300 ตัวอักษร") String comment) {}

    /** Average stars (1 decimal) and how many visible reviews. count 0 = ยังไม่มีรีวิว (average 0). */
    public record RatingSummary(double average, long count) {
        public static final RatingSummary NONE = new RatingSummary(0, 0);
    }

    /** The caller's own review of one subject. */
    public record MyReview(Long reviewId, int rating, List<String> tags, String comment,
                           LocalDateTime createdAt, LocalDateTime updatedAt, LocalDateTime editableUntil) {}

    /**
     * A review as others see it — reviewer name shortened ("สมชาย ก.").
     * subjectLabel = what was reviewed (e.g. the post's item) — only in my own received reviews, null elsewhere.
     */
    public record ReviewItem(Long reviewId, int rating, List<String> tags, String comment,
                             String reviewerName, LocalDateTime createdAt, boolean edited, String subjectLabel) {}

    /** stars = count per star, index 0 = 1 star … index 4 = 5 stars. */
    public record ReviewPage(RatingSummary summary, List<Long> stars, List<ReviewItem> items, boolean hasMore) {}
}
