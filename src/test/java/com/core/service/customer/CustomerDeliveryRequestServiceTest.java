package com.core.service.customer;

import com.authen.entity.Role;
import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.dto.customer.CustomerDeliveryDtos.SendExisting;
import com.core.dto.customer.CustomerDeliveryDtos.SendNew;
import com.core.dto.customer.CustomerPostRequest;
import com.core.dto.customer.CustomerPostResponse;
import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerDeliveryRequest.Status;
import com.core.entity.CustomerPost;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerFavoriteCarrierRepository;
import com.core.repository.CustomerPostRepository;
import com.core.service.notification.NotificationPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerDeliveryRequestServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T08:00:00Z"), ZoneId.of("Asia/Bangkok"));

    @Mock private CustomerAccess access;
    @Mock private CustomerFavoriteCarrierService carrierService;
    @Mock private CustomerFavoriteCarrierRepository favorites;
    @Mock private CustomerDeliveryRequestRepository requests;
    @Mock private CustomerPostRepository posts;
    @Mock private CustomerPostService postService;
    @Mock private CustomerAddressRules addresses;
    @Mock private UserRepository users;
    @Mock private NotificationPublisher notifications;
    @Mock private com.core.service.review.ReviewService reviews;
    @Mock private CustomerPostMatchService matchService;
    private CustomerDeliveryRequestService service;

    @BeforeEach
    void setUp() {
        service = new CustomerDeliveryRequestService(access, carrierService, favorites, requests, posts,
                postService, addresses, users, notifications, reviews, CLOCK,
                matchService, org.mockito.Mockito.mock(com.core.repository.OrderRepository.class));
    }

    @Test
    void should_return_existing_request_when_same_post_and_carrier_are_sent_again() {
        //GIVEN
        CustomerPost post = post();
        when(access.requireCustomer("customer")).thenReturn(user(1, "customer", "CUSTOMER"));
        when(carrierService.findCarrier(2)).thenReturn(user(2, "carrier", "USER_VIP_0"));
        when(favorites.exists(1, 2)).thenReturn(true);
        when(posts.findMineForUpdate(10L, 1)).thenReturn(Optional.of(post));
        when(requests.findByPost_PostIdAndStatusAndInitiatedBy(10L, Status.PENDING, CustomerDeliveryRequest.Initiator.CUSTOMER))
                .thenReturn(Optional.of(pending(post)));

        //WHEN
        var result = service.sendExisting("customer", new SendExisting(10L, 2));

        //THEN
        assertThat(result.requestId()).isEqualTo(20L);
        assertThat(result.status()).isEqualTo("PENDING");
        verify(requests, never()).save(any());
        verify(notifications, never()).publish(any());
    }

    @Test
    void should_reject_a_second_carrier_while_another_request_is_pending() {
        //GIVEN
        CustomerPost post = post();
        when(access.requireCustomer("customer")).thenReturn(user(1, "customer", "CUSTOMER"));
        when(carrierService.findCarrier(3)).thenReturn(user(3, "other", "USER_VIP_0"));
        when(favorites.exists(1, 3)).thenReturn(true);
        when(posts.findMineForUpdate(10L, 1)).thenReturn(Optional.of(post));
        when(requests.findByPost_PostIdAndStatusAndInitiatedBy(10L, Status.PENDING, CustomerDeliveryRequest.Initiator.CUSTOMER))
                .thenReturn(Optional.of(pending(post)));

        //WHEN
        var result = assertThatThrownBy(() -> service.sendExisting("customer", new SendExisting(10L, 3)));

        //THEN
        result.isInstanceOf(IllegalArgumentException.class);
        verify(requests, never()).save(any());
        verify(notifications, never()).publish(any());
    }

    @Test
    void should_create_and_send_the_new_post_to_the_favorite_carrier() {
        //GIVEN
        CustomerPostRequest draft = CustomerPostRequest.builder().itemText("ข้าวสาร").build();
        when(access.requireCustomer("customer")).thenReturn(user(1, "customer", "CUSTOMER"));
        when(carrierService.findCarrier(2)).thenReturn(user(2, "carrier", "USER_VIP_0"));
        when(favorites.exists(1, 2)).thenReturn(true);
        when(postService.create("customer", draft)).thenReturn(CustomerPostResponse.builder().postId(10L).build());
        when(posts.findMineForUpdate(10L, 1)).thenReturn(Optional.of(post()));
        when(requests.save(any())).thenAnswer(invocation -> {
            CustomerDeliveryRequest request = invocation.getArgument(0);
            request.setRequestId(20L);
            return request;
        });

        //WHEN
        var result = service.sendNew("customer", new SendNew(2, draft));

        //THEN
        assertThat(result.postId()).isEqualTo(10L);
        assertThat(result.carrierId()).isEqualTo(2);
        assertThat(result.status()).isEqualTo("PENDING");
        verify(notifications).publish(argThat(notification -> notification.getRecipientUsername().equals("carrier")
                && notification.getNotificationType().equals(NotificationType.CUSTOMER_DELIVERY_REQUESTED)));
    }

    @Test
    void should_hide_contact_details_until_the_selected_carrier_accepts() {
        //GIVEN
        CustomerPost post = post();
        CustomerDeliveryRequest request = pending(post);
        when(users.findByUsername("carrier")).thenReturn(Optional.of(user(2, "carrier", "USER_VIP_0")));
        when(requests.findByCarrierUserIdAndPost_DeletedAtIsNullAndInitiatedByOrderByRequestIdDesc(2,
                CustomerDeliveryRequest.Initiator.CUSTOMER)).thenReturn(List.of(request));
        // the match (order + statuses) has its own service — here it only flips the statuses
        org.mockito.Mockito.doAnswer(invocation -> {
            request.setStatus(Status.ACCEPTED);
            post.setPostStatus(CustomerPostStatus.ACCEPTED);
            post.setAcceptedByUserId(2);
            return null;
        }).when(matchService).match(any(), any(), any(), any());
        when(requests.findTargetPostId(20L, 2)).thenReturn(Optional.of(10L));
        when(posts.findByIdForUpdate(10L)).thenReturn(Optional.of(post));
        when(requests.findById(20L)).thenReturn(Optional.of(request));
        when(users.findById(1)).thenReturn(Optional.of(user(1, "customer", "CUSTOMER")));

        //WHEN
        var before = service.listIncoming("carrier").getFirst();
        var after = service.respond("carrier", 20L, true);

        //THEN
        assertThat(before.contactPhone()).isNull();
        assertThat(before.dropoff().getAddressLine()).isNull();
        assertThat(before.note()).isEqualTo("โทรก่อนส่ง");   // shown before accepting, phone numbers / links masked
        assertThat(after.contactPhone()).isEqualTo("0912345678");
        assertThat(after.dropoff().getAddressLine()).isEqualTo("เลขที่ 123");
        assertThat(after.status()).isEqualTo("ACCEPTED");
        assertThat(post.getPostStatus()).isEqualTo(CustomerPostStatus.ACCEPTED);
        assertThat(post.getAcceptedByUserId()).isEqualTo(2);
        verify(notifications).publish(argThat(notification -> notification.getRecipientUsername().equals("customer")));
    }

    @Test
    void should_refuse_a_response_when_request_belongs_to_another_carrier() {
        //GIVEN
        when(users.findByUsername("other")).thenReturn(Optional.of(user(3, "other", "USER_VIP_0")));

        //WHEN
        var result = assertThatThrownBy(() -> service.respond("other", 20L, true));

        //THEN
        result.isInstanceOf(NotFoundException.class);
        verify(posts, never()).findByIdForUpdate(any());
        verify(notifications, never()).publish(any());
    }

    private static CustomerPost post() {
        return CustomerPost.builder().postId(10L).customerUserId(1).postStatus(CustomerPostStatus.OPEN)
                .itemText("ข้าวสาร").deliveryDate(LocalDate.now(CLOCK).plusDays(1))
                .dropoffSubdistrictCode("470101").dropoffAddressLine("เลขที่ 123").contactPhone("0912345678")
                .note("โทรก่อนส่ง").build();
    }

    private static CustomerDeliveryRequest pending(CustomerPost post) {
        return CustomerDeliveryRequest.builder().requestId(20L).post(post).carrierUserId(2)
                .status(Status.PENDING).createdAt(LocalDateTime.now(CLOCK)).build();
    }

    private static User user(int id, String name, String roleName) {
        Role role = new Role();
        role.setRoleName(roleName);
        User user = new User();
        user.setUserId(id);
        user.setUsername(name);
        user.setRole(role);
        return user;
    }
}
