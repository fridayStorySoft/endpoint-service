package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.AccountRole;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.constant.OrderStatus;
import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerDeliveryRequest.Initiator;
import com.core.entity.CustomerDeliveryRequest.Status;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.entity.Order;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.OrderRepository;
import com.core.service.OrderService;
import com.core.service.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * What happens to customer posts when an admin disables or deletes an account (flow-gap fix 2026-12-12) — before,
 * a customer could wait on an owner who could no longer work.
 * <ul>
 *   <li><b>Owner</b> (disable or delete): every post they got whose order is not on a job yet ({@code NEW} /
 *       {@code PENDING}) — the order is cancelled, so the post goes back to the feed (or {@code FAILED} when the day is
 *       over) and the customer is told ({@link CustomerPostOrderSync}). Orders already on a job stay: the job decides
 *       (delete is refused while a job is open). Waiting offers close; waiting direct requests close and the customer
 *       is told the owner is not available.</li>
 *   <li><b>Customer</b> (delete only — a disabled customer's posts already leave the feed): open posts are cancelled
 *       and owners with a waiting offer are told.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountClosureService {

    private final CustomerPostRepository posts;
    private final CustomerDeliveryRequestRepository requests;
    private final OrderRepository orders;
    private final OrderService orderService;
    private final UserRepository users;
    private final NotificationPublisher notifications;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void accountClosed(User user, boolean deleted, String adminUsername) {
        String role = user.getRole() == null ? null : user.getRole().getRoleName();
        if (AccountRole.CUSTOMER.equals(role)) {
            if (deleted) {
                closeCustomerPosts(user, adminUsername);
            }
        } else if (AccountRole.isOwner(role)) {
            releaseOwnerPosts(user);
            closeOwnerRequests(user);
        }
    }

    private void releaseOwnerPosts(User owner) {
        int released = 0;
        for (CustomerPost post : posts.findByAcceptedByUserIdAndPostStatusAndDeletedAtIsNull(owner.getUserId(),
                CustomerPostStatus.ACCEPTED)) {
            if (post.getOrderId() == null) {
                continue;
            }
            Order order = orders.findById(post.getOrderId()).orElse(null);
            String status = order == null || order.getOrderStatus() == null ? "" : order.getOrderStatus().toUpperCase(Locale.ROOT);
            if (OrderStatus.NEW.equals(status) || OrderStatus.PENDING.equals(status)) {
                // as the owner: the order sync puts the post back in the feed (or FAILED) and tells the customer
                orderService.cancelOrder(order.getOrderId(), order.getCreatedBy());
                released++;
            }
        }
        if (released > 0) {
            log.info("account {} closed: {} customer post order(s) released", owner.getUsername(), released);
        }
    }

    private void closeOwnerRequests(User owner) {
        LocalDateTime now = LocalDateTime.now(clock);
        for (CustomerDeliveryRequest request : requests.findAllByCarrierUserIdAndStatus(owner.getUserId(), Status.PENDING)) {
            request.setStatus(Status.CANCELLED);
            request.setRespondedAt(now);
            request.setUpdatedAt(now);
            if (request.getInitiatedBy() == Initiator.CUSTOMER) {
                CustomerPost post = request.getPost();
                users.findById(post.getCustomerUserId()).ifPresent(customer -> notifications.publish(Notification.builder()
                        .recipientUsername(customer.getUsername())
                        .notificationType(NotificationType.CARRIER_UNAVAILABLE)
                        .title("เจ้าของรถไม่พร้อมรับงานแล้ว")
                        .message("คำขอส่ง “" + post.getItemText() + "” ถูกปิด — โพสขึ้นให้เจ้าของรถคนอื่นเสนอรับงานแล้ว")
                        .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                        .dedupeKey(NotificationType.CARRIER_UNAVAILABLE + ":" + request.getRequestId())
                        .build()));
            }
        }
    }

    private void closeCustomerPosts(User customer, String adminUsername) {
        LocalDateTime now = LocalDateTime.now(clock);
        for (CustomerPost post : posts.findByCustomerUserIdAndPostStatusAndDeletedAtIsNull(customer.getUserId(),
                CustomerPostStatus.OPEN)) {
            post.setPostStatus(CustomerPostStatus.CANCELLED);
            post.setClosedAt(now);
            post.setUpdatedAt(now);
            post.setUpdatedBy(adminUsername);
            for (CustomerDeliveryRequest request : requests.findAllByPost_PostIdAndStatus(post.getPostId(), Status.PENDING)) {
                request.setStatus(Status.CANCELLED);
                request.setRespondedAt(now);
                request.setUpdatedAt(now);
                users.findById(request.getCarrierUserId()).ifPresent(owner -> notifications.publish(Notification.builder()
                        .recipientUsername(owner.getUsername())
                        .notificationType(NotificationType.POST_OFFER_CLOSED)
                        .title("โพสนี้ปิดแล้ว")
                        .message("โพส “" + post.getItemText() + "” ถูกปิด — บัญชีลูกค้าถูกลบ")
                        .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                        .dedupeKey(NotificationType.POST_OFFER_CLOSED + ":" + request.getRequestId())
                        .build()));
            }
            posts.save(post);
        }
    }
}
