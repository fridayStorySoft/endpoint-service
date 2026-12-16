package com.core.service.admin;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.constant.ReportOptions;
import com.core.constant.ReviewOptions;
import com.core.dto.report.ReportDtos.AdminReport;
import com.core.dto.report.ReportDtos.AdminReportPage;
import com.core.dto.report.ReportDtos.AdminReview;
import com.core.dto.report.ReportDtos.AdminReviewPage;
import com.core.dto.report.ReportDtos.ResolveCommand;
import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerPost;
import com.core.entity.CustomerPostComment;
import com.core.entity.Notification;
import com.core.entity.Order;
import com.core.entity.UserReport;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerPostCommentRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.OrderRepository;
import com.core.repository.UserReportRepository;
import com.core.service.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Admin menu "รายงาน" (flow-gap fix 2026-12-12): reports from users, closing them (optionally hiding the comment /
 * review or closing the post), and every review with hide / show. Each action is written to the audit log.
 */
@Service
@RequiredArgsConstructor
public class AdminModerationService {

    static final int PAGE_SIZE = 50;
    static final String REPORT_NOT_FOUND = "ไม่พบเรื่องนี้";
    static final String REPORT_CLOSED = "เรื่องนี้ปิดไปแล้ว";
    static final String ACTION_INVALID = "การจัดการนี้ใช้กับเรื่องนี้ไม่ได้";
    static final String POST_NOT_OPEN = "ปิดได้เฉพาะโพสที่ยังรอคนรับ — โพสที่มีคนรับแล้วจัดการที่เมนูออเดอร์/งาน";
    static final String NOTE_TOO_LONG = "หมายเหตุยาวได้ไม่เกิน " + ReportOptions.MAX_NOTE + " ตัวอักษร";
    static final String REVIEW_NOT_FOUND = "ไม่พบรีวิวนี้";

    private final AdminService adminService;
    private final AdminAuditService audit;
    private final UserReportRepository reports;
    private final CustomerPostRepository posts;
    private final CustomerPostCommentRepository comments;
    private final CustomerDeliveryRequestRepository requests;
    private final OrderRepository orders;
    private final UserRepository users;
    private final NotificationPublisher notifications;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    // ---- reports ----

    @Transactional(readOnly = true)
    public AdminReportPage listReports(String adminUsername, String status, int page) {
        adminService.requireAdmin(adminUsername);
        String wanted = status == null || status.isBlank() || "ALL".equalsIgnoreCase(status) ? null
                : status.trim().toUpperCase(Locale.ROOT);
        int safePage = Math.max(page, 0);
        List<UserReport> found = reports.findForAdmin(wanted, PageRequest.of(safePage, PAGE_SIZE + 1));
        List<UserReport> shown = found.stream().limit(PAGE_SIZE).toList();
        Map<Integer, User> reporters = users.findAllById(shown.stream().map(UserReport::getReporterUserId).distinct().toList())
                .stream().collect(Collectors.toMap(User::getUserId, Function.identity()));
        List<AdminReport> items = shown.stream().map(r -> toAdminReport(r, reporters.get(r.getReporterUserId()))).toList();
        return new AdminReportPage(items, found.size() > PAGE_SIZE, reports.countByReportStatus(ReportOptions.STATUS_OPEN));
    }

    @Transactional
    public AdminReport resolve(String adminUsername, Long reportId, ResolveCommand command) {
        User admin = adminService.requireAdmin(adminUsername);
        UserReport report = reports.findForUpdate(reportId).orElseThrow(() -> new IllegalArgumentException(REPORT_NOT_FOUND));
        if (!ReportOptions.STATUS_OPEN.equals(report.getReportStatus())) {
            throw new IllegalArgumentException(REPORT_CLOSED);
        }
        boolean reject = command != null && command.reject();
        String action = command == null || command.action() == null || command.action().isBlank() ? ReportOptions.ACTION_NONE
                : command.action().trim().toUpperCase(Locale.ROOT);
        String note = command == null || command.note() == null || command.note().isBlank() ? null : command.note().strip();
        if (note != null && note.length() > ReportOptions.MAX_NOTE) {
            throw new IllegalArgumentException(NOTE_TOO_LONG);
        }
        if (reject && !ReportOptions.ACTION_NONE.equals(action)) {
            throw new IllegalArgumentException(ACTION_INVALID);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        applyAction(report, action, admin.getUsername(), now);

        String status = reject ? ReportOptions.STATUS_REJECTED : ReportOptions.STATUS_RESOLVED;
        // everyone who reported the same thing gets the same answer
        List<UserReport> same = reports.findForAdmin(ReportOptions.STATUS_OPEN, PageRequest.of(0, 500)).stream()
                .filter(r -> r.getReportType().equals(report.getReportType()) && r.getTargetId().equals(report.getTargetId()))
                .toList();
        for (UserReport r : same.isEmpty() ? List.of(report) : same) {
            r.setReportStatus(status);
            r.setResolutionNote(note);
            r.setResolvedBy(admin.getUsername());
            r.setResolvedAt(now);
            reports.save(r);
            notifyReporter(r, reject, note);
        }
        if (ReportOptions.TYPE_DELIVERY.equals(report.getReportType())) {
            notifyCarrierOfResult(report, reject, note);
        }
        audit.log(admin.getUsername(), reject ? "REPORT_REJECTED" : "REPORT_RESOLVED", "REPORT", report.getReportId(),
                report.getReportType() + " #" + report.getTargetId(),
                (ReportOptions.ACTION_NONE.equals(action) ? "" : action + " · ") + (note == null ? "" : note));
        User reporter = users.findById(report.getReporterUserId()).orElse(null);
        return toAdminReport(report, reporter);
    }

    private void applyAction(UserReport report, String action, String admin, LocalDateTime now) {
        String type = report.getReportType();
        switch (action) {
            case ReportOptions.ACTION_NONE -> { }
            case ReportOptions.ACTION_HIDE_COMMENT -> {
                if (!ReportOptions.TYPE_COMMENT.equals(type)) throw new IllegalArgumentException(ACTION_INVALID);
                comments.findById(report.getTargetId()).filter(c -> c.getDeletedAt() == null).ifPresent(c -> {
                    c.setDeletedAt(now);
                    c.setDeletedBy(admin);
                    comments.save(c);
                });
            }
            case ReportOptions.ACTION_HIDE_REVIEW -> {
                if (!ReportOptions.TYPE_REVIEW.equals(type)) throw new IllegalArgumentException(ACTION_INVALID);
                setReviewStatus(report.getTargetId(), true, admin, now);
            }
            case ReportOptions.ACTION_CLOSE_POST -> {
                if (!ReportOptions.TYPE_POST.equals(type)) throw new IllegalArgumentException(ACTION_INVALID);
                closePost(report.getTargetId(), now, admin);
            }
            default -> throw new IllegalArgumentException(ACTION_INVALID);
        }
    }

    /** Only a post still waiting for an owner: it becomes CANCELLED, waiting offers close, the customer is told. */
    private void closePost(Long postId, LocalDateTime now, String admin) {
        CustomerPost post = posts.findById(postId).filter(p -> p.getDeletedAt() == null)
                .orElseThrow(() -> new IllegalArgumentException(REPORT_NOT_FOUND));
        if (!CustomerPostStatus.OPEN.equals(post.getPostStatus())) {
            throw new IllegalArgumentException(POST_NOT_OPEN);
        }
        post.setPostStatus(CustomerPostStatus.CANCELLED);
        post.setClosedAt(now);
        post.setUpdatedAt(now);
        post.setUpdatedBy(admin);
        posts.save(post);
        for (CustomerDeliveryRequest pending : requests.findAllByPost_PostIdAndStatus(postId, CustomerDeliveryRequest.Status.PENDING)) {
            pending.setStatus(CustomerDeliveryRequest.Status.CANCELLED);
            pending.setRespondedAt(now);
            pending.setUpdatedAt(now);
            users.findById(pending.getCarrierUserId()).ifPresent(owner -> publish(owner.getUsername(),
                    NotificationType.POST_OFFER_CLOSED, "โพสนี้ปิดแล้ว", "โพส “" + post.getItemText() + "” ถูกผู้ดูแลระบบปิด",
                    postId, NotificationType.POST_OFFER_CLOSED + ":" + pending.getRequestId()));
        }
        users.findById(post.getCustomerUserId()).ifPresent(customer -> publish(customer.getUsername(),
                NotificationType.POST_CLOSED_BY_ADMIN, "โพส “" + post.getItemText() + "” ถูกปิด",
                "ผู้ดูแลระบบปิดโพสนี้เพราะไม่ตรงตามข้อกำหนด — สอบถามได้ที่ผู้ดูแลระบบ", postId,
                NotificationType.POST_CLOSED_BY_ADMIN + ":" + postId));
    }

    private void notifyReporter(UserReport report, boolean reject, String note) {
        users.findById(report.getReporterUserId()).ifPresent(reporter -> publish(reporter.getUsername(),
                NotificationType.REPORT_CLOSED,
                reject ? "ผู้ดูแลระบบตรวจเรื่องที่คุณแจ้งแล้ว — ไม่พบปัญหา" : "ผู้ดูแลระบบจัดการเรื่องที่คุณแจ้งแล้ว",
                "เรื่อง #" + report.getReportId() + (note == null ? "" : " · " + note),
                report.getPostId(), NotificationType.REPORT_CLOSED + ":" + report.getReportId()));
    }

    private void notifyCarrierOfResult(UserReport report, boolean reject, String note) {
        if (report.getPostId() == null) return;
        posts.findById(report.getPostId()).map(CustomerPost::getAcceptedByUserId).flatMap(users::findById)
                .ifPresent(owner -> publish(owner.getUsername(), NotificationType.REPORT_CLOSED,
                        reject ? "เรื่องที่ลูกค้าแจ้งปิดแล้ว — ไม่พบปัญหา" : "ผู้ดูแลระบบจัดการเรื่องที่ลูกค้าแจ้งแล้ว",
                        "เรื่อง #" + report.getReportId() + (note == null ? "" : " · " + note), null,
                        NotificationType.REPORT_CLOSED + ":owner:" + report.getReportId()));
    }

    private void publish(String recipient, String type, String title, String message, Long postId, String key) {
        notifications.publish(Notification.builder().recipientUsername(recipient).notificationType(type)
                .title(title).message(message).postId(postId).dedupeKey(key).build());
    }

    private AdminReport toAdminReport(UserReport r, User reporter) {
        String targetText = null;
        String targetAuthor = null;
        String targetState = null;
        CustomerPost post = r.getPostId() == null ? null : posts.findById(r.getPostId()).orElse(null);
        switch (r.getReportType()) {
            case ReportOptions.TYPE_COMMENT -> {
                CustomerPostComment c = comments.findById(r.getTargetId()).orElse(null);
                if (c != null) {
                    targetText = c.getBody();
                    targetAuthor = users.findById(c.getAuthorUserId()).map(AdminModerationService::name).orElse(null);
                    targetState = c.getDeletedAt() == null ? "VISIBLE" : "HIDDEN";
                }
            }
            case ReportOptions.TYPE_REVIEW -> {
                List<String[]> rows = jdbc.query("""
                        SELECT r.rating, r.comment, r.review_status, u.first_name, u.last_name, u.username
                        FROM user_reviews r JOIN users u ON u.user_id = r.reviewer_user_id WHERE r.review_id = ?
                        """, (rs, i) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3),
                        name(rs.getString(4), rs.getString(5), rs.getString(6))}, r.getTargetId());
                if (!rows.isEmpty()) {
                    String[] row = rows.getFirst();
                    targetText = row[0] + " ดาว" + (row[1] == null ? "" : " · " + row[1]);
                    targetState = row[2];
                    targetAuthor = row[3];
                }
            }
            default -> {
                if (post != null) {
                    targetText = post.getItemText() + (post.getNote() == null ? "" : " · " + post.getNote());
                    targetState = post.getPostStatus();
                }
            }
        }
        String customerName = post == null ? null : users.findById(post.getCustomerUserId()).map(AdminModerationService::name).orElse(null);
        if (targetAuthor == null && post != null) {
            targetAuthor = customerName;
        }
        String carrierName = post == null || post.getAcceptedByUserId() == null ? null
                : users.findById(post.getAcceptedByUserId()).map(AdminModerationService::name).orElse(null);
        String orderCode = post == null || post.getOrderId() == null ? null
                : orders.findById(post.getOrderId()).map(Order::getOrderCode).orElse(null);
        return new AdminReport(r.getReportId(), r.getReportType(), r.getTargetId(), r.getPostId(), r.getReason(), r.getNote(),
                r.getReportStatus(), r.getResolutionNote(), r.getResolvedBy(), r.getResolvedAt(), r.getCreatedAt(),
                reporter == null ? null : reporter.getUsername(), reporter == null ? null : name(reporter),
                reporter == null || reporter.getRole() == null ? null : reporter.getRole().getRoleName(),
                targetText, targetAuthor, targetState, post == null ? null : post.getItemText(),
                post == null ? null : post.getPostStatus(), customerName, carrierName, orderCode);
    }

    // ---- reviews ----

    /** Every review (hidden ones too), newest first; q = part of a reviewer / reviewee username or name, or the comment. */
    @Transactional(readOnly = true)
    public AdminReviewPage listReviews(String adminUsername, String query, int page) {
        adminService.requireAdmin(adminUsername);
        String pattern = AdminService.pattern(query);
        int safePage = Math.max(page, 0);
        List<AdminReview> rows = jdbc.query("""
                SELECT r.review_id, r.subject_type, r.subject_id, p.item_text, a.username AS a_user, a.first_name AS a_first,
                       a.last_name AS a_last, r.reviewer_role, b.username AS b_user, b.first_name AS b_first,
                       b.last_name AS b_last, r.reviewee_role, r.rating, r.tags, r.comment, r.review_status, r.created_at
                FROM user_reviews r
                JOIN users a ON a.user_id = r.reviewer_user_id
                JOIN users b ON b.user_id = r.reviewee_user_id
                LEFT JOIN customer_posts p ON r.subject_type = 'CUSTOMER_POST' AND p.post_id = r.subject_id
                WHERE lower(a.username) LIKE ? OR lower(b.username) LIKE ?
                   OR lower(coalesce(a.first_name, '') || ' ' || coalesce(a.last_name, '')) LIKE ?
                   OR lower(coalesce(b.first_name, '') || ' ' || coalesce(b.last_name, '')) LIKE ?
                   OR lower(coalesce(r.comment, '')) LIKE ?
                ORDER BY r.created_at DESC, r.review_id DESC
                LIMIT ? OFFSET ?
                """, (rs, i) -> new AdminReview(rs.getLong("review_id"), rs.getString("subject_type"), rs.getLong("subject_id"),
                rs.getString("item_text"), rs.getString("a_user"), name(rs.getString("a_first"), rs.getString("a_last"), rs.getString("a_user")),
                rs.getString("reviewer_role"), rs.getString("b_user"),
                name(rs.getString("b_first"), rs.getString("b_last"), rs.getString("b_user")), rs.getString("reviewee_role"),
                rs.getInt("rating"), rs.getString("tags") == null ? List.of() : Arrays.asList(rs.getString("tags").split(",")),
                rs.getString("comment"), rs.getString("review_status"), rs.getTimestamp("created_at").toLocalDateTime()),
                pattern, pattern, pattern, pattern, pattern, PAGE_SIZE + 1, safePage * PAGE_SIZE);
        return new AdminReviewPage(rows.stream().limit(PAGE_SIZE).toList(), rows.size() > PAGE_SIZE);
    }

    @Transactional
    public void hideReview(String adminUsername, Long reviewId, boolean hidden) {
        User admin = adminService.requireAdmin(adminUsername);
        setReviewStatus(reviewId, hidden, admin.getUsername(), LocalDateTime.now(clock));
        audit.log(admin.getUsername(), hidden ? "REVIEW_HIDDEN" : "REVIEW_SHOWN", "REVIEW", reviewId, "รีวิว #" + reviewId, null);
    }

    private void setReviewStatus(Long reviewId, boolean hidden, String admin, LocalDateTime now) {
        int changed = jdbc.update("""
                UPDATE user_reviews SET review_status = ?, hidden_at = ?, hidden_by = ? WHERE review_id = ?
                """, hidden ? ReviewOptions.STATUS_HIDDEN : ReviewOptions.STATUS_VISIBLE,
                hidden ? Timestamp.valueOf(now) : null, hidden ? admin : null, reviewId);
        if (changed == 0) {
            throw new IllegalArgumentException(REVIEW_NOT_FOUND);
        }
    }

    // ---- helpers ----

    static String name(User user) {
        return name(user.getFirstName(), user.getLastName(), user.getUsername());
    }

    static String name(String first, String last, String username) {
        String text = (Objects.toString(first, "") + " " + Objects.toString(last, "")).trim();
        return text.isEmpty() ? username : text;
    }
}
