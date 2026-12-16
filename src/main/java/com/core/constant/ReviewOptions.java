package com.core.constant;

import java.util.Map;
import java.util.Set;

/**
 * Reviews / star ratings (table user_reviews, docs/task/enhanment/review/design.md).
 * One review = reviewer (in a role) rates reviewee (in a role) for one subject (a finished piece of work).
 * Ratings are kept per reviewee role: an account's stars as OWNER are separate from its stars as DRIVER.
 */
public final class ReviewOptions {

    // what was reviewed — subject_id points to this table's row
    public static final String SUBJECT_CUSTOMER_POST = "CUSTOMER_POST";   // customer_posts.post_id (customer → owner)

    // role of the reviewer / reviewee at the time of the review
    public static final String ROLE_CUSTOMER = "CUSTOMER";
    public static final String ROLE_OWNER = "OWNER";       // เจ้าของรถ
    public static final String ROLE_DRIVER = "DRIVER";     // คนส่ง

    public static final String STATUS_VISIBLE = "VISIBLE";
    public static final String STATUS_HIDDEN = "HIDDEN";   // hidden by an admin (not counted, not listed)

    public static final int MIN_RATING = 1;
    public static final int MAX_RATING = 5;
    // review (and edit the review) within this many days after the work finished
    public static final int WINDOW_DAYS = 14;
    public static final int MAX_COMMENT = 300;
    public static final int MAX_TAGS = 5;
    // ratings 4–5 pick from PRAISE tags, 1–3 from ISSUE tags
    public static final int PRAISE_FROM = 4;

    public record TagSet(Set<String> praise, Set<String> issue) {}

    /** Tags a reviewer may pick, by the role of the person being reviewed (labels live in the webapp). */
    public static final Map<String, TagSet> TAGS = Map.of(
            ROLE_OWNER, new TagSet(
                    Set.of("ON_TIME", "CAREFUL", "POLITE", "EASY_CONTACT", "FAIR_PRICE"),
                    Set.of("LATE", "DAMAGED", "HARD_CONTACT", "IMPOLITE", "PRICE_CHANGED")),
            // owner → customer (flow-gap fix 2026-12-12)
            ROLE_CUSTOMER, new TagSet(
                    Set.of("CLEAR_INFO", "READY_ON_TIME", "POLITE", "EASY_CONTACT", "PAID_AS_AGREED"),
                    Set.of("WRONG_INFO", "NOT_READY", "HARD_CONTACT", "IMPOLITE", "PAYMENT_ISSUE")));

    /** Review role of an account role: CUSTOMER / DRIVER as is, ADMIN = none (null), every other role = OWNER. */
    public static String roleOf(String accountRole) {
        if (accountRole == null || AccountRole.ADMIN.equals(accountRole)) return null;
        if (AccountRole.CUSTOMER.equals(accountRole)) return ROLE_CUSTOMER;
        if (AccountRole.DRIVER.equals(accountRole)) return ROLE_DRIVER;
        return ROLE_OWNER;
    }

    private ReviewOptions() {
    }
}
