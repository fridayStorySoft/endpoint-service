package com.core.dto.report;

import java.time.LocalDateTime;
import java.util.List;

/** Reports (flow-gap fix 2026-12-12). */
public final class ReportDtos {
    private ReportDtos() {}

    /** type DELIVERY / POST / COMMENT / REVIEW · targetId = post / comment / review id · reason from ReportOptions. */
    public record ReportCommand(String type, Long targetId, Long postId, String reason, String note) {}

    /** What the reporter gets back. */
    public record ReportResponse(Long reportId, String type, Long targetId, String reason, String status,
                                 LocalDateTime createdAt) {}

    /**
     * An admin's view of one report: who reported what, why, a preview of the target, and its current state.
     * targetState: comment VISIBLE / HIDDEN · review VISIBLE / HIDDEN · post its post_status.
     */
    public record AdminReport(Long reportId, String type, Long targetId, Long postId, String reason, String note,
                              String status, String resolutionNote, String resolvedBy, LocalDateTime resolvedAt,
                              LocalDateTime createdAt, String reporterUsername, String reporterName, String reporterRole,
                              String targetText, String targetAuthor, String targetState, String postItem,
                              String postStatus, String customerName, String carrierName, String orderCode) {}

    public record AdminReportPage(List<AdminReport> items, boolean hasMore, long openCount) {}

    /** reject = the report was not a real problem · action = what the admin did (ReportOptions.ACTION_*). */
    public record ResolveCommand(boolean reject, String action, String note) {}

    public record AdminReview(Long reviewId, String subjectType, Long subjectId, String subjectLabel, String reviewerUsername,
                              String reviewerName, String reviewerRole, String revieweeUsername, String revieweeName,
                              String revieweeRole, int rating, List<String> tags, String comment, String status,
                              LocalDateTime createdAt) {}

    public record AdminReviewPage(List<AdminReview> items, boolean hasMore) {}
}
