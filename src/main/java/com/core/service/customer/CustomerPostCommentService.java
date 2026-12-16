package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.constant.AccountRole;
import com.core.dto.customer.CustomerPostCommentActivity;
import com.core.dto.customer.CustomerPostCommentRequest;
import com.core.dto.customer.CustomerPostCommentResponse;
import com.core.entity.CustomerPostComment;
import com.core.repository.CustomerPostCommentRepository;
import com.core.repository.CustomerPostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Comments on a customer post: the post's customer, and owners who can see the post (feed / their own job —
 * {@link PostOfferService}). Owners never see phone numbers / links: their view is masked and what they write is
 * masked before it is saved ({@link ContactMask}).
 */
@Service
@RequiredArgsConstructor
public class CustomerPostCommentService {

    static final String COMMENT_REQUIRED = "พิมพ์ข้อความก่อนส่ง";
    static final String COMMENT_TOO_LONG = "ข้อความยาวเกิน 500 ตัวอักษร";
    static final String COMMENT_NOT_FOUND = "ไม่พบคอมเมนต์นี้";
    static final String PARENT_NOT_FOUND = "ไม่พบคอมเมนต์ที่จะตอบกลับ (อาจถูกลบไปแล้ว)";
    static final int MAX_LENGTH = 500;

    private final CustomerAccess customerAccess;
    private final CustomerPostRepository customerPostRepository;
    private final CustomerPostCommentRepository commentRepository;
    private final UserRepository userRepository;
    private final PostCommentNotifier notifier;
    private final Clock clock;

    /**
     * Oldest first, flat (the screen groups replies under their parent). Deleted comments are left out, except a
     * deleted top-level comment that still has live replies — kept as a placeholder ({@code deleted = true}).
     */
    @Transactional(readOnly = true)
    public List<CustomerPostCommentResponse> list(String username, Long postId) {
        return listAs(requirePostOwner(username, postId), postId, false);
    }

    /** Same list for a user already allowed to see the post; {@code masked} = hide phone numbers / links. */
    List<CustomerPostCommentResponse> listAs(User me, Long postId, boolean masked) {
        List<CustomerPostComment> all = commentRepository.findByPostIdOrderByCreatedAtAscCommentIdAsc(postId);
        Set<Long> parentsWithLiveReplies = all.stream()
                .filter(c -> c.getDeletedAt() == null && c.getParentCommentId() != null)
                .map(CustomerPostComment::getParentCommentId)
                .collect(Collectors.toSet());
        List<CustomerPostComment> shown = all.stream()
                .filter(c -> c.getDeletedAt() == null || parentsWithLiveReplies.contains(c.getCommentId()))
                .toList();
        return toResponses(shown, me, masked);
    }

    @Transactional
    public CustomerPostCommentResponse add(String username, Long postId, CustomerPostCommentRequest request) {
        return addAs(requirePostOwner(username, postId), postId, request, false);
    }

    /** Adds as a user already allowed to see the post; {@code masked} = hide phone numbers / links before saving. */
    CustomerPostCommentResponse addAs(User me, Long postId, CustomerPostCommentRequest request, boolean masked) {
        String body = request == null || request.getBody() == null ? "" : request.getBody().trim();
        if (body.isEmpty()) {
            throw new IllegalArgumentException(COMMENT_REQUIRED);
        }
        if (body.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(COMMENT_TOO_LONG);
        }
        Long parentId = resolveParent(postId, request.getParentCommentId());
        CustomerPostComment saved = commentRepository.save(CustomerPostComment.builder()
                .postId(postId)
                .parentCommentId(parentId)
                .authorUserId(me.getUserId())
                .body(masked ? ContactMask.mask(body) : body)
                .createdAt(LocalDateTime.now(clock))
                .build());
        notifier.commentAdded(me, saved);
        return toResponses(List.of(saved), me, masked).get(0);
    }

    /** Only the author deletes (soft) their own comment — someone else's = 404. */
    @Transactional
    public void delete(String username, Long postId, Long commentId) {
        deleteAs(requirePostOwner(username, postId), postId, commentId);
    }

    void deleteAs(User me, Long postId, Long commentId) {
        CustomerPostComment comment = commentRepository.findByCommentIdAndPostIdAndDeletedAtIsNull(commentId, postId)
                .filter(c -> c.getAuthorUserId().equals(me.getUserId()))
                .orElseThrow(() -> new NotFoundException(COMMENT_NOT_FOUND));
        comment.setDeletedAt(LocalDateTime.now(clock));
        commentRepository.save(comment);
    }

    /** postId → comment count, for the cards (posts without comments are left out). */
    public Map<Long, Long> countByPost(Collection<Long> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        return commentRepository.countByPostIds(postIds).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> (Long) row[1]));
    }

    @Transactional(readOnly = true)
    public List<CustomerPostCommentActivity> listActivity(String username) {
        User me = customerAccess.requireCustomer(username);
        return commentRepository.latestExternalByCustomer(me.getUserId());
    }

    /**
     * The top-level comment a reply hangs under: null = not a reply · a reply to a reply = that reply's parent.
     * The comment replied to must be in the same post and not deleted.
     */
    private Long resolveParent(Long postId, Long replyToId) {
        if (replyToId == null) {
            return null;
        }
        CustomerPostComment replyTo = commentRepository.findByCommentIdAndPostIdAndDeletedAtIsNull(replyToId, postId)
                .orElseThrow(() -> new IllegalArgumentException(PARENT_NOT_FOUND));
        return replyTo.getParentCommentId() != null ? replyTo.getParentCommentId() : replyTo.getCommentId();
    }

    private User requirePostOwner(String username, Long postId) {
        User me = customerAccess.requireCustomer(username);
        customerPostRepository.findMine(postId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(CustomerPostService.POST_NOT_FOUND));
        return me;
    }

    private List<CustomerPostCommentResponse> toResponses(List<CustomerPostComment> comments, User me, boolean masked) {
        Map<Integer, User> authors = userRepository.findAllById(comments.stream()
                        .filter(c -> c.getDeletedAt() == null)
                        .map(CustomerPostComment::getAuthorUserId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(User::getUserId, Function.identity()));
        return comments.stream().map(c -> {
            if (c.getDeletedAt() != null) {
                // placeholder of a deleted comment that has replies — no body / author
                return CustomerPostCommentResponse.builder()
                        .commentId(c.getCommentId())
                        .parentCommentId(c.getParentCommentId())
                        .deleted(true)
                        .createdAt(c.getCreatedAt())
                        .build();
            }
            User author = authors.get(c.getAuthorUserId());
            return CustomerPostCommentResponse.builder()
                    .commentId(c.getCommentId())
                    .parentCommentId(c.getParentCommentId())
                    .body(masked ? ContactMask.mask(c.getBody()) : c.getBody())
                    // owners see a customer's first name only (feed rule, design §4)
                    .authorName(masked && AccountRole.CUSTOMER.equals(authorType(author)) ? PostOfferService.firstName(author)
                            : displayName(author))
                    .authorType(authorType(author))
                    .mine(c.getAuthorUserId().equals(me.getUserId()))
                    .createdAt(c.getCreatedAt())
                    .build();
        }).toList();
    }

    static String displayName(User user) {
        if (user == null) {
            return "ผู้ใช้";
        }
        String name = ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return name.isEmpty() ? user.getUsername() : name;
    }

    static String authorType(User user) {
        String role = user == null || user.getRole() == null ? null : user.getRole().getRoleName();
        if (AccountRole.CUSTOMER.equals(role) || AccountRole.DRIVER.equals(role) || AccountRole.ADMIN.equals(role)) {
            return role;
        }
        return "OWNER";
    }
}
