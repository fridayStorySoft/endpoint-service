package com.core.service.notification.reminder;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.NotificationType;
import com.core.constant.ReviewOptions;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.repository.CustomerPostRepository;
import com.core.service.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * "อย่าลืมให้คะแนนเจ้าของรถ" (flow-gap fix 2026-12-12): once per delivered post that the customer has not rated,
 * from the day after delivery while the 14-day window is still open (dedupe key per post, so a missed run is caught
 * up the next day and nobody is reminded twice).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewReminderService {

    // remind only while at least this many days of the window are left
    static final int MIN_DAYS_LEFT = 2;

    private final CustomerPostRepository posts;
    private final UserRepository users;
    private final NotificationPublisher publisher;
    private final Clock clock;

    @Transactional
    public int run() {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime to = today.atStartOfDay();   // delivered before today
        LocalDateTime from = to.minusDays(ReviewOptions.WINDOW_DAYS - MIN_DAYS_LEFT);
        List<CustomerPost> due = posts.findDeliveredNotReviewed(from, to);
        if (due.isEmpty()) {
            return 0;
        }
        Map<Integer, User> customers = users.findAllById(due.stream().map(CustomerPost::getCustomerUserId).distinct().toList())
                .stream().collect(Collectors.toMap(User::getUserId, Function.identity()));
        int created = 0;
        for (CustomerPost post : due) {
            User customer = customers.get(post.getCustomerUserId());
            if (customer == null || customer.getDeletedAt() != null || !Boolean.TRUE.equals(customer.getIsActive())) {
                continue;
            }
            boolean sent = publisher.publish(Notification.builder()
                    .recipientUsername(customer.getUsername())
                    .notificationType(NotificationType.REVIEW_REMINDER)
                    .title("ให้คะแนนเจ้าของรถหน่อยไหม")
                    .message("“" + post.getItemText() + "” ส่งถึงแล้ว — ให้ดาวเจ้าของรถได้ภายใน "
                            + ReviewOptions.WINDOW_DAYS + " วันหลังส่ง")
                    .postId(post.getPostId())
                    .targetDate(post.getDeliveryDate())
                    .dedupeKey(NotificationType.REVIEW_REMINDER + ":" + post.getPostId())
                    .build());
            if (sent) {
                created++;
            }
        }
        log.info("Review reminders: {} post(s) due, {} created", due.size(), created);
        return created;
    }
}
