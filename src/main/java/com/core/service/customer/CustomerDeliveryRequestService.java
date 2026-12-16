package com.core.service.customer;

import com.core.dto.review.ReviewDtos.MyReview;

import com.core.constant.ProfileFrame;
import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.common.exception.PermissionDeniedException;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.dto.customer.CustomerAddressDto;
import com.core.dto.customer.CustomerDeliveryDtos;
import com.core.dto.customer.CustomerDeliveryDtos.DeliveryRequest;
import com.core.dto.master.AddressInfoDto;
import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerDeliveryRequest.Initiator;
import com.core.entity.CustomerDeliveryRequest.Status;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.entity.Order;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerFavoriteCarrierRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.OrderRepository;
import com.core.service.notification.NotificationPublisher;
import com.core.service.review.ReviewService;
import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.RatingSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Direct requests: a customer asks a favorite owner to deliver a post (customers.md US-CUS-10), the owner accepts
 * (→ order, CustomerPostMatchService) or declines. The customer may withdraw; an unanswered request expires after
 * 24 hours or at 08:00 of the delivery day, so the post shows in the owners' feed (customer-owner-sync/design.md §9).
 * Also maps requests and offers to {@link DeliveryRequest} for every screen.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerDeliveryRequestService {
    static final String REQUEST_NOT_FOUND = "ไม่พบคำขอส่งงาน";
    static final String REQUEST_CLOSED = CustomerPostMatchService.REQUEST_CLOSED;
    static final Duration ANSWER_WITHIN = Duration.ofHours(24);
    static final LocalTime ANSWER_BY_ON_DELIVERY_DAY = LocalTime.of(8, 0);

    private final CustomerAccess access;
    private final CustomerFavoriteCarrierService carrierService;
    private final CustomerFavoriteCarrierRepository favorites;
    private final CustomerDeliveryRequestRepository requests;
    private final CustomerPostRepository posts;
    private final CustomerPostService postService;
    private final CustomerAddressRules addressRules;
    private final UserRepository users;
    private final NotificationPublisher notifications;
    private final ReviewService reviews;
    private final Clock clock;
    private final CustomerPostMatchService matchService;
    private final OrderRepository orders;

    @Transactional(readOnly = true)
    public List<DeliveryRequest> listSent(String username) {
        User customer = access.requireCustomer(username);
        return responses(requests.findByPost_CustomerUserIdAndPost_DeletedAtIsNullAndInitiatedByOrderByRequestIdDesc(
                customer.getUserId(), Initiator.CUSTOMER), true);
    }

    @Transactional(readOnly = true)
    public List<DeliveryRequest> listIncoming(String username) {
        User carrier = requireCarrier(username);
        return responses(requests.findByCarrierUserIdAndPost_DeletedAtIsNullAndInitiatedByOrderByRequestIdDesc(
                carrier.getUserId(), Initiator.CUSTOMER), false);
    }

    @Transactional
    public DeliveryRequest sendExisting(String username, CustomerDeliveryDtos.SendExisting command) {
        User customer = access.requireCustomer(username);
        User carrier = requireFavorite(customer, command.carrierId());
        return send(carrier, lockOwnPost(customer, command.postId()));
    }

    @Transactional
    public DeliveryRequest sendNew(String username, CustomerDeliveryDtos.SendNew command) {
        User customer = access.requireCustomer(username);
        User carrier = requireFavorite(customer, command.carrierId());
        Long postId = postService.create(username, command.post()).getPostId();
        return send(carrier, lockOwnPost(customer, postId));
    }

    /** The owner answers a direct request; accepting makes the order (design §6). */
    @Transactional
    public DeliveryRequest respond(String username, Long requestId, boolean accept) {
        User carrier = requireCarrier(username);
        Long postId = requests.findTargetPostId(requestId, carrier.getUserId())
                .orElseThrow(() -> new NotFoundException(REQUEST_NOT_FOUND));
        // Match the lock order used when sending, editing, cancelling, and expiring posts.
        CustomerPost post = posts.findByIdForUpdate(postId).orElseThrow(() -> new NotFoundException(REQUEST_NOT_FOUND));
        CustomerDeliveryRequest request = requests.findById(requestId)
                .filter(found -> found.getInitiatedBy() == Initiator.CUSTOMER)
                .orElseThrow(() -> new NotFoundException(REQUEST_NOT_FOUND));
        Status wanted = accept ? Status.ACCEPTED : Status.DECLINED;
        if (request.getStatus() == wanted) return response(request, false);
        if (request.getStatus() != Status.PENDING || !CustomerPostMatchService.isOpenForRequests(post, LocalDate.now(clock))) {
            throw new IllegalArgumentException(REQUEST_CLOSED);
        }
        if (accept) {
            matchService.match(post, request, carrier, carrier.getUsername());
        } else {
            LocalDateTime now = LocalDateTime.now(clock);
            request.setStatus(Status.DECLINED);
            request.setRespondedAt(now);
            request.setUpdatedAt(now);
        }
        users.findById(post.getCustomerUserId()).ifPresent(customer -> notify(customer,
                NotificationType.CUSTOMER_DELIVERY_RESPONDED,
                accept ? "เจ้าของรถรับงานแล้ว" : "เจ้าของรถปฏิเสธงาน — โพสขึ้นให้เจ้าของรถคนอื่นเสนอรับงานแล้ว",
                post, requestId));
        return response(request, false);
    }

    /** The customer takes back a waiting direct request — the post shows in the feed again (design §9). */
    @Transactional
    public DeliveryRequest withdraw(String username, Long requestId) {
        User customer = access.requireCustomer(username);
        CustomerDeliveryRequest found = requests.findById(requestId)
                .filter(r -> r.getInitiatedBy() == Initiator.CUSTOMER && customer.getUserId().equals(r.getPost().getCustomerUserId()))
                .orElseThrow(() -> new NotFoundException(REQUEST_NOT_FOUND));
        CustomerPost post = lockOwnPost(customer, found.getPost().getPostId());
        CustomerDeliveryRequest request = requests.findById(requestId).orElseThrow(() -> new NotFoundException(REQUEST_NOT_FOUND));
        if (request.getStatus() == Status.CANCELLED) return response(request, true);
        if (request.getStatus() != Status.PENDING) {
            throw new IllegalArgumentException(REQUEST_CLOSED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        request.setStatus(Status.CANCELLED);
        request.setRespondedAt(now);
        request.setUpdatedAt(now);
        users.findById(request.getCarrierUserId()).ifPresent(carrier -> notify(carrier,
                NotificationType.CUSTOMER_DELIVERY_WITHDRAWN, "ลูกค้าถอนคำขอส่งงาน", post, requestId));
        return response(request, true);
    }

    /**
     * Scheduled hourly: direct requests nobody answered within 24 hours, or by 08:00 of the delivery day, expire and
     * the post shows in the feed (design §9).
     *
     * @return number of requests expired
     */
    @Transactional
    public int expireUnanswered() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate cutoffDay = now.toLocalTime().isBefore(ANSWER_BY_ON_DELIVERY_DAY) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
        List<CustomerDeliveryRequest> due = requests.findDirectDue(now.minus(ANSWER_WITHIN), cutoffDay);
        for (CustomerDeliveryRequest request : due) {
            request.setStatus(Status.EXPIRED);
            request.setRespondedAt(now);
            request.setUpdatedAt(now);
            CustomerPost post = request.getPost();
            if (CustomerPostMatchService.isOpenForRequests(post, now.toLocalDate())) {
                users.findById(post.getCustomerUserId()).ifPresent(customer -> notify(customer,
                        NotificationType.CUSTOMER_DELIVERY_EXPIRED,
                        "เจ้าของรถยังไม่ตอบ — โพสขึ้นให้เจ้าของรถคนอื่นเสนอรับงานแล้ว", post, request.getRequestId()));
            }
        }
        if (!due.isEmpty()) {
            requests.saveAll(due);
            log.info("customer direct requests expired: {}", due.size());
        }
        return due.size();
    }

    private DeliveryRequest send(User carrier, CustomerPost post) {
        if (!CustomerPostMatchService.isOpenForRequests(post, LocalDate.now(clock))) {
            throw new IllegalArgumentException("โพสนี้ส่งคำขอไม่ได้แล้ว");
        }
        Optional<CustomerDeliveryRequest> pending = requests.findByPost_PostIdAndStatusAndInitiatedBy(
                post.getPostId(), Status.PENDING, Initiator.CUSTOMER);
        if (pending.isPresent()) {
            CustomerDeliveryRequest existing = pending.get();
            if (existing.getCarrierUserId().equals(carrier.getUserId())) return response(existing, true);
            throw new IllegalArgumentException("โพสนี้กำลังรอเจ้าของรถอีกคนตอบรับ");
        }
        if (requests.findByPost_PostIdAndCarrierUserIdAndStatusAndInitiatedBy(post.getPostId(), carrier.getUserId(),
                Status.PENDING, Initiator.CARRIER).isPresent()) {
            throw new IllegalArgumentException("เจ้าของรถคนนี้เสนอรับงานโพสนี้อยู่แล้ว — เลือกได้ที่เมนูจัดการ แท็บตอบรับ");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        CustomerDeliveryRequest request = requests.save(CustomerDeliveryRequest.builder()
                .post(post).carrierUserId(carrier.getUserId()).status(Status.PENDING).initiatedBy(Initiator.CUSTOMER)
                .createdAt(now).updatedAt(now).build());
        notify(carrier, NotificationType.CUSTOMER_DELIVERY_REQUESTED, "มีคำขอส่งงานจากลูกค้า", post, request.getRequestId());
        return response(request, true);
    }

    private User requireFavorite(User customer, Integer carrierId) {
        User carrier = carrierService.findCarrier(carrierId);
        if (!favorites.exists(customer.getUserId(), carrierId)) {
            throw new IllegalArgumentException("เลือกเจ้าของรถจากรายการโปรดก่อนส่งงาน");
        }
        return carrier;
    }

    User requireCarrier(String username) {
        return users.findByUsername(username).filter(CustomerFavoriteCarrierService::isActiveCarrier)
                .orElseThrow(() -> new PermissionDeniedException("สำหรับบัญชีเจ้าของรถเท่านั้น"));
    }

    private CustomerPost lockOwnPost(User customer, Long postId) {
        return posts.findMineForUpdate(postId, customer.getUserId())
                .orElseThrow(() -> new NotFoundException(CustomerPostService.POST_NOT_FOUND));
    }

    DeliveryRequest response(CustomerDeliveryRequest request, boolean customerView) {
        return responses(List.of(request), customerView).getFirst();
    }

    /**
     * customerView = the customer's screens (owner's name / stars, every address field, offer message masked) ·
     * otherwise the owner's screens (area only until the owner got the post; customer's details once accepted).
     */
    List<DeliveryRequest> responses(List<CustomerDeliveryRequest> list, boolean customerView) {
        if (list.isEmpty()) return List.of();
        LocalDate today = LocalDate.now(clock);
        Map<String, AddressInfoDto> areas = addressRules.areasOf(list.stream().map(CustomerDeliveryRequest::getPost)
                .flatMap(post -> Stream.of(post.getPickupSubdistrictCode(), post.getDropoffSubdistrictCode())));
        List<Integer> ids = list.stream().map(request -> customerView ? request.getCarrierUserId() : request.getPost().getCustomerUserId())
                .distinct().toList();
        Map<Integer, User> byId = users.findAllById(ids).stream().filter(user -> user.getDeletedAt() == null)
                .collect(Collectors.toMap(User::getUserId, Function.identity()));
        Map<Integer, RatingSummary> ratings = customerView && !byId.isEmpty()
                ? reviews.summaries(byId.keySet(), ReviewOptions.ROLE_OWNER) : Map.of();
        List<Long> orderIds = customerView ? List.of()
                : list.stream().map(CustomerDeliveryRequest::getOrderId).filter(Objects::nonNull).distinct().toList();
        Map<Long, String> orderCodes = orderIds.isEmpty() ? Map.of() : orders.findAllById(orderIds).stream()
                .collect(Collectors.toMap(Order::getOrderId, Order::getOrderCode));
        // owner's view: their own review of each customer they delivered for (one owner per list)
        Map<Long, MyReview> myCustomerReviews = Map.of();
        if (!customerView) {
            Integer carrierId = list.getFirst().getCarrierUserId();
            List<Long> deliveredPostIds = list.stream().map(CustomerDeliveryRequest::getPost)
                    .filter(post -> carrierId.equals(post.getAcceptedByUserId()))
                    .filter(post -> CustomerPostStatus.COMPLETED.equals(post.getPostStatus()))
                    .map(CustomerPost::getPostId).distinct().toList();
            myCustomerReviews = deliveredPostIds.isEmpty() ? Map.of()
                    : reviews.mine(ReviewOptions.SUBJECT_CUSTOMER_POST, deliveredPostIds, carrierId);
        }
        Map<Long, MyReview> customerReviews = myCustomerReviews;
        return list.stream().map(request -> toResponse(request, customerView, today, areas, byId, ratings, orderCodes,
                customerReviews)).toList();
    }

    private DeliveryRequest toResponse(CustomerDeliveryRequest request, boolean customerView, LocalDate today,
                                       Map<String, AddressInfoDto> areas, Map<Integer, User> byId,
                                       Map<Integer, RatingSummary> ratings, Map<Long, String> orderCodes,
                                       Map<Long, MyReview> customerReviews) {
        CustomerPost post = request.getPost();
        boolean fullAddress = customerView || request.getStatus() == Status.ACCEPTED;
        User carrier = customerView ? byId.get(request.getCarrierUserId()) : null;
        User customer = !customerView && fullAddress ? byId.get(post.getCustomerUserId()) : null;
        String status = request.getStatus().name();
        if (request.getStatus() == Status.PENDING && !CustomerPostMatchService.isOpenForRequests(post, today)) {
            status = CustomerPostStatus.CANCELLED.equals(post.getPostStatus()) ? "CANCELLED" : "EXPIRED";
        }
        boolean offer = request.getInitiatedBy() == Initiator.CARRIER;
        // owner's view of a request that gave them the post
        boolean mine = !customerView && request.getStatus() == Status.ACCEPTED
                && request.getCarrierUserId().equals(post.getAcceptedByUserId());
        String message = offer && customerView ? ContactMask.mask(request.getMessage()) : request.getMessage();
        return new DeliveryRequest(request.getRequestId(), post.getPostId(), request.getCarrierUserId(),
                carrier == null ? null : CustomerPostCommentService.displayName(carrier), carrier == null ? null : carrier.getPictureUrl(),
                carrier == null ? null : ProfileFrame.of(carrier.getFinishedJobCount()),
                status, post.getItemText(), post.getVehicleSize(), post.getDeliveryDate(), post.getTimeWindow(), post.getDeliveryTime(),
                post.getBudget(),
                address(post.getPickupSubdistrictCode(), post.getPickupLabel(), post.getPickupAddressLine(), post.getPickupMapLink(), fullAddress, areas),
                address(post.getDropoffSubdistrictCode(), post.getDropoffLabel(), post.getDropoffAddressLine(), post.getDropoffMapLink(), fullAddress, areas),
                customer == null ? null : CustomerPostCommentService.displayName(customer),
                fullAddress ? post.getContactPhone() : null, fullAddress ? post.getReceiverName() : null,
                fullAddress ? post.getReceiverPhone() : null,
                fullAddress ? post.getNote() : ContactMask.mask(post.getNote()),
                request.getCreatedAt(), request.getRespondedAt(), carrier == null ? null : ratings.get(carrier.getUserId()),
                request.getInitiatedBy().name(), request.getOfferPrice(), message, post.getItemCategory(),
                customerView ? null : request.getOrderId(),
                request.getOrderId() == null ? null : orderCodes.get(request.getOrderId()),
                mine ? post.getPostStatus() : null,
                mine ? customerReviews.get(post.getPostId()) : null,
                mine && customer != null ? CustomerReviewService.reviewDeadline(post) : null);
    }

    static CustomerAddressDto address(String code, String label, String line, String mapLink, boolean full,
                                      Map<String, AddressInfoDto> areas) {
        if (code == null) return null;
        CustomerAddressDto dto = CustomerAddressDto.builder().subdistrictCode(code)
                .label(full ? label : null).addressLine(full ? line : null).mapLink(full ? mapLink : null).build();
        CustomerAddressRules.fillNames(dto, areas);
        return dto;
    }

    private void notify(User recipient, String type, String title, CustomerPost post, Long requestId) {
        notifications.publish(Notification.builder().recipientUsername(recipient.getUsername())
                .notificationType(type).title(title).message("โพส “" + post.getItemText() + "”")
                .postId(post.getPostId()).targetDate(post.getDeliveryDate()).dedupeKey(type + ":" + requestId).build());
    }
}
