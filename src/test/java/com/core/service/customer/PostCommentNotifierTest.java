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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostCommentNotifierTest {

    private static final int CUSTOMER = 1;
    private static final int ACCEPTED_OWNER = 2;
    private static final int OTHER_OWNER = 3;

    @Mock private CustomerPostRepository posts;
    @Mock private CustomerPostCommentRepository comments;
    @Mock private UserRepository users;
    @Mock private NotificationPublisher publisher;
    @Mock private NotificationRepository notificationRepository;

    private PostCommentNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new PostCommentNotifier(posts, comments, users, publisher, notificationRepository);
    }

    private static CustomerPost post(Integer acceptedBy) {
        return CustomerPost.builder().postId(10L).customerUserId(CUSTOMER).acceptedByUserId(acceptedBy).itemText("ตู้เย็น").build();
    }

    private static User user(int id, String username) {
        User user = new User();
        user.setUserId(id);
        user.setUsername(username);
        user.setFirstName(username);
        user.setIsActive(true);
        return user;
    }

    private static CustomerPostComment comment(long id, int author, Long parentId) {
        return CustomerPostComment.builder().commentId(id).postId(10L).authorUserId(author).parentCommentId(parentId).body("x").build();
    }

    @Test
    void should_tellOnlyTheCustomer_when_ownerCommentsOnThePost() {
        //GIVEN
        //WHEN
        var ids = notifier.recipients(post(null), user(OTHER_OWNER, "somchai"), comment(50L, OTHER_OWNER, null));
        //THEN
        assertThat(ids).containsExactly(CUSTOMER);
    }

    @Test
    void should_tellAcceptedOwnerAndEveryLiveCommenterOnce_when_customerCommentsTopLevel() {
        //GIVEN — owner 3 commented twice, owner 4's comment was deleted, the customer's own comment is in the list
        CustomerPostComment deleted = comment(42L, 4, null);
        deleted.setDeletedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
        when(comments.findByPostIdOrderByCreatedAtAscCommentIdAsc(10L)).thenReturn(List.of(
                comment(40L, OTHER_OWNER, null), comment(41L, OTHER_OWNER, null), deleted, comment(43L, CUSTOMER, null)));
        //WHEN
        var ids = notifier.recipients(post(ACCEPTED_OWNER), user(CUSTOMER, "malai"), comment(50L, CUSTOMER, null));
        //THEN
        assertThat(ids).containsExactly(ACCEPTED_OWNER, OTHER_OWNER);
    }

    @Test
    void should_tellOnlyParentAuthorAndAcceptedOwner_when_customerReplies() {
        //GIVEN — reply to owner 3's comment: other commenters are not told
        when(comments.findById(40L)).thenReturn(Optional.of(comment(40L, OTHER_OWNER, null)));
        //WHEN
        var ids = notifier.recipients(post(ACCEPTED_OWNER), user(CUSTOMER, "malai"), comment(50L, CUSTOMER, 40L));
        //THEN
        assertThat(ids).containsExactly(OTHER_OWNER, ACCEPTED_OWNER);
    }

    @Test
    void should_maskContactsAndReplaceOlderUnread_when_ownerIsTold() {
        //GIVEN — the customer writes a phone number; the owner must not see it
        CustomerPostComment reply = CustomerPostComment.builder().commentId(50L).postId(10L).authorUserId(CUSTOMER)
                .parentCommentId(null).body("โทร 081-234-5678 ได้เลย").build();
        when(posts.findById(10L)).thenReturn(Optional.of(post(ACCEPTED_OWNER)));
        when(comments.findByPostIdOrderByCreatedAtAscCommentIdAsc(10L)).thenReturn(List.of());
        when(users.findAllById(any())).thenReturn(List.of(user(ACCEPTED_OWNER, "anucha")));
        //WHEN
        notifier.commentAdded(user(CUSTOMER, "malai"), reply);
        //THEN
        verify(notificationRepository).deleteUnreadForPost("anucha", NotificationType.POST_COMMENT, 10L);
        ArgumentCaptor<Notification> sent = ArgumentCaptor.forClass(Notification.class);
        verify(publisher).publish(sent.capture());
        assertThat(sent.getValue().getMessage()).doesNotContain("081").contains(ContactMask.HIDDEN);
        assertThat(sent.getValue().getPostId()).isEqualTo(10L);
        assertThat(sent.getValue().getDedupeKey()).isEqualTo("POST_COMMENT:50");
    }

    @Test
    void should_skipInactiveRecipient_when_userWasDisabled() {
        //GIVEN
        User disabled = user(CUSTOMER, "malai");
        disabled.setIsActive(false);
        when(posts.findById(10L)).thenReturn(Optional.of(post(null)));
        when(users.findAllById(any())).thenReturn(List.of(disabled));
        //WHEN
        notifier.commentAdded(user(OTHER_OWNER, "somchai"), comment(50L, OTHER_OWNER, null));
        //THEN
        verify(publisher, never()).publish(any());
    }
}
