package com.core.constant;

import java.util.Map;
import java.util.Set;

/**
 * Reports (table user_reports, flow-gap fix 2026-12-12). Reason labels live in the webapp
 * ({@code src/constants/reports.js}) — codes must match.
 */
public final class ReportOptions {

    // what is reported — target_id points to: post_id · post_id · comment_id · review_id
    public static final String TYPE_DELIVERY = "DELIVERY";   // customer: "ยังไม่ได้รับของ / มีปัญหา" on a delivered post
    public static final String TYPE_POST = "POST";
    public static final String TYPE_COMMENT = "COMMENT";
    public static final String TYPE_REVIEW = "REVIEW";

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_RESOLVED = "RESOLVED";
    public static final String STATUS_REJECTED = "REJECTED";

    public static final String OTHER = "OTHER";              // needs a note

    public static final int MAX_NOTE = 500;

    public static final Map<String, Set<String>> REASONS = Map.of(
            TYPE_DELIVERY, Set.of("NOT_RECEIVED", "DAMAGED", "INCOMPLETE", "PRICE_DISPUTE", OTHER),
            TYPE_POST, Set.of("SCAM", "INAPPROPRIATE", "SPAM", "PROHIBITED_ITEM", OTHER),
            TYPE_COMMENT, Set.of("INAPPROPRIATE", "SPAM", "SCAM", "HARASSMENT", OTHER),
            TYPE_REVIEW, Set.of("FALSE_INFO", "INAPPROPRIATE", "WRONG_PERSON", OTHER));

    // what the admin did when closing a report
    public static final String ACTION_NONE = "NONE";
    public static final String ACTION_HIDE_COMMENT = "HIDE_COMMENT";
    public static final String ACTION_HIDE_REVIEW = "HIDE_REVIEW";
    public static final String ACTION_CLOSE_POST = "CLOSE_POST";

    private ReportOptions() {
    }
}
