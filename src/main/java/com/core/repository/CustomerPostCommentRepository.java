package com.core.repository;

import com.core.dto.customer.CustomerPostCommentActivity;
import com.core.entity.CustomerPostComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface CustomerPostCommentRepository extends JpaRepository<CustomerPostComment, Long> {

    /** Every comment of a post INCLUDING deleted ones, oldest first — a deleted comment with live replies is still
     * shown as "คอมเมนต์นี้ถูกลบ" (the service drops the other deleted ones). */
    List<CustomerPostComment> findByPostIdOrderByCreatedAtAscCommentIdAsc(Long postId);

    Optional<CustomerPostComment> findByCommentIdAndPostIdAndDeletedAtIsNull(Long commentId, Long postId);

    /** [postId, count] per post — the comment count on each card, in one query. */
    @Query("select c.postId, count(c) from CustomerPostComment c where c.postId in :postIds and c.deletedAt is null "
            + "group by c.postId")
    List<Object[]> countByPostIds(@Param("postIds") Collection<Long> postIds);

    @Query("""
            select new com.core.dto.customer.CustomerPostCommentActivity(p.postId, p.postStatus, max(c.commentId))
            from CustomerPostComment c join CustomerPost p on p.postId = c.postId
            where p.customerUserId = :customerId and p.deletedAt is null
              and c.deletedAt is null and c.authorUserId <> :customerId
            group by p.postId, p.postStatus
            """)
    List<CustomerPostCommentActivity> latestExternalByCustomer(@Param("customerId") Integer customerId);
}
