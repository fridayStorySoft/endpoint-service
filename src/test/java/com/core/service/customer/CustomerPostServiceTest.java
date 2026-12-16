package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.CustomerPostStatus;
import com.core.dto.customer.CustomerAddressDto;
import com.core.dto.customer.CustomerPostRequest;
import com.core.dto.customer.CustomerPostResponse;
import com.core.dto.master.AddressInfoDto;
import com.core.entity.CustomerPost;
import com.core.repository.CustomerPlaceRepository;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerPostRepository;
import com.core.service.notification.NotificationPublisher;
import com.core.service.profile.ProfileService;
import com.core.service.profile.ProfileService.CarrierDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerPostServiceTest {

    private static final String USERNAME = "customer1";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T08:00:00Z"), ZoneOffset.UTC);

    @Mock private CustomerAccess customerAccess;
    @Mock private CustomerAddressRules addressRules;
    @Mock private CustomerPostRepository posts;
    @Mock private CustomerDeliveryRequestRepository deliveryRequests;
    @Mock private CustomerPostCommentService comments;
    @Mock private CustomerPlaceRepository places;
    @Mock private UserRepository users;
    @Mock private ProfileService profiles;
    @Mock private NotificationPublisher notifications;
    @Mock private com.core.service.review.ReviewService reviews;

    private CustomerPostService service;

    @BeforeEach
    void setUp() {
        service = new CustomerPostService(customerAccess, addressRules, posts, deliveryRequests, comments, places, users, profiles, notifications, reviews, CLOCK,
                org.mockito.Mockito.mock(com.core.repository.OrderRepository.class), org.mockito.Mockito.mock(com.core.service.OrderService.class),
                org.mockito.Mockito.mock(com.core.service.JobService.class),
                org.mockito.Mockito.mock(com.core.repository.DeliveryRoutingRepository.class),
                org.mockito.Mockito.mock(com.core.repository.UserReportRepository.class));
        User customer = new User();
        customer.setUserId(1);
        customer.setUsername(USERNAME);
        when(customerAccess.requireCustomer(USERNAME)).thenReturn(customer);
    }

    @Test
    void should_save_manual_category_when_it_differs_from_the_description() {
        //GIVEN
        CustomerPostRequest request = request();
        request.setItemCategory("PARCEL");
        request.setItemCategoryManual(true);
        stubDropoff(request);
        when(posts.save(any(CustomerPost.class))).thenAnswer(invocation -> {
            CustomerPost post = invocation.getArgument(0);
            post.setPostId(10L);
            return post;
        });

        //WHEN
        CustomerPostResponse response = service.create(USERNAME, request);

        //THEN
        assertThat(response.getItemCategory()).isEqualTo("PARCEL");
        assertThat(response.isItemCategoryManual()).isTrue();
        verify(posts).save(argThat(post ->
                "PARCEL".equals(post.getItemCategory()) && post.isItemCategoryManual()));
    }

    @Test
    void should_reject_unknown_category_when_creating_a_post() {
        //GIVEN
        CustomerPostRequest request = request();
        request.setItemCategory("UNKNOWN");

        //WHEN
        var result = assertThatThrownBy(() -> service.create(USERNAME, request));

        //THEN
        result.isInstanceOf(IllegalArgumentException.class).hasMessage(CustomerPostService.CATEGORY_INVALID);
        verify(posts, never()).save(any(CustomerPost.class));
    }

    @Test
    void should_keep_manual_category_when_older_client_omits_category() {
        //GIVEN
        CustomerPostRequest request = request();
        stubDropoff(request);
        CustomerPost post = CustomerPost.builder().postId(10L).postStatus(CustomerPostStatus.OPEN)
                .itemText("ของฝาก").itemCategory("PARCEL").itemCategoryManual(true).build();
        when(posts.findMineForUpdate(10L, 1)).thenReturn(Optional.of(post));

        //WHEN
        CustomerPostResponse response = service.update(USERNAME, 10L, request);

        //THEN
        assertThat(response.getItemText()).isEqualTo(request.getItemText());
        assertThat(response.getItemCategory()).isEqualTo("PARCEL");
        assertThat(response.isItemCategoryManual()).isTrue();
    }

    @Test
    void should_clear_stale_suggestion_when_older_client_changes_description() {
        //GIVEN
        CustomerPostRequest request = request();
        stubDropoff(request);
        CustomerPost post = CustomerPost.builder().postId(10L).postStatus(CustomerPostStatus.OPEN)
                .itemText("อาหารกล่อง").itemCategory("FOOD").build();
        when(posts.findMineForUpdate(10L, 1)).thenReturn(Optional.of(post));

        //WHEN
        CustomerPostResponse response = service.update(USERNAME, 10L, request);

        //THEN
        assertThat(response.getItemCategory()).isNull();
        assertThat(response.isItemCategoryManual()).isFalse();
    }

    @Test
    void should_show_carrier_profiles_only_for_linked_delivery_posts() {
        //GIVEN
        User carrier = new User();
        carrier.setUserId(2);
        carrier.setFirstName("พิมพ์ชนก");
        carrier.setLastName("แก้วมณี");
        carrier.setPictureUrl("https://example.test/carrier.png");
        carrier.setPhone("0891234567");
        User deletedCarrier = new User();
        deletedCarrier.setUserId(3);
        deletedCarrier.setDeletedAt(LocalDateTime.now(CLOCK));
        deletedCarrier.setPhone("0897654321");
        when(posts.findMine(1)).thenReturn(List.of(
                CustomerPost.builder().postId(10L).postStatus(CustomerPostStatus.ACCEPTED).acceptedByUserId(2).build(),
                CustomerPost.builder().postId(11L).postStatus(CustomerPostStatus.IN_PROGRESS).acceptedByUserId(2).build(),
                CustomerPost.builder().postId(12L).postStatus(CustomerPostStatus.COMPLETED).acceptedByUserId(2).build(),
                CustomerPost.builder().postId(13L).postStatus(CustomerPostStatus.COMPLETED).acceptedByUserId(3).build(),
                CustomerPost.builder().postId(14L).postStatus(CustomerPostStatus.COMPLETED).build(),
                CustomerPost.builder().postId(15L).postStatus(CustomerPostStatus.OPEN).acceptedByUserId(2).build()));
        when(users.findAllById(List.of(2, 3))).thenReturn(List.of(carrier, deletedCarrier));
        when(profiles.carrierDetailsOf(anyCollection())).thenReturn(Map.of(
                2, new CarrierDetails("88 ถ.สุขเกษม ต.ธาตุเชิงชุม อ.เมืองสกลนคร จ.สกลนคร", "กข 1234 สกลนคร", "อ.เมืองสกลนคร จ.สกลนคร")));

        //WHEN
        List<CustomerPostResponse> result = service.listMine(USERNAME);

        //THEN
        assertThat(result.subList(0, 3)).allSatisfy(post -> {
            assertThat(post.getCarrierName()).isEqualTo("พิมพ์ชนก แก้วมณี");
            assertThat(post.getCarrierPictureUrl()).isEqualTo("https://example.test/carrier.png");
            assertThat(post.getCarrierPhone()).isEqualTo("0891234567");
            assertThat(post.getCarrierAddress()).isEqualTo("88 ถ.สุขเกษม ต.ธาตุเชิงชุม อ.เมืองสกลนคร จ.สกลนคร");
            assertThat(post.getCarrierVehiclePlate()).isEqualTo("กข 1234 สกลนคร");
        });
        assertThat(result.subList(3, 6)).allSatisfy(post -> {
            assertThat(post.getCarrierName()).isNull();
            assertThat(post.getCarrierPictureUrl()).isNull();
            assertThat(post.getCarrierPhone()).isNull();
            assertThat(post.getCarrierAddress()).isNull();
            assertThat(post.getCarrierVehiclePlate()).isNull();
        });
        verify(users).findAllById(List.of(2, 3));
        verify(profiles).carrierDetailsOf(argThat(carriers -> carriers.size() == 1 && carriers.contains(carrier)));
    }

    private static CustomerPostRequest request() {
        return CustomerPostRequest.builder()
                .itemText("ข้าวสาร 10 กระสอบ")
                .dropoff(CustomerAddressDto.builder().subdistrictCode("100101").build())
                .deliveryDate(LocalDate.now(CLOCK).plusDays(1))
                .contactPhone("0812345678")
                .build();
    }

    private void stubDropoff(CustomerPostRequest request) {
        when(addressRules.requireArea(eq(request.getDropoff()), isNull(), eq(CustomerPostService.DROPOFF_REQUIRED)))
                .thenReturn(AddressInfoDto.builder().subdistrictCode("100101").build());
    }
}
