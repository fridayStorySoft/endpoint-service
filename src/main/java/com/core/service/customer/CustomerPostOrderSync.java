package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.constant.OrderStatus;
import com.core.entity.CustomerDeliveryRequest.Status;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.entity.Order;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerPostRepository;
import com.core.service.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Keeps a customer post in step with the order made for it (docs/task/enhanment/customer-owner-sync/design.md §7).
 * Every place that changes an order's status calls {@link #sync}; an order without a post is ignored.
 * <pre>
 *   NEW / ASSIGNED → ACCEPTED · IN_TRANSIT → IN_PROGRESS · PENDING → ACCEPTED (rescheduled) · COMPLETED → COMPLETED
 *   CANCELLED / FAILED → CANCELLED (the customer asked) · OPEN again (delivery day not over) · FAILED (day over)
 * </pre>
 * Runs inside the caller's transaction, so the order and the post change together or not at all.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerPostOrderSync {

    private final CustomerPostRepository posts;
    private final CustomerDeliveryRequestRepository requests;
    private final UserRepository users;
    private final NotificationPublisher notifications;
    private final Clock clock;

    private static final java.time.format.DateTimeFormatter DAY =
            java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.forLanguageTag("th-TH"));

    @Transactional(propagation = Propagation.MANDATORY)
    public void sync(Order order, String actor) {
        if (order == null || order.getOrderId() == null) {
            return;
        }
        posts.findByOrderIdForUpdate(order.getOrderId())
                .ifPresent(post -> apply(post, order, order.getOrderStatus(), actor));
    }

    /** The order was removed (admin hide) — the post is handled as if the order was cancelled. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void orderRemoved(Order order, String actor) {
        if (order == null || order.getOrderId() == null) {
            return;
        }
        posts.findByOrderIdForUpdate(order.getOrderId())
                .ifPresent(post -> apply(post, order, OrderStatus.CANCELLED, actor));
    }

    /**
     * The post's order is on a job for this day (job created / edited): when that day differs from the day the
     * customer asked for, the customer hears "นัดส่งวันที่ …" — once per day value (flow-gap fix 2026-12-12).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void scheduled(Order order, LocalDateTime jobDate) {
        if (order == null || order.getOrderId() == null || jobDate == null) {
            return;
        }
        LocalDate day = jobDate.toLocalDate();
        posts.findByOrderIdForUpdate(order.getOrderId())
                .filter(post -> CustomerPostStatus.ACCEPTED.equals(post.getPostStatus())
                        || CustomerPostStatus.IN_PROGRESS.equals(post.getPostStatus()))
                .filter(post -> !day.equals(post.getDeliveryDate()))
                .ifPresent(post -> users.findById(post.getCustomerUserId()).ifPresent(customer -> notifications.publish(
                        Notification.builder()
                                .recipientUsername(customer.getUsername())
                                .notificationType(NotificationType.POST_SCHEDULED)
                                .title("นัดส่ง “" + post.getItemText() + "” วันที่ " + day.format(DAY))
                                .message("เจ้าของรถจัดรอบส่งของคุณไว้วันที่ " + day.format(DAY)
                                        + " (วันที่ขอไว้ " + post.getDeliveryDate().format(DAY) + ") — โทรคุยกับเจ้าของรถได้ในหน้าโพส")
                                .postId(post.getPostId())
                                .targetDate(day)
                                .dedupeKey(NotificationType.POST_SCHEDULED + ":" + post.getPostId() + ":" + order.getOrderId() + ":" + day)
                                .build())));
    }

    /** The owner refused the customer's cancel request — the delivery goes on. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelRejected(Order order, String actor) {
        if (order == null || order.getOrderId() == null) {
            return;
        }
        posts.findByOrderIdForUpdate(order.getOrderId())
                .filter(post -> post.getCancelRequestedAt() != null)
                .ifPresent(post -> {
                    post.setCancelRequestedAt(null);
                    touch(post, actor);
                    notifyCustomer(post, NotificationType.POST_CANCEL_REJECTED,
                            "เจ้าของรถยังจะไปส่ง “" + post.getItemText() + "”",
                            "เจ้าของรถไม่อนุมัติการยกเลิก — โทรคุยกับเจ้าของรถได้", order.getOrderId());
                });
    }

    private void apply(CustomerPost post, Order order, String orderStatus, String actor) {
        String before = post.getPostStatus();
        LocalDateTime now = LocalDateTime.now(clock);
        Long orderId = order.getOrderId();
        String status = orderStatus == null ? "" : orderStatus.toUpperCase();
        switch (status) {
            case OrderStatus.NEW, OrderStatus.ASSIGNED -> {
                post.setPostStatus(CustomerPostStatus.ACCEPTED);
                post.setClosedAt(null);
            }
            case OrderStatus.IN_TRANSIT -> {
                post.setPostStatus(CustomerPostStatus.IN_PROGRESS);
                post.setClosedAt(null);
                if (!CustomerPostStatus.IN_PROGRESS.equals(before)) {
                    notifyCustomer(post, NotificationType.POST_IN_PROGRESS, "เริ่มส่ง “" + post.getItemText() + "” แล้ว",
                            "เจ้าของรถออกรถไปส่งของแล้ว", orderId);
                }
            }
            case OrderStatus.PENDING -> {
                post.setPostStatus(CustomerPostStatus.ACCEPTED);
                post.setClosedAt(null);
                post.setCancelRequestedAt(null);
                if (!CustomerPostStatus.ACCEPTED.equals(before)) {
                    notifyCustomer(post, NotificationType.POST_RESCHEDULED, "เลื่อนส่ง “" + post.getItemText() + "”",
                            "รอบนี้ยังส่งไม่ได้ — เจ้าของรถจะนัดวันส่งใหม่ จะแจ้งให้ทราบเมื่อจัดรอบแล้ว", orderId);
                }
            }
            case OrderStatus.COMPLETED -> {
                post.setPostStatus(CustomerPostStatus.COMPLETED);
                post.setClosedAt(order.getDeliveryDate() != null ? order.getDeliveryDate() : now);
                post.setCancelRequestedAt(null);
                if (!CustomerPostStatus.COMPLETED.equals(before)) {
                    notifyCustomer(post, NotificationType.POST_DELIVERED, "ส่ง “" + post.getItemText() + "” ถึงแล้ว",
                            "ให้คะแนนเจ้าของรถได้ที่เมนูจัดการ → ส่งแล้ว", orderId);
                }
            }
            case OrderStatus.CANCELLED, OrderStatus.FAILED -> closeOrReopen(post, orderId, before, now);
            default -> log.warn("order {} has unknown status {} — post {} left as {}", orderId, status, post.getPostId(), before);
        }
        if (!Objects.equals(before, post.getPostStatus())) {
            log.info("customer post {} {} -> {} (order {} {})", post.getPostId(), before, post.getPostStatus(), orderId, status);
        }
        touch(post, actor);
    }

    /** The order ended without delivery: the customer's own cancel, back to the feed, or failed (design D2). */
    private void closeOrReopen(CustomerPost post, Long orderId, String before, LocalDateTime now) {
        if (post.getCancelRequestedAt() != null || CustomerPostStatus.CANCELLED.equals(before)) {
            post.setPostStatus(CustomerPostStatus.CANCELLED);
            if (post.getClosedAt() == null) {
                post.setClosedAt(now);
            }
            return;
        }
        if (CustomerPostStatus.FAILED.equals(before)) {
            return;
        }
        LocalDate today = now.toLocalDate();
        if (!post.getDeliveryDate().isBefore(today)) {
            requests.findByOrderIdAndStatus(orderId, Status.ACCEPTED).ifPresent(request -> {
                request.setStatus(Status.RELEASED);
                request.setUpdatedAt(now);
            });
            post.setPostStatus(CustomerPostStatus.OPEN);
            post.setAcceptedByUserId(null);
            post.setAcceptedAt(null);
            post.setOrderId(null);
            post.setClosedAt(null);
            notifyCustomer(post, NotificationType.POST_RELEASED, "เจ้าของรถยกเลิกงาน “" + post.getItemText() + "”",
                    "โพสกลับมารอคนรับแล้ว — เจ้าของรถคนอื่นเสนอรับงานได้ หรือส่งหาเจ้าของรถคนโปรด", orderId);
            return;
        }
        post.setPostStatus(CustomerPostStatus.FAILED);
        post.setClosedAt(now);
        notifyCustomer(post, NotificationType.POST_FAILED, "ส่ง “" + post.getItemText() + "” ไม่สำเร็จ",
                "เลยวันส่งแล้ว — โพสอีกครั้งได้ที่หน้ารายละเอียดโพส", orderId);
    }

    private void touch(CustomerPost post, String actor) {
        post.setUpdatedAt(LocalDateTime.now(clock));
        post.setUpdatedBy(actor == null ? "system" : actor);
        posts.save(post);
    }

    private void notifyCustomer(CustomerPost post, String type, String title, String message, Long orderId) {
        User customer = users.findById(post.getCustomerUserId()).orElse(null);
        if (customer == null) {
            return;
        }
        notifications.publish(Notification.builder()
                .recipientUsername(customer.getUsername())
                .notificationType(type)
                .title(title)
                .message(message)
                .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                .dedupeKey(type + ":" + post.getPostId() + ":" + orderId + ":" + LocalDateTime.now(clock))
                .build());
    }
}
