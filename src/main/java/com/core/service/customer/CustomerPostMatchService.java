package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.core.constant.CustomerPostOptions;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.dto.OrderRequest;
import com.core.dto.OrderResponse;
import com.core.dto.master.AddressInfoDto;
import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerDeliveryRequest.Initiator;
import com.core.entity.CustomerDeliveryRequest.Status;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.service.OrderService;
import com.core.service.notification.NotificationPublisher;
import com.core.service.clients.MasterDataService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A post gets its owner (customer-owner-sync/design.md §6) — from an owner accepting a direct request, or the customer
 * choosing an offer. One transaction: the request → ACCEPTED, every other waiting request / offer of the post → CLOSED,
 * the post → ACCEPTED, and an order "โพสในแอป" is made for the owner and linked to the post.
 * The caller has locked the post (lock order: post, then requests).
 */
@Service
@RequiredArgsConstructor
public class CustomerPostMatchService {

    static final String REQUEST_CLOSED = "คำขอนี้ปิดแล้ว";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("th-TH"));
    private static final Map<String, String> TIME_LABELS = Map.of(
            "MORNING", "เช้า 06:00–12:00", "AFTERNOON", "บ่าย 12:00–17:00", "EVENING", "เย็น 17:00–20:00", "ANY", "ได้ทั้งวัน");
    private static final Map<String, String> VEHICLE_LABELS = Map.of(
            "MOTORCYCLE", "มอเตอร์ไซค์", "PICKUP", "กระบะ", "TRUCK", "รถบรรทุก", "ANY", "รถอะไรก็ได้");

    private final CustomerDeliveryRequestRepository requests;
    private final OrderService orderService;
    private final MasterDataService masterDataService;
    private final UserRepository users;
    private final NotificationPublisher notifications;
    private final Clock clock;

    /** Post still takes requests / offers: OPEN and its delivery day is not over. */
    public static boolean isOpenForRequests(CustomerPost post, LocalDate today) {
        return CustomerPostStatus.OPEN.equals(post.getPostStatus()) && !post.getDeliveryDate().isBefore(today);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OrderResponse match(CustomerPost post, CustomerDeliveryRequest chosen, User carrier, String actor) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (chosen.getStatus() != Status.PENDING || !isOpenForRequests(post, now.toLocalDate())
                || !CustomerFavoriteCarrierService.isActiveCarrier(carrier)) {
            throw new IllegalArgumentException(REQUEST_CLOSED);
        }
        chosen.setStatus(Status.ACCEPTED);
        chosen.setRespondedAt(now);
        chosen.setUpdatedAt(now);
        for (CustomerDeliveryRequest other : requests.findAllByPost_PostIdAndStatus(post.getPostId(), Status.PENDING)) {
            if (other.getRequestId().equals(chosen.getRequestId())) {
                continue;
            }
            other.setStatus(Status.CLOSED);
            other.setRespondedAt(now);
            other.setUpdatedAt(now);
            users.findById(other.getCarrierUserId()).ifPresent(owner -> publish(owner, NotificationType.POST_OFFER_CLOSED,
                    "ลูกค้าเลือกเจ้าของรถคนอื่นแล้ว", "โพส “" + post.getItemText() + "” มีคนรับแล้ว", post, other.getRequestId()));
        }
        post.setPostStatus(CustomerPostStatus.ACCEPTED);
        post.setAcceptedByUserId(carrier.getUserId());
        post.setAcceptedAt(now);
        post.setCancelRequestedAt(null);
        post.setUpdatedAt(now);
        post.setUpdatedBy(actor);

        User customer = users.findById(post.getCustomerUserId()).orElseThrow(() -> new IllegalArgumentException(REQUEST_CLOSED));
        Integer price = chosen.getOfferPrice() != null ? chosen.getOfferPrice() : post.getBudget();
        OrderResponse order = orderService.createOrderFromCustomerPost(orderRequest(post, customer, price), carrier.getUsername());
        post.setOrderId(order.getOrderId());
        chosen.setOrderId(order.getOrderId());
        if (chosen.getInitiatedBy() == Initiator.CARRIER) {
            publish(carrier, NotificationType.POST_OFFER_ACCEPTED, "ลูกค้าเลือกคุณแล้ว",
                    "“" + post.getItemText() + "” ส่ง " + post.getDeliveryDate().format(DAY) + " · สร้างออเดอร์ "
                            + order.getOrderCode() + " ให้แล้ว — จัดเข้างานได้เลย", post, chosen.getRequestId());
        }
        return order;
    }

    /** The order of a post (design §6 table): drop-off = address · pickup / time / vehicle in detail · poster in remark. */
    private OrderRequest orderRequest(CustomerPost post, User customer, Integer price) {
        String poster = CustomerPostCommentService.displayName(customer);
        boolean hasReceiver = post.getReceiverName() != null || post.getReceiverPhone() != null;
        AddressInfoDto dropoffArea = masterDataService.findBySubdistrict(post.getDropoffSubdistrictCode()).orElse(null);

        List<String> detail = new ArrayList<>();
        if (post.getPickupSubdistrictCode() != null) {
            AddressInfoDto pickupArea = masterDataService.findBySubdistrict(post.getPickupSubdistrictCode()).orElse(null);
            detail.add("รับของที่: " + join(post.getPickupLabel(), post.getPickupAddressLine(), areaText(pickupArea))
                    + (post.getPickupMapLink() == null ? "" : " · แผนที่ " + post.getPickupMapLink()));
        } else {
            detail.add("รับของที่: ไม่ระบุ (คุยกับลูกค้า)");
        }
        detail.add("เวลา: " + post.getDeliveryDate().format(DAY) + " " + timeText(post));
        detail.add("รถ: " + VEHICLE_LABELS.getOrDefault(post.getVehicleSize(), post.getVehicleSize()));

        List<String> remark = new ArrayList<>();
        remark.add("จากโพสลูกค้า #" + post.getPostId() + " · ผู้โพส: " + poster + " " + post.getContactPhone());
        if (post.getNote() != null) {
            remark.add("หมายเหตุลูกค้า: " + post.getNote());
        }

        return OrderRequest.builder()
                .customer(OrderRequest.CustomerInfo.builder()
                        .name(hasReceiver && post.getReceiverName() != null ? post.getReceiverName() : poster)
                        .phone(hasReceiver && post.getReceiverPhone() != null ? post.getReceiverPhone() : post.getContactPhone())
                        .build())
                .address(OrderRequest.AddressInfo.builder()
                        .addressLine(join(post.getDropoffLabel(), post.getDropoffAddressLine()))
                        .subdistrictCode(post.getDropoffSubdistrictCode())
                        .districtCode(post.getDropoffDistrictCode())
                        .provinceCode(post.getDropoffProvinceCode())
                        .zipCode(dropoffArea == null ? null : dropoffArea.getZipCode())
                        .mapLink(post.getDropoffMapLink())
                        .build())
                .commodity(truncate(post.getItemText(), 255))
                .price(price == null ? null : BigDecimal.valueOf(price))
                .appointmentDate(post.getDeliveryDate())
                .detail(String.join("\n", detail))
                .remark(String.join("\n", remark))
                .build();
    }

    private static String timeText(CustomerPost post) {
        if (CustomerPostOptions.TIME_EXACT.equals(post.getTimeWindow()) && post.getDeliveryTime() != null) {
            return "เวลา " + post.getDeliveryTime().toString().substring(0, 5);
        }
        return TIME_LABELS.getOrDefault(post.getTimeWindow(), post.getTimeWindow());
    }

    private static String areaText(AddressInfoDto area) {
        if (area == null) {
            return null;
        }
        return join(prefixed("ต.", area.getSubdistrictName()), prefixed("อ.", area.getDistrictName()),
                prefixed("จ.", area.getProvinceName()));
    }

    private static String prefixed(String prefix, String name) {
        return name == null || name.isBlank() ? null : prefix + name;
    }

    private static String join(String... parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                if (!text.isEmpty()) {
                    text.append(' ');
                }
                text.append(part.trim());
            }
        }
        return text.isEmpty() ? null : text.toString();
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    void publish(User recipient, String type, String title, String message, CustomerPost post, Long requestId) {
        notifications.publish(Notification.builder().recipientUsername(recipient.getUsername())
                .notificationType(type).title(title).message(message)
                .postId(post.getPostId()).targetDate(post.getDeliveryDate()).dedupeKey(type + ":" + requestId).build());
    }
}
