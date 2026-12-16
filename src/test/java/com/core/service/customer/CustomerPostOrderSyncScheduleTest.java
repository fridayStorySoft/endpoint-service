package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.entity.Order;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerPostRepository;
import com.core.service.notification.NotificationPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** {@link CustomerPostOrderSync#scheduled}: the customer hears when the owner's job day differs from the asked day. */
@ExtendWith(MockitoExtension.class)
class CustomerPostOrderSyncScheduleTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate ASKED = LocalDate.of(2026, 12, 15);

    @Mock private CustomerPostRepository posts;
    @Mock private CustomerDeliveryRequestRepository requests;
    @Mock private UserRepository users;
    @Mock private NotificationPublisher notifications;

    private CustomerPostOrderSync sync;
    private final Order order = Order.builder().orderId(100L).build();

    @BeforeEach
    void setUp() {
        sync = new CustomerPostOrderSync(posts, requests, users, notifications, CLOCK);
    }

    private static CustomerPost post(String status) {
        return CustomerPost.builder().postId(10L).customerUserId(1).orderId(100L).postStatus(status)
                .deliveryDate(ASKED).itemText("ตู้เย็น").build();
    }

    @Test
    void should_tellCustomerTheNewDay_when_jobIsOnAnotherDay() {
        //GIVEN
        when(posts.findByOrderIdForUpdate(100L)).thenReturn(Optional.of(post(CustomerPostStatus.ACCEPTED)));
        User customer = new User();
        customer.setUsername("malai");
        when(users.findById(1)).thenReturn(Optional.of(customer));
        //WHEN
        sync.scheduled(order, LocalDate.of(2026, 12, 17).atTime(9, 0));
        //THEN
        ArgumentCaptor<Notification> sent = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).publish(sent.capture());
        assertThat(sent.getValue().getNotificationType()).isEqualTo(NotificationType.POST_SCHEDULED);
        assertThat(sent.getValue().getTargetDate()).isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(sent.getValue().getDedupeKey()).isEqualTo("POST_SCHEDULED:10:100:2026-12-17");
    }

    @Test
    void should_stayQuiet_when_jobIsOnTheAskedDay() {
        //GIVEN
        when(posts.findByOrderIdForUpdate(100L)).thenReturn(Optional.of(post(CustomerPostStatus.ACCEPTED)));
        //WHEN
        sync.scheduled(order, ASKED.atTime(13, 0));
        //THEN
        verify(notifications, never()).publish(any());
    }

    @Test
    void should_stayQuiet_when_postIsAlreadyDelivered() {
        //GIVEN
        when(posts.findByOrderIdForUpdate(100L)).thenReturn(Optional.of(post(CustomerPostStatus.COMPLETED)));
        //WHEN
        sync.scheduled(order, LocalDate.of(2026, 12, 17).atTime(9, 0));
        //THEN
        verify(notifications, never()).publish(any());
    }
}
