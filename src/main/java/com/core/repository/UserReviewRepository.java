package com.core.repository;

import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.RatingSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Table user_reviews (db/alter-add-user-reviews.sql). */
@Repository
@RequiredArgsConstructor
public class UserReviewRepository {

    private final JdbcTemplate jdbc;

    /** One stored review row. tags = comma separated codes or null. */
    public record StoredReview(Long reviewId, Long subjectId, Integer revieweeId, int rating, String tags, String comment,
                               String status, LocalDateTime editableUntil, LocalDateTime createdAt, LocalDateTime updatedAt) {}

    /** A visible review plus the reviewer's name parts (the service shortens the name). */
    public record ReviewRow(Long reviewId, int rating, String tags, String comment, String firstName, String lastName,
                            LocalDateTime createdAt, LocalDateTime updatedAt, String subjectLabel) {}

    private static final RowMapper<StoredReview> STORED = (rs, i) -> new StoredReview(
            rs.getLong("review_id"), rs.getLong("subject_id"), rs.getInt("reviewee_user_id"), rs.getInt("rating"),
            rs.getString("tags"), rs.getString("comment"), rs.getString("review_status"),
            time(rs.getTimestamp("editable_until")), time(rs.getTimestamp("created_at")), time(rs.getTimestamp("updated_at")));

    private static final String STORED_COLUMNS = """
            review_id, subject_id, reviewee_user_id, rating, tags, comment, review_status, editable_until, created_at, updated_at
            """;

    public Optional<StoredReview> find(String subjectType, Long subjectId, Integer reviewerId, Integer revieweeId) {
        return jdbc.query("SELECT " + STORED_COLUMNS + """
                FROM user_reviews
                WHERE subject_type = ? AND subject_id = ? AND reviewer_user_id = ? AND reviewee_user_id = ?
                """, STORED, subjectType, subjectId, reviewerId, revieweeId).stream().findFirst();
    }

    /** The reviewer's reviews of these subjects, keyed by subject id (hidden ones included — they are still theirs). */
    public Map<Long, StoredReview> findByReviewer(String subjectType, Collection<Long> subjectIds, Integer reviewerId) {
        if (subjectIds.isEmpty()) return Map.of();
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        List<StoredReview> rows = named.query("SELECT " + STORED_COLUMNS + """
                FROM user_reviews
                WHERE subject_type = :type AND subject_id IN (:ids) AND reviewer_user_id = :reviewer
                """, new MapSqlParameterSource().addValue("type", subjectType).addValue("ids", subjectIds)
                .addValue("reviewer", reviewerId), STORED);
        Map<Long, StoredReview> bySubject = new HashMap<>();
        rows.forEach(row -> bySubject.put(row.subjectId(), row));
        return bySubject;
    }

    /**
     * Insert the review, or — when this reviewer already reviewed this subject — change rating / tags / comment.
     * editable_until and created_at stay as first saved.
     */
    public void upsert(String subjectType, Long subjectId, Integer reviewerId, String reviewerRole, Integer revieweeId,
                       String revieweeRole, int rating, String tags, String comment, LocalDateTime editableUntil,
                       LocalDateTime now) {
        Timestamp at = Timestamp.valueOf(now);
        jdbc.update("""
                INSERT INTO user_reviews (subject_type, subject_id, reviewer_user_id, reviewer_role, reviewee_user_id,
                    reviewee_role, rating, tags, comment, editable_until, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (subject_type, subject_id, reviewer_user_id, reviewee_user_id)
                DO UPDATE SET rating = EXCLUDED.rating, tags = EXCLUDED.tags, comment = EXCLUDED.comment, updated_at = ?
                """, subjectType, subjectId, reviewerId, reviewerRole, revieweeId, revieweeRole, rating, tags, comment,
                Timestamp.valueOf(editableUntil), at, at);
    }

    /** Average + count of visible reviews per reviewee in one role. Missing key = no review yet. */
    public Map<Integer, RatingSummary> summarize(Collection<Integer> revieweeIds, String revieweeRole) {
        if (revieweeIds.isEmpty()) return Map.of();
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        Map<Integer, RatingSummary> result = new HashMap<>();
        named.query("""
                SELECT reviewee_user_id, AVG(rating) AS average, COUNT(*) AS total
                FROM user_reviews
                WHERE reviewee_user_id IN (:ids) AND reviewee_role = :role AND review_status = :visible
                GROUP BY reviewee_user_id
                """, new MapSqlParameterSource().addValue("ids", revieweeIds).addValue("role", revieweeRole)
                .addValue("visible", ReviewOptions.STATUS_VISIBLE), rs -> {
            result.put(rs.getInt("reviewee_user_id"), new RatingSummary(round(rs.getBigDecimal("average")), rs.getLong("total")));
        });
        return result;
    }

    /** Visible reviews per star for one reviewee: index 0 = 1 star … index 4 = 5 stars. */
    public List<Long> starCounts(Integer revieweeId, String revieweeRole) {
        long[] counts = new long[ReviewOptions.MAX_RATING];
        jdbc.query("""
                SELECT rating, COUNT(*) AS total FROM user_reviews
                WHERE reviewee_user_id = ? AND reviewee_role = ? AND review_status = ?
                GROUP BY rating
                """, rs -> {
            counts[rs.getInt("rating") - 1] = rs.getLong("total");
        }, revieweeId, revieweeRole, ReviewOptions.STATUS_VISIBLE);
        List<Long> list = new ArrayList<>();
        for (long c : counts) list.add(c);
        return list;
    }

    /** Newest visible reviews first. */
    public List<ReviewRow> listVisible(Integer revieweeId, String revieweeRole, int limit, int offset) {
        return jdbc.query("""
                SELECT r.review_id, r.rating, r.tags, r.comment, u.first_name, u.last_name, r.created_at, r.updated_at,
                       cp.item_text AS subject_label
                FROM user_reviews r JOIN users u ON u.user_id = r.reviewer_user_id
                LEFT JOIN customer_posts cp ON r.subject_type = 'CUSTOMER_POST' AND cp.post_id = r.subject_id
                WHERE r.reviewee_user_id = ? AND r.reviewee_role = ? AND r.review_status = ?
                ORDER BY r.created_at DESC, r.review_id DESC
                LIMIT ? OFFSET ?
                """, (rs, i) -> new ReviewRow(rs.getLong("review_id"), rs.getInt("rating"), rs.getString("tags"),
                rs.getString("comment"), rs.getString("first_name"), rs.getString("last_name"),
                time(rs.getTimestamp("created_at")), time(rs.getTimestamp("updated_at")), rs.getString("subject_label")),
                revieweeId, revieweeRole, ReviewOptions.STATUS_VISIBLE, limit, offset);
    }

    static double round(BigDecimal average) {
        return average == null ? 0 : average.setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static LocalDateTime time(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
