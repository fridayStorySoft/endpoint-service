package com.core.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A comment on a customer post (db/alter-add-customer-post-comments.sql). The author is any user — the post's
 * customer now, owners once they see posts. Soft delete by the author. Replies are 1 level: {@code parentCommentId}
 * always points at a top-level comment.
 */
@Entity
@Table(name = "customer_post_comments")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerPostComment {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "customer_post_comments_seq")
    @SequenceGenerator(name = "customer_post_comments_seq", sequenceName = "customer_post_comments_comment_id_seq",
            allocationSize = 1)
    @Column(name = "comment_id")
    private Long commentId;

    @Column(name = "post_id", nullable = false)
    private Long postId;

    @Column(name = "author_user_id", nullable = false)
    private Integer authorUserId;

    @Column(name = "body", nullable = false, length = 500)
    private String body;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    // who hid it when not the author (an admin) — alter-add-flow-gap-fixes.sql
    @Column(name = "deleted_by", length = 100)
    private String deletedBy;

    /** null = top-level comment · set = reply to that (top-level) comment */
    @Column(name = "parent_comment_id")
    private Long parentCommentId;
}
