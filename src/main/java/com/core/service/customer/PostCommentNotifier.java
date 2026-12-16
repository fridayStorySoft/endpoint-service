package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.NotificationType;
import com.core.entity.CustomerPost;
import com.core.entity.CustomerPostComment;
import com.core.entity.Notification;
import com.core.repository.CustomerPostCommentRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.NotificationRepository;
import com.core.service.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Rings the bell for a new comment on a customer post (flow-gap fix, 2026-12-12). Who is told:
 * <ul>
 *   <li>someone else commented → the post's customer;</li>
 *   <li>a reply → the author of the comment replied to;</li>
 *   <li>the customer commented → the owner who got the job, and (top-level comment) every owner who commented.</li>
 * </ul>
 * One unread {@code POST_COMMENT} per post per person: an older unread one is replaced by the newest.
 * Owners never see a customer's contacts, so the snippet they get is masked ({@link ContactMask}).
 */
@Component
@RequiredArgsConstructor
public class PostCommentNotifier {

    static final int SNIPPET_LENGTH = 80;

    private final CustomerPostRepository posts;
    private final CustomerPostCommentRepository comments;
    private final UserRepository users;
    private final NotificationPublisher publisher;
    private final NotificationRepository notificationRepository;

    /** Runs in the caller's transaction (the comment was just saved). */
    public void commentAdded(User author, CustomerPostComment comment) {
        CustomerPost post = posts.findById(comment.getPostId()).orElse(null);
        if (post == null || author == null) {
            return;
        }
        Set<Integer> recipients = recipients(post, author, comment);
        if (recipients.isEmpty()) {
            return;
        }
        boolean authorIsCustomer = author.getUserId().equals(post.getCustomerUserId());
        for (User recipient : users.findAllById(recipients)) {
            if (!Boolean.TRUE.equals(recipient.getIsActive()) || recipient.getDeletedAt() != null) {
                continue;
            }
            boolean toCustomer = recipient.getUserId().equals(post.getCustomerUserId());
            String authorName = authorIsCustomer ? PostOfferService.firstName(author)
                    : CustomerPostCommentService.displayName(author);
            String title = toCustomer
                    ? authorName + " คอมเมนต์ในโพสของคุณ"
                    : (comment.getParentCommentId() != null ? authorName + " ตอบคอมเมนต์ของคุณ" : authorName + " คอมเมนต์ในโพส");
            String body = toCustomer ? comment.getBody() : ContactMask.mask(comment.getBody());
            notificationRepository.deleteUnreadForPost(recipient.getUsername(), NotificationType.POST_COMMENT, post.getPostId());
            publisher.publish(Notification.builder()
                    .recipientUsername(recipient.getUsername())
                    .notificationType(NotificationType.POST_COMMENT)
                    .title(title)
                    .message("โพส “" + post.getItemText() + "” · " + snippet(body))
                    .postId(post.getPostId())
                    .targetDate(post.getDeliveryDate())
                    .dedupeKey(NotificationType.POST_COMMENT + ":" + comment.getCommentId())
                    .build());
        }
    }

    Set<Integer> recipients(CustomerPost post, User author, CustomerPostComment comment) {
        Set<Integer> ids = new LinkedHashSet<>();
        Integer customerId = post.getCustomerUserId();
        boolean authorIsCustomer = author.getUserId().equals(customerId);
        if (!authorIsCustomer) {
            ids.add(customerId);
        }
        if (comment.getParentCommentId() != null) {
            comments.findById(comment.getParentCommentId())
                    .filter(parent -> parent.getDeletedAt() == null)
                    .map(CustomerPostComment::getAuthorUserId)
                    .ifPresent(ids::add);
        }
        if (authorIsCustomer) {
            if (post.getAcceptedByUserId() != null) {
                ids.add(post.getAcceptedByUserId());
            }
            if (comment.getParentCommentId() == null) {
                comments.findByPostIdOrderByCreatedAtAscCommentIdAsc(post.getPostId()).stream()
                        .filter(c -> c.getDeletedAt() == null)
                        .map(CustomerPostComment::getAuthorUserId)
                        .filter(Objects::nonNull)
                        .forEach(ids::add);
            }
        }
        ids.remove(author.getUserId());
        ids.remove(null);
        return ids;
    }

    static String snippet(String body) {
        String text = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        return text.length() <= SNIPPET_LENGTH ? text : text.substring(0, SNIPPET_LENGTH - 1) + "…";
    }
}
