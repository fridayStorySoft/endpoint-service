package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.constant.CustomerPostOptions;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.dto.customer.CustomerAddressDto;
import com.core.dto.customer.CustomerPostRequest;
import com.core.dto.customer.CustomerPostResponse;
import com.core.dto.master.AddressInfoDto;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.repository.CustomerPlaceRepository;
import com.core.repository.CustomerPostRepository;
import com.core.service.notification.NotificationPublisher;
import com.core.service.profile.ProfileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Job posts of a customer (role CUSTOMER) — docs/task/enhanment/new-menu-customers/design.md §4–§6.
 * A customer sees and changes only their own posts (someone else's = 404 "ไม่พบโพสนี้").
 * <pre>
 *   OPEN ── cancel ──────────────► CANCELLED
 *    └──── delivery day over ────► EXPIRED   (expireOverdue, scheduled daily)
 * </pre>
 * Edit and cancel only while OPEN. "โพสอีกครั้ง" is a new post made by the webapp from the old one.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerPostService {

    static final String POST_NOT_FOUND = "ไม่พบโพสนี้";
    static final String ITEM_REQUIRED = "บอกว่าจะส่งอะไร เช่น ข้าวสาร 10 กระสอบ";
    static final String PICKUP_REQUIRED = "เลือกที่รับของก่อน";
    static final String DROPOFF_REQUIRED = "เลือกที่ส่งของก่อน";
    static final String DATE_REQUIRED = "เลือกวันส่ง";
    static final String DATE_RANGE = "วันส่งต้องเป็นวันนี้ ถึง " + CustomerPostOptions.MAX_DAYS_AHEAD + " วันข้างหน้า";
    static final String PHONE_REQUIRED = "ใส่เบอร์โทรของคุณ เจ้าของรถจะได้ติดต่อได้";
    static final String VEHICLE_INVALID = "ชนิดรถไม่ถูกต้อง";
    static final String TIME_INVALID = "ช่วงเวลาไม่ถูกต้อง";
    static final String TIME_REQUIRED = "เลือกเวลาส่ง";
    static final String TIME_PASSED = "เวลานี้ผ่านไปแล้ว — เลือกเวลาอื่น";
    static final String BUDGET_INVALID = "ค่าส่งต้องเป็นจำนวนเต็มบาท มากกว่า 0";
    static final String TOO_MANY_OPEN = "มีโพสที่รอคนรับครบ " + CustomerPostOptions.MAX_OPEN_POSTS
            + " โพสแล้ว — ยกเลิกโพสเดิมก่อน แล้วโพสใหม่";
    static final String CANNOT_EDIT = "โพสนี้แก้ไขไม่ได้แล้ว";
    static final String CANNOT_CANCEL = "ยกเลิกไม่ได้ — โพสนี้เปลี่ยนสถานะแล้ว";
    static final int MAX_BUDGET = 1_000_000;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("th-TH"));

    private final CustomerAccess customerAccess;
    private final CustomerAddressRules addressRules;
    private final CustomerPostRepository customerPostRepository;
    private final CustomerPostCommentService commentService;
    private final CustomerPlaceRepository customerPlaceRepository;
    private final UserRepository userRepository;
    private final NotificationPublisher notificationPublisher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<CustomerPostResponse> listMine(String username) {
        User me = customerAccess.requireCustomer(username);
        return toResponses(customerPostRepository.findMine(me.getUserId()));
    }

    @Transactional(readOnly = true)
    public CustomerPostResponse getMine(String username, Long postId) {
        User me = customerAccess.requireCustomer(username);
        CustomerPost post = customerPostRepository.findMine(postId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(POST_NOT_FOUND));
        return toResponses(List.of(post)).get(0);
    }

    @Transactional
    public CustomerPostResponse create(String username, CustomerPostRequest request) {
        User me = customerAccess.requireCustomer(username);
        long open = customerPostRepository.countByCustomerUserIdAndPostStatusAndDeletedAtIsNull(
                me.getUserId(), CustomerPostStatus.OPEN);
        if (open >= CustomerPostOptions.MAX_OPEN_POSTS) {
            throw new IllegalArgumentException(TOO_MANY_OPEN);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        CustomerPost post = CustomerPost.builder()
                .customerUserId(me.getUserId())
                .postStatus(CustomerPostStatus.OPEN)
                .postedAt(now)
                .createdAt(now)
                .createdBy(me.getUsername())
                .build();
        apply(post, request, now);
        customerPostRepository.save(post);
        afterSave(me, request, now);
        return toResponses(List.of(post)).get(0);
    }

    @Transactional
    public CustomerPostResponse update(String username, Long postId, CustomerPostRequest request) {
        User me = customerAccess.requireCustomer(username);
        CustomerPost post = customerPostRepository.findMineForUpdate(postId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(POST_NOT_FOUND));
        if (!CustomerPostStatus.OPEN.equals(post.getPostStatus())) {
            throw new IllegalArgumentException(CANNOT_EDIT);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        apply(post, request, now);
        post.setUpdatedAt(now);
        post.setUpdatedBy(me.getUsername());
        customerPostRepository.save(post);
        afterSave(me, request, now);
        return toResponses(List.of(post)).get(0);
    }

    /** OPEN → CANCELLED. No reason is asked (design.md Q17). */
    @Transactional
    public CustomerPostResponse cancel(String username, Long postId) {
        User me = customerAccess.requireCustomer(username);
        CustomerPost post = customerPostRepository.findMineForUpdate(postId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(POST_NOT_FOUND));
        if (!CustomerPostStatus.OPEN.equals(post.getPostStatus())) {
            throw new IllegalArgumentException(CANNOT_CANCEL);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        post.setPostStatus(CustomerPostStatus.CANCELLED);
        post.setClosedAt(now);
        post.setUpdatedAt(now);
        post.setUpdatedBy(me.getUsername());
        customerPostRepository.save(post);
        return toResponses(List.of(post)).get(0);
    }

    /**
     * Scheduled daily: OPEN posts whose delivery day is over (before today) → EXPIRED, and the customer is told
     * (POST_EXPIRED, once per post).
     *
     * @return number of posts closed
     */
    @Transactional
    public int expireOverdue() {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime now = LocalDateTime.now(clock);
        List<CustomerPost> due = customerPostRepository.findOpenDueBefore(today);
        if (due.isEmpty()) {
            return 0;
        }
        Map<Integer, User> owners = userRepository.findAllById(
                        due.stream().map(CustomerPost::getCustomerUserId).distinct().toList()).stream()
                .collect(Collectors.toMap(User::getUserId, Function.identity()));
        for (CustomerPost post : due) {
            post.setPostStatus(CustomerPostStatus.EXPIRED);
            post.setClosedAt(now);
            post.setUpdatedAt(now);
            post.setUpdatedBy("system");
            User owner = owners.get(post.getCustomerUserId());
            if (owner != null) {
                notificationPublisher.publish(Notification.builder()
                        .recipientUsername(owner.getUsername())
                        .notificationType(NotificationType.POST_EXPIRED)
                        .title("โพส “" + post.getItemText() + "” ไม่มีคนรับ")
                        .message("ไม่มีเจ้าของรถรับงานทันวันส่ง " + post.getDeliveryDate().format(DAY)
                                + " — โพสอีกครั้งได้ที่ \"โพสต์ของฉัน\"")
                        .targetDate(post.getDeliveryDate())
                        .dedupeKey(NotificationType.POST_EXPIRED + ":" + post.getPostId())
                        .build());
            }
        }
        customerPostRepository.saveAll(due);
        log.info("customer posts expired: {}", due.size());
        return due.size();
    }

    // ---- rules ----

    /** Checks every field of the request and writes it to the post (district / province from the subdistrict). */
    private void apply(CustomerPost post, CustomerPostRequest request, LocalDateTime now) {
        String item = CustomerAddressRules.blankToNull(request.getItemText());
        if (item == null) {
            throw new IllegalArgumentException(ITEM_REQUIRED);
        }
        String vehicle = option(request.getVehicleSize(), CustomerPostOptions.VEHICLE_ANY,
                CustomerPostOptions.VEHICLE_SIZES, VEHICLE_INVALID);
        // pickup is optional ("I just want rice by tomorrow") — no subdistrict = no pickup
        CustomerAddressDto p = request.getPickup();
        boolean hasPickup = p != null && CustomerAddressRules.blankToNull(p.getSubdistrictCode()) != null;
        AddressInfoDto pickup = hasPickup
                ? addressRules.requireArea(p, post.getPickupSubdistrictCode(), PICKUP_REQUIRED)
                : null;
        AddressInfoDto dropoff = addressRules.requireArea(request.getDropoff(), post.getDropoffSubdistrictCode(),
                DROPOFF_REQUIRED);
        LocalDate date = request.getDeliveryDate();
        if (date == null) {
            throw new IllegalArgumentException(DATE_REQUIRED);
        }
        LocalDate today = now.toLocalDate();
        if (date.isBefore(today) || date.isAfter(today.plusDays(CustomerPostOptions.MAX_DAYS_AHEAD))) {
            throw new IllegalArgumentException(DATE_RANGE);
        }
        String time = option(request.getTimeWindow(), CustomerPostOptions.TIME_ANY,
                CustomerPostOptions.POST_TIME_WINDOWS, TIME_INVALID);
        java.time.LocalTime exactTime = null;
        if (CustomerPostOptions.TIME_EXACT.equals(time)) {
            exactTime = request.getDeliveryTime();
            if (exactTime == null) {
                throw new IllegalArgumentException(TIME_REQUIRED);
            }
            if (date.equals(today) && exactTime.isBefore(now.toLocalTime().withSecond(0).withNano(0))) {
                throw new IllegalArgumentException(TIME_PASSED);
            }
        }
        String phone = ProfileService.normalizePhone(request.getContactPhone());
        if (phone == null) {
            throw new IllegalArgumentException(PHONE_REQUIRED);
        }
        Integer budget = request.getBudget();
        if (budget != null && (budget <= 0 || budget > MAX_BUDGET)) {
            throw new IllegalArgumentException(BUDGET_INVALID);
        }

        post.setItemText(item);
        post.setVehicleSize(vehicle);
        post.setPickupLabel(hasPickup ? CustomerAddressRules.blankToNull(p.getLabel()) : null);
        post.setPickupAddressLine(hasPickup ? CustomerAddressRules.blankToNull(p.getAddressLine()) : null);
        post.setPickupSubdistrictCode(hasPickup ? pickup.getSubdistrictCode() : null);
        post.setPickupDistrictCode(hasPickup ? pickup.getDistrictCode() : null);
        post.setPickupProvinceCode(hasPickup ? pickup.getProvinceCode() : null);
        post.setPickupMapLink(hasPickup ? CustomerAddressRules.mapLink(p) : null);
        CustomerAddressDto d = request.getDropoff();
        post.setDropoffLabel(CustomerAddressRules.blankToNull(d.getLabel()));
        post.setDropoffAddressLine(CustomerAddressRules.blankToNull(d.getAddressLine()));
        post.setDropoffSubdistrictCode(dropoff.getSubdistrictCode());
        post.setDropoffDistrictCode(dropoff.getDistrictCode());
        post.setDropoffProvinceCode(dropoff.getProvinceCode());
        post.setDropoffMapLink(CustomerAddressRules.mapLink(d));
        post.setReceiverName(CustomerAddressRules.blankToNull(request.getReceiverName()));
        post.setReceiverPhone(ProfileService.normalizePhone(request.getReceiverPhone()));
        post.setDeliveryDate(date);
        post.setTimeWindow(time);
        post.setDeliveryTime(exactTime);
        post.setContactPhone(phone);
        post.setBudget(budget);
        post.setNote(CustomerAddressRules.blankToNull(request.getNote()));
    }

    /** Saved places picked in the post become "used now"; the phone goes to the profile when asked and empty. */
    private void afterSave(User me, CustomerPostRequest request, LocalDateTime now) {
        Stream.of(request.getPickup(), request.getDropoff())
                .filter(Objects::nonNull)
                .map(CustomerAddressDto::getPlaceId)
                .filter(Objects::nonNull)
                .distinct()
                .forEach(placeId -> customerPlaceRepository.findMine(placeId, me.getUserId()).ifPresent(place -> {
                    place.setLastUsedAt(now);
                    customerPlaceRepository.save(place);
                }));
        if (request.isSaveContactPhone() && me.getPhone() == null) {
            me.setPhone(ProfileService.normalizePhone(request.getContactPhone()));
            userRepository.save(me);
        }
    }

    private static String option(String raw, String fallback, java.util.Set<String> allowed, String message) {
        String value = raw == null || raw.isBlank() ? fallback : raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(value)) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    // ---- mapping ----

    private List<CustomerPostResponse> toResponses(List<CustomerPost> posts) {
        Map<String, AddressInfoDto> areas = addressRules.areasOf(posts.stream()
                .flatMap(p -> Stream.of(p.getPickupSubdistrictCode(), p.getDropoffSubdistrictCode())));
        Map<Long, Long> commentCounts = commentService.countByPost(posts.stream().map(CustomerPost::getPostId).toList());
        return posts.stream().map(p -> {
            CustomerAddressDto pickup = p.getPickupSubdistrictCode() == null ? null : CustomerAddressDto.builder()
                    .label(p.getPickupLabel()).addressLine(p.getPickupAddressLine())
                    .subdistrictCode(p.getPickupSubdistrictCode()).districtCode(p.getPickupDistrictCode())
                    .provinceCode(p.getPickupProvinceCode()).mapLink(p.getPickupMapLink()).build();
            CustomerAddressDto dropoff = CustomerAddressDto.builder()
                    .label(p.getDropoffLabel()).addressLine(p.getDropoffAddressLine())
                    .subdistrictCode(p.getDropoffSubdistrictCode()).districtCode(p.getDropoffDistrictCode())
                    .provinceCode(p.getDropoffProvinceCode()).mapLink(p.getDropoffMapLink()).build();
            if (pickup != null) {
                CustomerAddressRules.fillNames(pickup, areas);
            }
            CustomerAddressRules.fillNames(dropoff, areas);
            return CustomerPostResponse.builder()
                    .postId(p.getPostId())
                    .postStatus(p.getPostStatus())
                    .itemText(p.getItemText())
                    .vehicleSize(p.getVehicleSize())
                    .pickup(pickup)
                    .dropoff(dropoff)
                    .receiverName(p.getReceiverName())
                    .receiverPhone(p.getReceiverPhone())
                    .deliveryDate(p.getDeliveryDate())
                    .timeWindow(p.getTimeWindow())
                    .deliveryTime(p.getDeliveryTime())
                    .contactPhone(p.getContactPhone())
                    .budget(p.getBudget())
                    .note(p.getNote())
                    .postedAt(p.getPostedAt())
                    .closedAt(p.getClosedAt())
                    .updatedAt(p.getUpdatedAt())
                    .commentCount(commentCounts.getOrDefault(p.getPostId(), 0L))
                    .build();
        }).toList();
    }
}
