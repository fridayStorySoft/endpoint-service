package com.core.service.customer;

import com.core.repository.DeliveryRoutingRepository;
import com.core.repository.UserReportRepository;

import com.core.constant.ProfileFrame;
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
import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerDeliveryRequest.Status;
import com.core.constant.OrderStatus;
import com.core.entity.Order;
import com.core.repository.OrderRepository;
import com.core.service.JobService;
import com.core.service.OrderService;
import com.core.entity.Notification;
import com.core.repository.CustomerPlaceRepository;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerPostRepository;
import com.core.service.notification.NotificationPublisher;
import com.core.service.profile.ProfileService;
import com.core.service.profile.ProfileService.CarrierDetails;
import com.core.service.review.ReviewService;
import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.MyReview;
import com.core.dto.review.ReviewDtos.RatingSummary;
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
import java.util.Set;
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
    static final String CATEGORY_INVALID = "ประเภทสินค้าไม่ถูกต้อง";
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
    static final String CANCEL_PENDING = "ส่งคำขอยกเลิกไปแล้ว — รอเจ้าของรถอนุมัติ";
    static final int MAX_BUDGET = 1_000_000;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("th-TH"));

    private final CustomerAccess customerAccess;
    private final CustomerAddressRules addressRules;
    private final CustomerPostRepository customerPostRepository;
    private final CustomerDeliveryRequestRepository deliveryRequests;
    private final CustomerPostCommentService commentService;
    private final CustomerPlaceRepository customerPlaceRepository;
    private final UserRepository userRepository;
    private final ProfileService profileService;
    private final NotificationPublisher notificationPublisher;
    private final ReviewService reviewService;
    private final Clock clock;
    // after a post got its owner: cancel through the order / job (customer-owner-sync/design.md §8)
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final JobService jobService;
    // flow-gap fixes 2026-12-12: "นัดส่ง" from the job · an open delivery-problem report
    private final DeliveryRoutingRepository deliveryRoutingRepository;
    private final UserReportRepository reportRepository;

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
        closeWaitingRequests(post, now);
        afterSave(me, request, now);
        return toResponses(List.of(post)).get(0);
    }

    /**
     * OPEN → CANCELLED. No reason is asked (design.md Q17). After a post got its owner (customer-owner-sync §8):
     * order not on the road (NEW / PENDING / ASSIGNED) → cancelled now, the owner is told · on the road (IN_TRANSIT)
     * → a cancel request the owner approves / rejects (post stays IN_PROGRESS, {@code cancelRequested}).
     */
    @Transactional
    public CustomerPostResponse cancel(String username, Long postId) {
        User me = customerAccess.requireCustomer(username);
        CustomerPost post = customerPostRepository.findMineForUpdate(postId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(POST_NOT_FOUND));
        if ((CustomerPostStatus.ACCEPTED.equals(post.getPostStatus()) || CustomerPostStatus.IN_PROGRESS.equals(post.getPostStatus()))
                && post.getOrderId() != null) {
            cancelMatched(me, post);
            return toResponses(List.of(post)).get(0);
        }
        if (!CustomerPostStatus.OPEN.equals(post.getPostStatus()) && !CustomerPostStatus.ACCEPTED.equals(post.getPostStatus())) {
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

    private void cancelMatched(User me, CustomerPost post) {
        if (post.getCancelRequestedAt() != null) {
            throw new IllegalArgumentException(CANCEL_PENDING);
        }
        Order order = orderRepository.findById(post.getOrderId()).orElseThrow(() -> new IllegalArgumentException(CANNOT_CANCEL));
        User owner = userRepository.findById(post.getAcceptedByUserId()).orElse(null);
        String ownerUsername = owner != null ? owner.getUsername() : order.getCreatedBy();
        LocalDateTime now = LocalDateTime.now(clock);
        // marks the cancel as the customer's own — the status sync then closes the post as CANCELLED (not back to OPEN)
        post.setCancelRequestedAt(now);
        post.setUpdatedAt(now);
        post.setUpdatedBy(me.getUsername());
        customerPostRepository.save(post);
        String status = order.getOrderStatus() == null ? "" : order.getOrderStatus().toUpperCase(Locale.ROOT);
        switch (status) {
            case OrderStatus.NEW, OrderStatus.PENDING -> {
                orderService.cancelOrder(order.getOrderId(), ownerUsername);
                notifyOwner(owner, NotificationType.CUSTOMER_POST_CANCELLED, "ลูกค้ายกเลิกงาน",
                        "“" + post.getItemText() + "” · ออเดอร์ " + order.getOrderCode() + " ถูกยกเลิกแล้ว", post, null);
            }
            case OrderStatus.ASSIGNED, OrderStatus.IN_TRANSIT -> {
                JobService.CustomerCancelOutcome outcome = jobService.cancelStopForCustomer(order, me.getUsername());
                if (outcome.cancelled()) {
                    notifyOwner(owner, NotificationType.CUSTOMER_POST_CANCELLED, "ลูกค้ายกเลิกงาน",
                            "“" + post.getItemText() + "” · จุดส่งในงาน " + outcome.jobCode() + " ถูกยกเลิกแล้ว", post, outcome.jobId());
                } else {
                    notifyOwner(owner, NotificationType.STOP_CANCEL_REQUESTED, "ลูกค้าขอยกเลิก รออนุมัติ",
                            "“" + post.getItemText() + "” · งาน " + outcome.jobCode() + " — อนุมัติหรือไม่อนุมัติในหน้างาน",
                            post, outcome.jobId());
                }
            }
            default -> throw new IllegalArgumentException(CANNOT_CANCEL);
        }
    }

    /** Edit = new terms: the waiting direct request and every waiting offer close; owners with an offer are told. */
    private void closeWaitingRequests(CustomerPost post, LocalDateTime now) {
        for (CustomerDeliveryRequest pending : deliveryRequests.findAllByPost_PostIdAndStatus(post.getPostId(), Status.PENDING)) {
            pending.setStatus(Status.CANCELLED);
            pending.setRespondedAt(now);
            pending.setUpdatedAt(now);
            if (pending.getInitiatedBy() == CustomerDeliveryRequest.Initiator.CARRIER) {
                userRepository.findById(pending.getCarrierUserId()).ifPresent(carrier -> notificationPublisher.publish(
                        Notification.builder().recipientUsername(carrier.getUsername())
                                .notificationType(NotificationType.POST_OFFER_CLOSED)
                                .title("ลูกค้าแก้โพส — เสนอใหม่ได้")
                                .message("โพส “" + post.getItemText() + "” เปลี่ยนรายละเอียด ข้อเสนอเดิมถูกปิด")
                                .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                                .dedupeKey(NotificationType.POST_OFFER_CLOSED + ":" + pending.getRequestId())
                                .build()));
            }
        }
    }

    private void notifyOwner(User owner, String type, String title, String message, CustomerPost post, Long jobId) {
        if (owner == null) {
            return;
        }
        notificationPublisher.publish(Notification.builder()
                .recipientUsername(owner.getUsername())
                .notificationType(type)
                .title(title)
                .message(message)
                .jobId(jobId)
                .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                .dedupeKey(type + ":post:" + post.getPostId() + ":" + LocalDateTime.now(clock))
                .build());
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
            closeRequestsOfExpired(post, now);
            User owner = owners.get(post.getCustomerUserId());
            if (owner != null) {
                notificationPublisher.publish(Notification.builder()
                        .recipientUsername(owner.getUsername())
                        .notificationType(NotificationType.POST_EXPIRED)
                        .title("โพส “" + post.getItemText() + "” ไม่มีคนรับ")
                        .message("ไม่มีเจ้าของรถรับงานทันวันส่ง " + post.getDeliveryDate().format(DAY)
                                + " — โพสอีกครั้งได้ที่เมนู \"งานของฉัน\"")
                        .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                        .dedupeKey(NotificationType.POST_EXPIRED + ":" + post.getPostId())
                        .build());
            }
        }
        customerPostRepository.saveAll(due);
        log.info("customer posts expired: {}", due.size());
        return due.size();
    }

    /**
     * The post expired: every waiting offer / direct request on it becomes EXPIRED (before, they stayed PENDING in the
     * database and were only shown as expired), and each owner who offered is told.
     */
    private void closeRequestsOfExpired(CustomerPost post, LocalDateTime now) {
        for (CustomerDeliveryRequest pending : deliveryRequests.findAllByPost_PostIdAndStatus(post.getPostId(), Status.PENDING)) {
            pending.setStatus(Status.EXPIRED);
            pending.setRespondedAt(now);
            pending.setUpdatedAt(now);
            userRepository.findById(pending.getCarrierUserId()).ifPresent(carrier -> notificationPublisher.publish(
                    Notification.builder().recipientUsername(carrier.getUsername())
                            .notificationType(NotificationType.POST_OFFER_CLOSED)
                            .title(pending.getInitiatedBy() == CustomerDeliveryRequest.Initiator.CARRIER
                                    ? "โพสที่คุณเสนอรับงานหมดเวลาแล้ว" : "คำขอส่งงานหมดเวลาแล้ว")
                            .message("โพส “" + post.getItemText() + "” เลยวันส่ง " + post.getDeliveryDate().format(DAY)
                                    + " แล้ว ลูกค้ายังไม่เลือกใคร")
                            .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                            .dedupeKey(NotificationType.POST_OFFER_CLOSED + ":" + pending.getRequestId())
                            .build()));
        }
    }

    // ---- rules ----

    /** Checks every field of the request and writes it to the post (district / province from the subdistrict). */
    private void apply(CustomerPost post, CustomerPostRequest request, LocalDateTime now) {
        String item = CustomerAddressRules.blankToNull(request.getItemText());
        if (item == null) {
            throw new IllegalArgumentException(ITEM_REQUIRED);
        }
        String requestedCategory = CustomerAddressRules.blankToNull(request.getItemCategory());
        String category = requestedCategory == null ? null
                : option(requestedCategory, null, CustomerPostOptions.ITEM_CATEGORIES, CATEGORY_INVALID);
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

        if (category != null) {
            post.setItemCategory(category);
            post.setItemCategoryManual(request.isItemCategoryManual());
        } else if (!post.isItemCategoryManual() && !item.equals(post.getItemText())) {
            post.setItemCategory(null);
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

    private static Integer carrierIdOf(CustomerPost post) {
        return switch (post.getPostStatus()) {
            case CustomerPostStatus.ACCEPTED, CustomerPostStatus.IN_PROGRESS, CustomerPostStatus.COMPLETED ->
                    post.getAcceptedByUserId();
            default -> null;
        };
    }

    private List<CustomerPostResponse> toResponses(List<CustomerPost> posts) {
        Map<String, AddressInfoDto> areas = addressRules.areasOf(posts.stream()
                .flatMap(p -> Stream.of(p.getPickupSubdistrictCode(), p.getDropoffSubdistrictCode())));
        Map<Long, Long> commentCounts = commentService.countByPost(posts.stream().map(CustomerPost::getPostId).toList());
        List<Integer> carrierIds = posts.stream().map(CustomerPostService::carrierIdOf)
                .filter(Objects::nonNull).distinct().toList();
        Map<Integer, User> carriers = carrierIds.isEmpty() ? Map.of() : userRepository.findAllById(carrierIds).stream()
                .filter(user -> user.getDeletedAt() == null)
                .collect(Collectors.toMap(User::getUserId, Function.identity()));
        Map<Integer, CarrierDetails> carrierDetails = carriers.isEmpty() ? Map.of() : profileService.carrierDetailsOf(carriers.values());
        List<Long> openIds = posts.stream().filter(post -> CustomerPostStatus.OPEN.equals(post.getPostStatus()))
                .map(CustomerPost::getPostId).filter(Objects::nonNull).toList();
        Set<Long> pendingPosts = openIds.isEmpty() ? Set.of()
                : Set.copyOf(deliveryRequests.findPostIdsByStatus(openIds, Status.PENDING, CustomerDeliveryRequest.Initiator.CUSTOMER));
        Map<Long, Long> offerCounts = openIds.isEmpty() ? Map.of() : deliveryRequests.countPendingOffers(openIds).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> (Long) row[1]));
        Map<Integer, RatingSummary> carrierRatings = carriers.isEmpty() ? Map.of()
                : reviewService.summaries(carriers.keySet(), ReviewOptions.ROLE_OWNER);
        List<Long> reviewable = posts.stream().filter(post -> CustomerReviewService.reviewDeadline(post) != null)
                .map(CustomerPost::getPostId).filter(Objects::nonNull).toList();
        Map<Long, MyReview> myReviews = reviewable.isEmpty() ? Map.of() : reviewService.mine(ReviewOptions.SUBJECT_CUSTOMER_POST,
                reviewable, posts.get(0).getCustomerUserId());
        List<Long> liveOrderIds = posts.stream()
                .filter(post -> CustomerPostStatus.ACCEPTED.equals(post.getPostStatus())
                        || CustomerPostStatus.IN_PROGRESS.equals(post.getPostStatus()))
                .map(CustomerPost::getOrderId).filter(Objects::nonNull).toList();
        Map<Long, LocalDate> jobDates = new java.util.HashMap<>();
        if (!liveOrderIds.isEmpty()) {
            for (Object[] row : deliveryRoutingRepository.findOpenJobDates(liveOrderIds)) {
                if (row[1] != null) {
                    jobDates.put((Long) row[0], ((LocalDateTime) row[1]).toLocalDate());
                }
            }
        }
        Set<Long> reported = reviewable.isEmpty() ? Set.of() : Set.copyOf(reportRepository.findOpenTargets(
                com.core.constant.ReportOptions.TYPE_DELIVERY, posts.get(0).getCustomerUserId(), reviewable));
        return posts.stream().map(p -> {
            Integer carrierId = carrierIdOf(p);
            User carrier = carrierId == null ? null : carriers.get(carrierId);
            CarrierDetails details = carrierId == null ? null : carrierDetails.get(carrierId);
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
                    .scheduledDate(p.getOrderId() == null ? null : jobDates.get(p.getOrderId()))
                    .problemReported(reported.contains(p.getPostId()))
                    .postStatus(p.getPostStatus())
                    .itemText(p.getItemText())
                    .itemCategory(p.getItemCategory())
                    .itemCategoryManual(p.isItemCategoryManual())
                    .vehicleSize(p.getVehicleSize())
                    .carrierName(carrier == null ? null : CustomerPostCommentService.displayName(carrier))
                    .carrierUserId(carrier == null ? null : carrier.getUserId())
                    .carrierPictureUrl(carrier == null ? null : carrier.getPictureUrl())
                    .carrierFrameLevel(carrier == null ? null : ProfileFrame.of(carrier.getFinishedJobCount()))
                    .carrierPhone(carrier == null ? null : carrier.getPhone())
                    .carrierAddress(details == null ? null : details.addressText())
                    .carrierVehiclePlate(details == null ? null : details.vehiclePlate())
                    .carrierRating(carrier == null ? null : carrierRatings.get(carrier.getUserId()))
                    .review(p.getPostId() == null ? null : myReviews.get(p.getPostId()))
                    .reviewDeadline(carrier == null ? null : CustomerReviewService.reviewDeadline(p))
                    .directRequestPending(p.getPostId() != null && pendingPosts.contains(p.getPostId()))
                    .offerCount(p.getPostId() == null ? 0 : offerCounts.getOrDefault(p.getPostId(), 0L))
                    .cancelRequested(p.getCancelRequestedAt() != null)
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
