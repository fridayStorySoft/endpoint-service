package com.core.service.customer;

import com.authen.entity.Role;
import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.dto.customer.CustomerPostCommentRequest;
import com.core.dto.customer.CustomerPostCommentResponse;
import com.core.entity.CustomerPost;
import com.core.entity.CustomerPostComment;
import com.core.repository.CustomerPostCommentRepository;
import com.core.repository.CustomerPostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Covers {@link CustomerPostCommentService}: comments + 1-level replies on a customer post — who may read / write,
 * where a reply is stored, and which deleted comments are still listed.
 */
@ExtendWith(MockitoExtension.class)
class CustomerPostCommentServiceTest {

    private static final Long POST_ID = 10L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 8, 9, 0);

    @Mock
    private CustomerAccess customerAccess;
    @Mock
    private CustomerPostRepository customerPostRepository;
    @Mock
    private CustomerPostCommentRepository commentRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private PostCommentNotifier notifier;

    private CustomerPostCommentService service;
    private User customer;
    private User owner;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        service = new CustomerPostCommentService(customerAccess, customerPostRepository, commentRepository,
                userRepository, notifier, clock);
        customer = user(1, "customer1", "มาลัย", "CUSTOMER");
        owner = user(2, "pimchanok", "พิมพ์ชนก", "USER_VIP_0");
        lenient().when(customerAccess.requireCustomer("customer1")).thenReturn(customer);
        lenient().when(customerPostRepository.findMine(POST_ID, 1)).thenReturn(Optional.of(new CustomerPost()));
        lenient().when(userRepository.findAllById(anyList())).thenReturn(List.of(customer, owner));
        lenient().when(commentRepository.save(any())).thenAnswer(inv -> {
            CustomerPostComment c = inv.getArgument(0);
            c.setCommentId(99L);
            return c;
        });
    }

    // ---- add ----

    @Test
    void should_saveTopLevelComment_when_noParentGiven() {
        //GIVEN
        CustomerPostCommentRequest request = CustomerPostCommentRequest.builder().body("  ได้ค่ะ  ").build();

        //WHEN
        CustomerPostCommentResponse response = service.add("customer1", POST_ID, request);

        //THEN
        CustomerPostComment saved = captureSaved();
        assertThat(saved.getParentCommentId()).isNull();
        assertThat(saved.getBody()).isEqualTo("ได้ค่ะ");
        assertThat(saved.getAuthorUserId()).isEqualTo(1);
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(response.isMine()).isTrue();
        assertThat(response.getAuthorType()).isEqualTo("CUSTOMER");
    }

    @Test
    void should_storeReplyUnderTopLevelComment_when_replyingToTopLevelComment() {
        //GIVEN
        when(commentRepository.findByCommentIdAndPostIdAndDeletedAtIsNull(5L, POST_ID))
                .thenReturn(Optional.of(comment(5L, null, 2, null)));
        CustomerPostCommentRequest request = CustomerPostCommentRequest.builder().body("ขอบคุณค่ะ").parentCommentId(5L).build();

        //WHEN
        CustomerPostCommentResponse response = service.add("customer1", POST_ID, request);

        //THEN
        assertThat(captureSaved().getParentCommentId()).isEqualTo(5L);
        assertThat(response.getParentCommentId()).isEqualTo(5L);
    }

    @Test
    void should_storeReplyUnderSameTopLevelComment_when_replyingToAReply() {
        //GIVEN — 7 is a reply to 5 → the new reply also hangs under 5 (1 level only)
        when(commentRepository.findByCommentIdAndPostIdAndDeletedAtIsNull(7L, POST_ID))
                .thenReturn(Optional.of(comment(7L, 5L, 2, null)));
        CustomerPostCommentRequest request = CustomerPostCommentRequest.builder().body("โอเค").parentCommentId(7L).build();

        //WHEN
        service.add("customer1", POST_ID, request);

        //THEN
        assertThat(captureSaved().getParentCommentId()).isEqualTo(5L);
    }

    @Test
    void should_reject_when_replyingToDeletedOrOtherPostComment() {
        //GIVEN — not found in THIS post among live comments (deleted / other post / unknown)
        when(commentRepository.findByCommentIdAndPostIdAndDeletedAtIsNull(8L, POST_ID)).thenReturn(Optional.empty());
        CustomerPostCommentRequest request = CustomerPostCommentRequest.builder().body("hi").parentCommentId(8L).build();

        //WHEN / THEN
        assertThatThrownBy(() -> service.add("customer1", POST_ID, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(CustomerPostCommentService.PARENT_NOT_FOUND);
        verify(commentRepository, never()).save(any());
    }

    @Test
    void should_reject_when_bodyBlankOrTooLong() {
        //GIVEN
        CustomerPostCommentRequest blank = CustomerPostCommentRequest.builder().body("   ").build();
        CustomerPostCommentRequest tooLong = CustomerPostCommentRequest.builder().body("ก".repeat(501)).build();
        CustomerPostCommentRequest max = CustomerPostCommentRequest.builder().body("ก".repeat(500)).build();

        //WHEN / THEN
        assertThatThrownBy(() -> service.add("customer1", POST_ID, blank)).hasMessage(CustomerPostCommentService.COMMENT_REQUIRED);
        assertThatThrownBy(() -> service.add("customer1", POST_ID, tooLong)).hasMessage(CustomerPostCommentService.COMMENT_TOO_LONG);
        assertThat(service.add("customer1", POST_ID, max).getCommentId()).isEqualTo(99L);
    }

    @Test
    void should_return404_when_postIsSomeoneElses() {
        //GIVEN
        when(customerPostRepository.findMine(77L, 1)).thenReturn(Optional.empty());
        CustomerPostCommentRequest request = CustomerPostCommentRequest.builder().body("hi").build();

        //WHEN / THEN
        assertThatThrownBy(() -> service.add("customer1", 77L, request)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.list("customer1", 77L)).isInstanceOf(NotFoundException.class);
        verify(commentRepository, never()).save(any());
    }

    // ---- list ----

    @Test
    void should_keepDeletedParentAsPlaceholder_when_itHasLiveReplies() {
        //GIVEN — 1 deleted with a live reply 2 · 3 deleted with only a deleted reply 4 · 5 live
        LocalDateTime gone = NOW.minusHours(1);
        when(commentRepository.findByPostIdOrderByCreatedAtAscCommentIdAsc(POST_ID)).thenReturn(List.of(
                comment(1L, null, 2, gone),
                comment(2L, 1L, 1, null),
                comment(3L, null, 2, gone),
                comment(4L, 3L, 1, gone),
                comment(5L, null, 2, null)));

        //WHEN
        List<CustomerPostCommentResponse> list = service.list("customer1", POST_ID);

        //THEN
        assertThat(list).extracting(CustomerPostCommentResponse::getCommentId).containsExactly(1L, 2L, 5L);
        CustomerPostCommentResponse placeholder = list.get(0);
        assertThat(placeholder.isDeleted()).isTrue();
        assertThat(placeholder.getBody()).isNull();
        assertThat(placeholder.getAuthorName()).isNull();
        assertThat(list.get(1).getParentCommentId()).isEqualTo(1L);
        assertThat(list.get(1).isMine()).isTrue();
        assertThat(list.get(2).getAuthorType()).isEqualTo("OWNER");
        assertThat(list.get(2).isMine()).isFalse();
    }

    @Test
    void should_returnEmpty_when_noComments() {
        //GIVEN
        when(commentRepository.findByPostIdOrderByCreatedAtAscCommentIdAsc(POST_ID)).thenReturn(List.of());

        //WHEN / THEN
        assertThat(service.list("customer1", POST_ID)).isEmpty();
    }

    // ---- delete ----

    @Test
    void should_softDelete_when_authorDeletesOwnComment() {
        //GIVEN
        CustomerPostComment mine = comment(5L, null, 1, null);
        when(commentRepository.findByCommentIdAndPostIdAndDeletedAtIsNull(5L, POST_ID)).thenReturn(Optional.of(mine));

        //WHEN
        service.delete("customer1", POST_ID, 5L);

        //THEN
        assertThat(captureSaved().getDeletedAt()).isEqualTo(NOW);
    }

    @Test
    void should_return404_when_deletingSomeoneElsesComment() {
        //GIVEN
        when(commentRepository.findByCommentIdAndPostIdAndDeletedAtIsNull(5L, POST_ID))
                .thenReturn(Optional.of(comment(5L, null, 2, null)));

        //WHEN / THEN
        assertThatThrownBy(() -> service.delete("customer1", POST_ID, 5L)).isInstanceOf(NotFoundException.class);
        verify(commentRepository, never()).save(any());
    }

    // ---- helpers ----

    private CustomerPostComment captureSaved() {
        ArgumentCaptor<CustomerPostComment> captor = ArgumentCaptor.forClass(CustomerPostComment.class);
        verify(commentRepository).save(captor.capture());
        return captor.getValue();
    }

    private static CustomerPostComment comment(Long id, Long parentId, Integer authorId, LocalDateTime deletedAt) {
        return CustomerPostComment.builder().commentId(id).postId(POST_ID).parentCommentId(parentId)
                .authorUserId(authorId).body("b" + id).createdAt(NOW.minusDays(1)).deletedAt(deletedAt).build();
    }

    private static User user(int id, String username, String firstName, String roleName) {
        Role role = new Role();
        role.setRoleName(roleName);
        User u = new User();
        u.setUserId(id);
        u.setUsername(username);
        u.setFirstName(firstName);
        u.setRole(role);
        return u;
    }
}
