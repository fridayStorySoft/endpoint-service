package com.core.service.report;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.common.exception.PermissionDeniedException;
import com.core.constant.AccountRole;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.constant.ReportOptions;
import com.core.dto.report.ReportDtos.ReportCommand;
import com.core.dto.report.ReportDtos.ReportResponse;
import com.core.entity.CustomerPost;
import com.core.entity.CustomerPostComment;
import com.core.entity.Notification;
import com.core.entity.UserReport;
import com.core.repository.CustomerPostCommentRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.UserReportRepository;
import com.core.service.customer.CustomerReviewService;
import com.core.service.customer.PostOfferService;
import com.core.service.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Anyone (not ADMIN) reports a problem for an admin to check (flow-gap fix 2026-12-12):
 * <ul>
 *   <li>DELIVERY — the customer of a delivered post, within the 14-day review window ("ยังไม่ได้รับของ / มีปัญหา"); the
 *       owner who delivered is told. The post status does not change by itself — the admin decides (e.g. order reset).</li>
 *   <li>POST — an owner who can see the post (feed, or the post they got).</li>
 *   <li>COMMENT — the post's customer, or an owner who can see the post; not your own comment.</li>
 *   <li>REVIEW — only the person the review is about.</li>
 * </ul>
 * One open report per reporter per target: reporting again returns the open one. Every active admin is told.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    static final String TYPE_INVALID = "ประเภทการแจ้งไม่ถูกต้อง";
    static final String REASON_INVALID = "เลือกเหตุผลก่อน";
    static final String NOTE_REQUIRED = "บอกรายละเอียดเพิ่มอีกนิด";
    static final String NOTE_TOO_LONG = "รายละเอียดยาวได้ไม่เกิน " + ReportOptions.MAX_NOTE + " ตัวอักษร";
    static final String NOT_FOUND = "ไม่พบสิ่งที่ต้องการแจ้ง";
    static final String DELIVERY_WINDOW = "แจ้งปัญหาการส่งได้หลังส่งเสร็จ ภายใน 14 วัน";
    static final String OWN_COMMENT = "แจ้งคอมเมนต์ของตัวเองไม่ได้ — ลบเองได้เลย";
    static final String NOT_ALLOWED = "ไม่มีสิทธิ์ทำรายการนี้";

    private final UserRepository users;
    private final UserReportRepository reports;
    private final CustomerPostRepository posts;
    private final CustomerPostCommentRepository comments;
    private final PostOfferService postOffers;
    private final NotificationPublisher notifications;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    private record Target(Long postId, CustomerPost post) {}

    @Transactional
    public ReportResponse report(String username, ReportCommand command) {
        User me = users.findByUsername(username)
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()) && u.getDeletedAt() == null)
                .orElseThrow(() -> new PermissionDeniedException(NOT_ALLOWED));
        String role = me.getRole() == null ? null : me.getRole().getRoleName();
        if (role == null || AccountRole.ADMIN.equals(role)) {
            throw new PermissionDeniedException(NOT_ALLOWED);
        }
        if (command == null || command.targetId() == null) {
            throw new IllegalArgumentException(NOT_FOUND);
        }
        String type = upper(command.type());
        Set<String> reasons = ReportOptions.REASONS.get(type);
        if (reasons == null) {
            throw new IllegalArgumentException(TYPE_INVALID);
        }
        String reason = upper(command.reason());
        if (!reasons.contains(reason)) {
            throw new IllegalArgumentException(REASON_INVALID);
        }
        String note = command.note() == null || command.note().isBlank() ? null : command.note().strip();
        if (note == null && ReportOptions.OTHER.equals(reason)) {
            throw new IllegalArgumentException(NOTE_REQUIRED);
        }
        if (note != null && note.length() > ReportOptions.MAX_NOTE) {
            throw new IllegalArgumentException(NOTE_TOO_LONG);
        }
        Target target = switch (type) {
            case ReportOptions.TYPE_DELIVERY -> deliveryTarget(me, role, command.targetId());
            case ReportOptions.TYPE_POST -> postTarget(me, role, command.targetId());
            case ReportOptions.TYPE_COMMENT -> commentTarget(me, role, command.targetId());
            default -> reviewTarget(me, command.targetId());
        };
        var open = reports.findByReportTypeAndTargetIdAndReporterUserIdAndReportStatus(type, command.targetId(),
                me.getUserId(), ReportOptions.STATUS_OPEN);
        if (open.isPresent()) {
            return toResponse(open.get());
        }
        UserReport saved = reports.save(UserReport.builder()
                .reportType(type).targetId(command.targetId()).postId(target.postId())
                .reporterUserId(me.getUserId()).reason(reason).note(note)
                .reportStatus(ReportOptions.STATUS_OPEN).createdAt(LocalDateTime.now(clock)).build());
        notifyAdmins(saved, target);
        if (ReportOptions.TYPE_DELIVERY.equals(type)) {
            notifyCarrierOfDispute(saved, target.post());
        }
        return toResponse(saved);
    }

    // ---- who may report what ----

    private Target deliveryTarget(User me, String role, Long postId) {
        if (!AccountRole.CUSTOMER.equals(role)) {
            throw new PermissionDeniedException(NOT_ALLOWED);
        }
        CustomerPost post = posts.findMine(postId, me.getUserId()).orElseThrow(() -> new NotFoundException(NOT_FOUND));
        LocalDateTime deadline = CustomerReviewService.reviewDeadline(post);
        if (!CustomerPostStatus.COMPLETED.equals(post.getPostStatus()) || deadline == null
                || LocalDateTime.now(clock).isAfter(deadline)) {
            throw new IllegalArgumentException(DELIVERY_WINDOW);
        }
        return new Target(post.getPostId(), post);
    }

    private Target postTarget(User me, String role, Long postId) {
        if (!AccountRole.isOwner(role)) {
            throw new PermissionDeniedException(NOT_ALLOWED);
        }
        CustomerPost post = postOffers.requireVisiblePost(me, postId);
        return new Target(post.getPostId(), post);
    }

    private Target commentTarget(User me, String role, Long commentId) {
        CustomerPostComment comment = comments.findById(commentId).filter(c -> c.getDeletedAt() == null)
                .orElseThrow(() -> new NotFoundException(NOT_FOUND));
        if (me.getUserId().equals(comment.getAuthorUserId())) {
            throw new IllegalArgumentException(OWN_COMMENT);
        }
        CustomerPost post;
        if (AccountRole.CUSTOMER.equals(role)) {
            post = posts.findMine(comment.getPostId(), me.getUserId()).orElseThrow(() -> new NotFoundException(NOT_FOUND));
        } else if (AccountRole.isOwner(role)) {
            post = postOffers.requireVisiblePost(me, comment.getPostId());
        } else {
            throw new PermissionDeniedException(NOT_ALLOWED);
        }
        return new Target(post.getPostId(), post);
    }

    private Target reviewTarget(User me, Long reviewId) {
        List<Object[]> rows = jdbc.query("SELECT reviewee_user_id, subject_type, subject_id FROM user_reviews WHERE review_id = ?",
                (rs, i) -> new Object[]{rs.getInt(1), rs.getString(2), rs.getLong(3)}, reviewId);
        if (rows.isEmpty() || !me.getUserId().equals(rows.getFirst()[0])) {
            throw new NotFoundException(NOT_FOUND);
        }
        Long postId = "CUSTOMER_POST".equals(rows.getFirst()[1]) ? (Long) rows.getFirst()[2] : null;
        return new Target(postId, null);
    }

    // ---- notifications ----

    private void notifyAdmins(UserReport report, Target target) {
        List<String> admins = jdbc.queryForList("""
                SELECT u.username FROM users u JOIN roles r ON r.role_id = u.role_id
                WHERE r.role_name = ? AND u.is_active IS NOT FALSE AND u.deleted_at IS NULL
                """, String.class, AccountRole.ADMIN);
        String what = switch (report.getReportType()) {
            case ReportOptions.TYPE_DELIVERY -> "ลูกค้าแจ้งปัญหาการส่ง";
            case ReportOptions.TYPE_POST -> "มีการรายงานโพส";
            case ReportOptions.TYPE_COMMENT -> "มีการรายงานคอมเมนต์";
            default -> "มีการรายงานรีวิว";
        };
        String item = target.post() == null ? "" : " · “" + target.post().getItemText() + "”";
        for (String admin : admins) {
            notifications.publish(Notification.builder()
                    .recipientUsername(admin)
                    .notificationType(NotificationType.REPORT_CREATED)
                    .title(what)
                    .message("เรื่อง #" + report.getReportId() + item + " — ตรวจได้ที่เมนูรายงาน")
                    .dedupeKey(NotificationType.REPORT_CREATED + ":" + report.getReportId())
                    .build());
        }
    }

    private void notifyCarrierOfDispute(UserReport report, CustomerPost post) {
        if (post == null || post.getAcceptedByUserId() == null) {
            return;
        }
        users.findById(post.getAcceptedByUserId()).ifPresent(owner -> notifications.publish(Notification.builder()
                .recipientUsername(owner.getUsername())
                .notificationType(NotificationType.DELIVERY_DISPUTED)
                .title("ลูกค้าแจ้งปัญหางานที่ส่งแล้ว")
                .message("“" + post.getItemText() + "” — ลูกค้าแจ้งว่ามีปัญหา ผู้ดูแลระบบจะตรวจสอบ โทรคุยกับลูกค้าได้ที่ออเดอร์")
                .postId(post.getPostId())
                .targetDate(post.getDeliveryDate())
                .dedupeKey(NotificationType.DELIVERY_DISPUTED + ":" + report.getReportId())
                .build()));
    }

    static ReportResponse toResponse(UserReport report) {
        return new ReportResponse(report.getReportId(), report.getReportType(), report.getTargetId(), report.getReason(),
                report.getReportStatus(), report.getCreatedAt());
    }

    private static String upper(String text) {
        return text == null ? "" : text.trim().toUpperCase(Locale.ROOT);
    }
}
