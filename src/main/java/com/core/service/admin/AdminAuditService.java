package com.core.service.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * What admins did (table admin_audit_logs, flow-gap fix 2026-12-12) — before, only a server log line existed.
 * Written in the same transaction as the action, so a failed action leaves no row.
 */
@Service
@RequiredArgsConstructor
public class AdminAuditService {

    static final int PAGE_SIZE = 50;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public record AuditEntry(Long logId, String adminUsername, String action, String targetType, Long targetId,
                             String targetLabel, String detail, LocalDateTime createdAt) {}

    public record AuditPage(List<AuditEntry> items, boolean hasMore) {}

    public void log(String adminUsername, String action, String targetType, Long targetId, String targetLabel,
                    String detail) {
        jdbc.update("""
                INSERT INTO admin_audit_logs (admin_username, action, target_type, target_id, target_label, detail, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, adminUsername, action, targetType, targetId, cut(targetLabel, 200), cut(detail, 500),
                Timestamp.valueOf(LocalDateTime.now(clock)));
    }

    /** Newest first, 50 a page; q = part of the admin, action, target label or detail. */
    public AuditPage list(String query, int page) {
        String pattern = AdminService.pattern(query);
        int safePage = Math.max(page, 0);
        List<AuditEntry> rows = jdbc.query("""
                SELECT log_id, admin_username, action, target_type, target_id, target_label, detail, created_at
                FROM admin_audit_logs
                WHERE lower(admin_username) LIKE ? OR lower(action) LIKE ? OR lower(coalesce(target_label, '')) LIKE ?
                   OR lower(coalesce(detail, '')) LIKE ?
                ORDER BY created_at DESC, log_id DESC
                LIMIT ? OFFSET ?
                """, (rs, i) -> new AuditEntry(rs.getLong("log_id"), rs.getString("admin_username"), rs.getString("action"),
                        rs.getString("target_type"), (Long) rs.getObject("target_id", Long.class), rs.getString("target_label"),
                        rs.getString("detail"), rs.getTimestamp("created_at").toLocalDateTime()),
                pattern, pattern, pattern, pattern, PAGE_SIZE + 1, safePage * PAGE_SIZE);
        return new AuditPage(rows.stream().limit(PAGE_SIZE).toList(), rows.size() > PAGE_SIZE);
    }

    private static String cut(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
