package com.core.service.customer;

import com.authen.entity.Role;
import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.AccountRole;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountClosureServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    @Mock private CustomerPostRepository posts;
    @Mock private CustomerDeliveryRequestRepository requests;
    @Mock private OrderRepository orders;
    @Mock private OrderService orderService;
    @Mock private UserRepository users;
    @Mock private NotificationPublisher notifications;

    private AccountClosureService service;

    @BeforeEach
    void setUp() {
        service = new AccountClosureService(posts, requests, orders, orderService, users, notifications, CLOCK);
    }

    private static User user(int id, String username, String role) {
        User user = new User();
        user.setUserId(id);
        user.setUsername(username);
        Role r = new Role();
        r.setRoleName(role);
        user.setRole(r);
        return user;
    }

    private static CustomerPost acceptedPost(long postId, long orderId) {
        return CustomerPost.builder().postId(postId).customerUserId(1).acceptedByUserId(2).orderId(orderId)
                .postStatus(CustomerPostStatus.ACCEPTED).itemText("ตู้เย็น").build();
    }

    @Test
    void should_cancelOnlyOrdersNotYetOnTheRoad_when_ownerIsDisabled() {
        //GIVEN — post 10 → order NEW (released), post 11 → order ASSIGNED (in a job: owner / admin decide)
        User owner = user(2, "anucha", "USER_VIP_0");
        when(posts.findByAcceptedByUserIdAndPostStatusAndDeletedAtIsNull(2, CustomerPostStatus.ACCEPTED))
                .thenReturn(List.of(acceptedPost(10L, 100L), acceptedPost(11L, 101L)));
        when(orders.findById(100L)).thenReturn(Optional.of(Order.builder().orderId(100L).orderStatus("NEW").createdBy("anucha").build()));
        when(orders.findById(101L)).thenReturn(Optional.of(Order.builder().orderId(101L).orderStatus("ASSIGNED").createdBy("anucha").build()));
        when(requests.findAllByCarrierUserIdAndStatus(2, Status.PENDING)).thenReturn(List.of());
        //WHEN
        service.accountClosed(owner, false, "admin");
        //THEN
        verify(orderService).cancelOrder(100L, "anucha");
        verify(orderService, never()).cancelOrder(101L, "anucha");
    }

    @Test
    void should_cancelPendingRequestsAndTellCustomerOfDirectOne_when_ownerIsDeleted() {
        //GIVEN — a direct request from a customer and an offer the owner made
        User owner = user(2, "anucha", "USER_VIP_0");
        CustomerPost post = CustomerPost.builder().postId(10L).customerUserId(1).itemText("ตู้เย็น").build();
        CustomerDeliveryRequest direct = CustomerDeliveryRequest.builder().requestId(7L).post(post).carrierUserId(2)
                .status(Status.PENDING).initiatedBy(Initiator.CUSTOMER).build();
        CustomerDeliveryRequest offer = CustomerDeliveryRequest.builder().requestId(8L).post(post).carrierUserId(2)
                .status(Status.PENDING).initiatedBy(Initiator.CARRIER).build();
        when(posts.findByAcceptedByUserIdAndPostStatusAndDeletedAtIsNull(2, CustomerPostStatus.ACCEPTED)).thenReturn(List.of());
        when(requests.findAllByCarrierUserIdAndStatus(2, Status.PENDING)).thenReturn(List.of(direct, offer));
        when(users.findById(1)).thenReturn(Optional.of(user(1, "malai", AccountRole.CUSTOMER)));
        //WHEN
        service.accountClosed(owner, true, "admin");
        //THEN
        assertThat(direct.getStatus()).isEqualTo(Status.CANCELLED);
        assertThat(offer.getStatus()).isEqualTo(Status.CANCELLED);
        assertThat(offer.getRespondedAt()).isEqualTo(NOW);
        ArgumentCaptor<Notification> sent = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).publish(sent.capture());
        assertThat(sent.getValue().getRecipientUsername()).isEqualTo("malai");
        assertThat(sent.getValue().getNotificationType()).isEqualTo(NotificationType.CARRIER_UNAVAILABLE);
    }

    @Test
    void should_closeOpenPostsAndTellOfferingOwners_when_customerIsDeleted() {
        //GIVEN
        User customer = user(1, "malai", AccountRole.CUSTOMER);
        CustomerPost open = CustomerPost.builder().postId(10L).customerUserId(1).postStatus(CustomerPostStatus.OPEN).itemText("ตู้เย็น").build();
        CustomerDeliveryRequest offer = CustomerDeliveryRequest.builder().requestId(8L).post(open).carrierUserId(2)
                .status(Status.PENDING).initiatedBy(Initiator.CARRIER).build();
        when(posts.findByCustomerUserIdAndPostStatusAndDeletedAtIsNull(1, CustomerPostStatus.OPEN)).thenReturn(List.of(open));
        when(requests.findAllByPost_PostIdAndStatus(10L, Status.PENDING)).thenReturn(List.of(offer));
        when(users.findById(2)).thenReturn(Optional.of(user(2, "anucha", "USER_VIP_0")));
        //WHEN
        service.accountClosed(customer, true, "admin");
        //THEN
        assertThat(open.getPostStatus()).isEqualTo(CustomerPostStatus.CANCELLED);
        assertThat(open.getUpdatedBy()).isEqualTo("admin");
        assertThat(offer.getStatus()).isEqualTo(Status.CANCELLED);
        verify(posts).save(open);
        verify(notifications).publish(any(Notification.class));
    }

    @Test
    void should_leavePostsAsTheyAre_when_customerIsOnlyDisabled() {
        //GIVEN — disabling can be undone: the posts stay
        User customer = user(1, "malai", AccountRole.CUSTOMER);
        //WHEN
        service.accountClosed(customer, false, "admin");
        //THEN
        verifyNoInteractions(posts, requests, orderService, notifications);
    }

    @Test
    void should_doNothing_when_driverIsClosed() {
        //GIVEN — drivers never hold customer posts
        User driver = user(3, "driver1", AccountRole.DRIVER);
        //WHEN
        service.accountClosed(driver, true, "admin");
        //THEN
        verifyNoInteractions(posts, requests, orderService, notifications);
        verify(orderService, never()).cancelOrder(anyLong(), anyString());
    }
}
