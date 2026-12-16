package com.core.service;

import com.core.constant.OrderStatus;
import com.core.dto.CustomerSuggestionResponse;
import com.core.dto.GeoPreviewRequest;
import com.core.dto.GeoPreviewResponse;
import com.core.dto.OrderRequest;
import com.core.dto.OrderResponse;
import com.core.entity.Customer;
import com.core.entity.DeliveryRouting;
import com.core.entity.OrderAddress;
import com.core.entity.Order;
import com.core.repository.DeliveryRoutingRepository;
import com.core.repository.OrderAddressRepository;
import com.core.repository.CustomerRepository;
import com.core.repository.OrderRepository;
import com.core.service.clients.MasterDataService;
import com.core.dto.master.AddressInfoDto;
import lombok.RequiredArgsConstructor;
import com.core.repository.CustomerPostRepository;
import com.core.service.customer.CustomerPostOrderSync;
import com.master.repository.ConfigurationRepository;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Set<String> COMPLETABLE_STATUSES = Set.of(OrderStatus.NEW, OrderStatus.PENDING);
    // order ที่ไม่ได้อยู่ในงานที่ยังเปิด — ยกเลิกได้
    private static final Set<String> CANCELLABLE_STATUSES = Set.of(OrderStatus.NEW, OrderStatus.PENDING);

    private final OrderRepository orderRepository;
    private final CustomerRepository customerRepository;
    private final OrderAddressRepository orderAddressRepository;
    private final DeliveryRoutingRepository deliveryRoutingRepository;
    private final MasterDataService masterDataService;
    private final Clock clock;
    private final AreaSelectionGuard areaSelectionGuard;
    private final OrderGeoLocator orderGeoLocator;
    // orders made from a customer post (customer-owner-sync/design.md §6, §10)
    private final CustomerPostOrderSync customerPostOrderSync;
    private final CustomerPostRepository customerPostRepository;
    private final ConfigurationRepository configurationRepository;

    /** Order channel of orders made from a customer post — not offered in the order form. */
    public static final String APP_POST_PLATFORM = "APP_POST";
    static final String POST_ORDER_NO_DELETE = "ออเดอร์นี้มาจากโพสลูกค้า — ลบไม่ได้ ใช้ยกเลิกแทน";
    static final String POST_ORDER_ADDRESS_LOCKED = "ที่อยู่ส่งของออเดอร์จากโพสลูกค้าแก้ไม่ได้";
    static final String APP_POST_NOT_SELECTABLE = "ช่องทาง \"โพสในแอป\" ใช้กับออเดอร์จากโพสลูกค้าเท่านั้น";

    @Transactional
    public OrderResponse createOrder(OrderRequest request, String username) {
        Long appPost = appPostPlatformId();
        if (appPost != null && appPost.equals(request.getPlatformId())) {
            throw new IllegalArgumentException(APP_POST_NOT_SELECTABLE);
        }
        return doCreateOrder(request, username);
    }

    /**
     * The order an owner gets when matched with a customer post (customer-owner-sync/design.md §6) — channel "โพสในแอป".
     * The caller links the post to the returned order.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public OrderResponse createOrderFromCustomerPost(OrderRequest request, String ownerUsername) {
        request.setPlatformId(appPostPlatformId());
        if (request.getPlatformId() == null) {
            throw new IllegalStateException("configuration APP_POST is missing — run db/alter-add-customer-post-feed.sql");
        }
        return doCreateOrder(request, ownerUsername);
    }

    /** Order id → post id for orders made from a customer post (others left out). */
    @Transactional(readOnly = true)
    public Map<Long, Long> customerPostIds(java.util.Collection<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Map.of();
        }
        return customerPostRepository.findPostIdsByOrderIds(orderIds).stream()
                .collect(java.util.stream.Collectors.toMap(row -> (Long) row[0], row -> (Long) row[1], (a, b) -> a));
    }

    private Long appPostPlatformId() {
        return configurationRepository.findByCode(APP_POST_PLATFORM).map(c -> c.getConfigId()).orElse(null);
    }

    private OrderResponse doCreateOrder(OrderRequest request, String username) {
        // ออเดอร์ใหม่ (รวมคัดลอก) เลือกพื้นที่ที่ผู้ดูแลระบบปิดไว้ไม่ได้ (admin.md US-ADM-06)
        areaSelectionGuard.requireSelectable(areaOf(request), AreaSelectionGuard.AreaCodes.NONE);
        Customer customer = createCustomer(request.getCustomer(), username);
        OrderAddress address = createAddress(request, username);

        String orderCode = generateOrderCode();

        Order order = Order.builder()
                .orderCode(orderCode)
                .customer(customer)
                .platformId(request.getPlatformId())
                .address(address)
                .commodity(request.getCommodity())
                .size(request.getSize())
                .price(request.getPrice())
                .weight(request.getWeight())
                .width(request.getWidth())
                .height(request.getHeight())
                .sequenceNo(request.getSequenceNo() != null ? request.getSequenceNo() : 1)
                .detail(request.getDetail())
                .remark(request.getRemark())
                .appointmentDate(request.getAppointmentDate())
                // orderStatus ไม่รับจาก request — order ใหม่เริ่มที่ NEW เสมอ
                .orderStatus(OrderStatus.NEW)
                .createdBy(username)
                .build();

        Order savedOrder = orderRepository.save(order);
        return mapToResponse(savedOrder);
    }

    @Transactional
    public OrderResponse updateOrder(Long orderId, OrderRequest request, String username) {
        log.info("Update Order : {}",request);

        Order order = findOwnedOrder(orderId, username);

        String currentStatus = order.getOrderStatus();
        if (OrderStatus.COMPLETED.equals(currentStatus) || OrderStatus.CANCELLED.equals(currentStatus)
                || OrderStatus.FAILED.equals(currentStatus)) {
            throw new IllegalArgumentException(
                    "Order " + orderId + " has status " + currentStatus + " and cannot be edited");
        }
        // ASSIGNED / IN_TRANSIT อยู่ในงานที่ยังเปิด ห้ามแก้ที่อยู่เพราะกระทบการคำนวณระยะทางของ job
        // PENDING แก้ได้ — งานที่ข้ามไว้ปิดไปแล้ว และต้องแก้ที่อยู่ผิดก่อนจัดเข้างานรอบถัดไป
        boolean locationLocked = OrderStatus.IN_TRANSIT.equals(currentStatus) || OrderStatus.ASSIGNED.equals(currentStatus);
        boolean fromPost = customerPostRepository.existsByOrderIdAndDeletedAtIsNull(orderId);
        if (fromPost && addressChanged(order.getAddress(), request.getAddress())) {
            throw new IllegalArgumentException(POST_ORDER_ADDRESS_LOCKED);
        }
        if (!fromPost) {
            Long appPost = appPostPlatformId();
            if (appPost != null && appPost.equals(request.getPlatformId()) && !appPost.equals(order.getPlatformId())) {
                throw new IllegalArgumentException(APP_POST_NOT_SELECTABLE);
            }
        }

        // Update customer
        Customer customer = order.getCustomer();
        customer.setTitleId(request.getCustomer().getTitleId());
        customer.setFirstName(request.getCustomer().getFirstName());
        customer.setLastName(request.getCustomer().getLastName());
        customer.setName(request.getCustomer().getName());
        customer.setPhone(request.getCustomer().getPhone());
        customer.setEmail(request.getCustomer().getEmail());
        customer.setNotes(request.getCustomer().getNotes());
        customer.setUpdatedBy(username);
        customerRepository.save(customer);

        // Update address
        OrderAddress address = order.getAddress();
        String locationBefore = geoInputs(address);
        if (!locationLocked) {
            // พื้นที่เดิมที่ถูกปิดไปแล้วเก็บไว้ได้ — เปลี่ยนเป็นพื้นที่ที่ปิดอยู่ไม่ได้ (admin.md US-ADM-06)
            areaSelectionGuard.requireSelectable(areaOf(request), new AreaSelectionGuard.AreaCodes(
                    address.getProvinceCode(), address.getDistrictCode(), address.getSubdistrictCode()));
        }
        address.setAddressLine(request.getAddress().getAddressLine());
        if (!locationLocked) {
            address.setSubdistrictCode(request.getAddress().getSubdistrictCode());
            address.setDistrictCode(request.getAddress().getDistrictCode());
            address.setProvinceCode(request.getAddress().getProvinceCode());
            address.setZipCode(request.getAddress().getZipCode());
        } else if (!Objects.equals(address.getSubdistrictCode(), request.getAddress().getSubdistrictCode())) {
            // ไม่ throw เพราะ webapp ส่งรหัสที่อยู่เดิมกลับมาทุกครั้ง (อาจต่างรูปแบบเล็กน้อย) — แค่ไม่บันทึก
            log.warn("Order {} is {}: ignoring location change {} -> {}", orderId, currentStatus,
                    address.getSubdistrictCode(), request.getAddress().getSubdistrictCode());
        }
        address.setMapLink(request.getAddress().getMapLink());
        // หาพิกัดใหม่เฉพาะตอนที่อยู่ / ตำบล / ลิงก์แผนที่เปลี่ยน — แก้อย่างอื่นไม่ต้องเรียก Google ซ้ำ
        if (!Objects.equals(locationBefore, geoInputs(address))) {
            orderGeoLocator.locate(address, username);
        }
        address.setUpdatedBy(username);
        orderAddressRepository.save(address);

        // Update order
        order.setCommodity(request.getCommodity());
        order.setSize(request.getSize());
        order.setPrice(request.getPrice());
        order.setWeight(request.getWeight());
        order.setWidth(request.getWidth());
        order.setHeight(request.getHeight());
        order.setSequenceNo(request.getSequenceNo() != null ? request.getSequenceNo() : order.getSequenceNo());
        order.setDetail(request.getDetail());
        order.setRemark(request.getRemark());
        // เปลี่ยนวันนัด = ไม่ตรงกับ appointmentRemindedDate แล้ว จึงแจ้งเตือนใหม่ได้เอง (OrderDueReminderService)
        order.setAppointmentDate(request.getAppointmentDate());
        // orderStatus ไม่รับจาก request — เปลี่ยนได้เฉพาะผ่าน complete/cancel และ JobService
        // (ไม่งั้นแก้ order ที่อยู่ใน job จะกลายเป็น NEW ทั้งที่ยังผูกกับ job อยู่)
        order.setUpdatedBy(username);
        if (!fromPost) {
            order.setPlatformId(request.getPlatformId());
        }

        Order savedOrder = orderRepository.save(order);
        return mapToResponse(savedOrder);
    }

    @Transactional
    public OrderResponse completeOrder(Long orderId, String username) {
        Order order = findOwnedOrder(orderId, username);

        // IN_TRANSIT ต้องปิดผ่าน stop ของ job (JobService.completeStop) ไม่งั้น stop ค้างเปิด
        if (!COMPLETABLE_STATUSES.contains(order.getOrderStatus())) {
            throw new IllegalArgumentException(
                    "Order " + orderId + " has status " + order.getOrderStatus() + " and cannot be completed");
        }

        order.setOrderStatus(OrderStatus.COMPLETED);
        order.setDeliveryDate(LocalDateTime.now());
        order.setUpdatedBy(username);

        Order savedOrder = orderRepository.save(order);
        customerPostOrderSync.sync(savedOrder, username);
        return mapToResponse(savedOrder);
    }

    @Transactional
    public OrderResponse cancelOrder(Long orderId, String username) {
        Order order = findOwnedOrder(orderId, username);

        if (!CANCELLABLE_STATUSES.contains(order.getOrderStatus())) {
            throw new IllegalArgumentException(
                    "Order " + orderId + " is already in progress (status: " + order.getOrderStatus()
                            + ") and cannot be cancelled");
        }

        order.setOrderStatus(OrderStatus.CANCELLED);
        order.setUpdatedBy(username);

        Order savedOrder = orderRepository.save(order);
        customerPostOrderSync.sync(savedOrder, username);
        return mapToResponse(savedOrder);
    }

    @Transactional
    public void deleteOrder(Long orderId, String username) {
        Order order = findOwnedOrder(orderId, username);
        if (customerPostRepository.existsByOrderIdAndDeletedAtIsNull(orderId)) {
            throw new IllegalArgumentException(POST_ORDER_NO_DELETE);
        }

        // ห้ามลบ order ที่อยู่ใน job ที่กำลังส่ง — จะลบ stop ออกจาก job โดย totalOrders ไม่ถูกปรับ
        if (OrderStatus.IN_TRANSIT.equals(order.getOrderStatus()) || OrderStatus.ASSIGNED.equals(order.getOrderStatus())) {
            throw new IllegalArgumentException(
                    "Order " + orderId + " is on an active job and cannot be deleted");
        }

        // ลบ DeliveryRouting ที่เชื่อมกับ Order นี้ก่อน (FK constraint)
        deliveryRoutingRepository.deleteAll(
                deliveryRoutingRepository.findByOrderOrderId(orderId)
        );

        Customer customer = order.getCustomer();
        OrderAddress address = order.getAddress();

        orderRepository.delete(order);

        // ลบ Customer และ Address ที่สร้างมาพร้อมกับ Order นี้
        if (customer != null) customerRepository.delete(customer);
        if (address != null) orderAddressRepository.delete(address);
    }

    /**
     * ผู้ดูแลระบบลบออเดอร์ (admin.md US-ADM-03) — ลบแบบซ่อน (status 'I') ไม่ลบแถวจริง เพราะประวัติงาน /
     * จุดส่งของงานที่ปิดแล้วยังอ้างถึง · ไม่ได้ถ้าออเดอร์อยู่ในงานที่ยังไม่ปิด (ลบหรือย้อนที่งานแทน)
     * ผู้เรียกตรวจสิทธิ์ ADMIN แล้ว
     */
    @Transactional
    public void deleteOrderAsAdmin(Long orderId, String adminUsername) {
        Order order = findAnyActiveOrder(orderId);
        refuseIfOnOpenJob(order);
        order.setStatus("I");
        order.setUpdatedBy(adminUsername);
        orderRepository.save(order);
        customerPostOrderSync.orderRemoved(order, adminUsername);
    }

    /**
     * ผู้ดูแลระบบย้อนออเดอร์กลับเป็นขั้นแรก "ใหม่" (admin.md US-ADM-03) — จาก PENDING / COMPLETED / CANCELLED / FAILED
     * ล้างวันที่ส่ง วันนัดที่แจ้งเตือนไปแล้ว (วันนัดเดิมแจ้งเตือนใหม่ได้) และตัวนับการข้าม (skips_reset_at)
     * · จุดส่งในงานที่ปิดแล้วเก็บไว้เป็นประวัติ
     * ไม่ได้ถ้าออเดอร์อยู่ในงานที่ยังไม่ปิด (ใช้ "ย้อนงาน" แทน) หรือเป็น NEW อยู่แล้ว · ผู้เรียกตรวจสิทธิ์ ADMIN แล้ว
     */
    @Transactional
    public void resetOrderAsAdmin(Long orderId, String adminUsername) {
        Order order = findAnyActiveOrder(orderId);
        if (OrderStatus.NEW.equals(order.getOrderStatus())) {
            throw new IllegalArgumentException("ออเดอร์นี้อยู่ขั้นแรก (ใหม่) อยู่แล้ว");
        }
        refuseIfOnOpenJob(order);
        order.setOrderStatus(OrderStatus.NEW);
        order.setDeliveryDate(null);
        order.setAppointmentRemindedDate(null);
        // เริ่มนับการข้ามใหม่จาก 0 — ประวัติจุดที่ข้ามในงานเก่ายังอยู่ แต่ไม่นับแล้ว (countSkipsByOrder)
        order.setSkipsResetAt(LocalDateTime.now(clock));
        order.setUpdatedBy(adminUsername);
        orderRepository.save(order);
        customerPostOrderSync.sync(order, adminUsername);
    }

    private static AreaSelectionGuard.AreaCodes areaOf(OrderRequest request) {
        OrderRequest.AddressInfo a = request.getAddress();
        return a == null ? AreaSelectionGuard.AreaCodes.NONE
                : new AreaSelectionGuard.AreaCodes(a.getProvinceCode(), a.getDistrictCode(), a.getSubdistrictCode());
    }

    private Order findAnyActiveOrder(Long orderId) {
        return orderRepository.findById(orderId)
                .filter(order -> "A".equals(order.getStatus()))
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
    }

    /** ออเดอร์ที่อยู่ในงานที่ยังไม่ลบและยังไม่ปิด ต้องจัดการที่งาน — ไม่งั้นจุดส่งกับสถานะออเดอร์จะไม่ตรงกัน */
    private void refuseIfOnOpenJob(Order order) {
        deliveryRoutingRepository.findByOrderOrderId(order.getOrderId()).stream()
                .map(DeliveryRouting::getDeliveryJob)
                .filter(job -> "A".equals(job.getStatus()) && !"COMPLETED".equalsIgnoreCase(job.getDeliveryStatus()))
                .findFirst()
                .ifPresent(job -> {
                    throw new IllegalArgumentException("ออเดอร์นี้อยู่ในงาน " + job.getJobCode()
                            + " ที่ยังไม่ปิด — ลบหรือย้อนที่งานแทน");
                });
    }

    /**
     * Orders belong to the user who created them. Someone else's order is reported exactly like
     * a missing one, so ids cannot be probed.
     */
    private Order findOwnedOrder(Long orderId, String username) {
        return orderRepository.findById(orderId)
                // a deleted order (admin.md) is gone for its owner too
                .filter(order -> username != null && username.equals(order.getCreatedBy()) && "A".equals(order.getStatus()))
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
    }

    private Customer createCustomer(OrderRequest.CustomerInfo customerInfo, String username) {
        Customer customer = Customer.builder()
                .titleId(customerInfo.getTitleId())
                .firstName(customerInfo.getFirstName())
                .lastName(customerInfo.getLastName())
                .name(customerInfo.getName())
                .phone(customerInfo.getPhone())
                .email(customerInfo.getEmail())
                .notes(customerInfo.getNotes())
                .customerStatus("ACT")
                .status("A")
                .createdBy(username)
                .build();
        return customerRepository.save(customer);
    }

    private OrderAddress createAddress(OrderRequest request, String username) {
        OrderAddress address = OrderAddress.builder()
                .addressLine(request.getAddress().getAddressLine())
                .subdistrictCode(request.getAddress().getSubdistrictCode())
                .districtCode(request.getAddress().getDistrictCode())
                .provinceCode(request.getAddress().getProvinceCode())
                .zipCode(request.getAddress().getZipCode())
                .mapLink(request.getAddress().getMapLink())
                .createdBy(username)
                .build();
        orderGeoLocator.locate(address, username);
        return orderAddressRepository.save(address);
    }

    /** ปุ่ม "ดูแผนที่" ในฟอร์ม order: หมุดที่ order จะได้ถ้าบันทึกตอนนี้ (กฎเดียวกับตอนบันทึก ไม่บันทึกอะไร) */
    public GeoPreviewResponse previewLocation(GeoPreviewRequest request, String username) {
        OrderAddress draft = OrderAddress.builder()
                .addressLine(request.getAddressLine())
                .subdistrictCode(request.getSubdistrictCode())
                .zipCode(request.getZipCode())
                .mapLink(request.getMapLink())
                .build();
        OrderGeoLocator.GeoOutcome outcome = orderGeoLocator.resolve(draft, username);
        return GeoPreviewResponse.builder()
                .lat(outcome.lat())
                .lng(outcome.lng())
                .source(outcome.source())
                .locationType(outcome.locationType())
                .note(outcome.note())
                .build();
    }

    static final int SUGGESTION_LIMIT = 5;
    private static final Set<String> SUGGESTION_FIELDS = Set.of("name", "phone", "address");

    /**
     * ลูกค้าเดิมที่ตรงกับคำที่กำลังพิมพ์ในฟอร์ม order (ชื่อ / เบอร์ / บ้านเลขที่) — เฉพาะออเดอร์ของผู้ใช้เอง ไม่เกิน
     * {@value #SUGGESTION_LIMIT} รายการ ใหม่สุดก่อน · คำค้นสั้นเกิน (ชื่อ/ที่อยู่ &lt; 2 ตัว, เบอร์ &lt; 3 หลัก) หรือ
     * field ไม่รู้จัก = รายการว่าง โดยไม่ query DB
     */
    @Transactional(readOnly = true)
    public List<CustomerSuggestionResponse> suggestCustomers(String field, String query, String username) {
        String key = field == null ? "" : field.trim().toLowerCase();
        if (!SUGGESTION_FIELDS.contains(key) || query == null) {
            return List.of();
        }
        String term = "phone".equals(key) ? query.replaceAll("\\D", "") : query.trim();
        if (term.length() < ("phone".equals(key) ? 3 : 2)) {
            return List.of();
        }
        String escaped = term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        // เบอร์: ขึ้นต้นด้วยตัวเลขที่พิมพ์ · ชื่อ/ที่อยู่: มีคำนี้อยู่ตรงไหนก็ได้
        String pattern = "phone".equals(key) ? escaped + "%" : "%" + escaped + "%";
        return orderRepository.findCustomerSuggestions(username, key, pattern, SUGGESTION_LIMIT).stream()
                .map(row -> CustomerSuggestionResponse.builder()
                        .customerName(row.getCustomerName())
                        .tel(row.getPhone())
                        .platformId(row.getPlatformId())
                        .lastOrderAt(row.getLastOrderAt())
                        .address(OrderResponse.OrderAddressResponse.builder()
                                .addressLine(row.getAddressLine())
                                .provinceCode(row.getProvinceCode())
                                .provinceName(row.getProvinceName())
                                .districtCode(row.getDistrictCode())
                                .districtName(row.getDistrictName())
                                .subdistrictCode(row.getSubdistrictCode())
                                .subdistrictName(row.getSubdistrictName())
                                .zipCode(row.getZipCode())
                                .mapLink(row.getMapLink())
                                .build())
                        .build())
                .toList();
    }

    /** Delivery address of a post order is fixed by the post (design D4): area, house number and map link. */
    private static boolean addressChanged(OrderAddress current, OrderRequest.AddressInfo wanted) {
        if (wanted == null) {
            return false;
        }
        return !Objects.equals(blank(current.getSubdistrictCode()), blank(wanted.getSubdistrictCode()))
                || !Objects.equals(blank(current.getAddressLine()), blank(wanted.getAddressLine()))
                || !Objects.equals(blank(current.getMapLink()), blank(wanted.getMapLink()));
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** ค่าที่ใช้หาพิกัดบ้าน ({@link OrderGeoLocator}) รวมเป็นข้อความเดียว ไว้เทียบว่าเปลี่ยนหรือไม่ */
    private static String geoInputs(OrderAddress address) {
        return String.join("|", Objects.toString(address.getAddressLine(), ""),
                Objects.toString(address.getSubdistrictCode(), ""), Objects.toString(address.getZipCode(), ""),
                Objects.toString(address.getMapLink(), ""));
    }

    private String generateOrderCode() {
        String datePart = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String uniquePart = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return "ORD-" + datePart + "-" + uniquePart;
    }

    private OrderResponse mapToResponse(Order order) {
        return OrderResponse.builder()
                .orderId(order.getOrderId())
                .orderCode(order.getOrderCode())
                .customerId(order.getCustomer() != null ? order.getCustomer().getCustomerId() : null)
                .customerName(order.getCustomer() != null ? order.getCustomer().getName() : null)
                .platformId(order.getPlatformId())
                .address(mapToAddressResponse(order.getAddress()))
                .commodity(order.getCommodity())
                .size(order.getSize())
                .price(order.getPrice())
                .weight(order.getWeight())
                .width(order.getWidth())
                .height(order.getHeight())
                .sequenceNo(order.getSequenceNo())
                .detail(order.getDetail())
                .remark(order.getRemark())
                .orderStatus(order.getOrderStatus())
                .appointmentDate(order.getAppointmentDate())
                .createdAt(order.getCreatedAt())
                .updatedAt(order.getUpdatedAt())
                .build();
    }

    private OrderResponse.OrderAddressResponse mapToAddressResponse(OrderAddress address) {
        if (address == null) {
            return null;
        }

        AddressInfoDto addressInfo = masterDataService.getAddressInfoSafe(
                address.getProvinceCode() != null ? address.getProvinceCode() : null,
                address.getDistrictCode() != null ? address.getDistrictCode() : null,
                address.getSubdistrictCode() != null ? address.getSubdistrictCode() : null
        );

        return OrderResponse.OrderAddressResponse.builder()
                .addressId(address.getAddressId())
                .addressLine(address.getAddressLine())
                .subdistrictCode(address.getSubdistrictCode())
                .subdistrictName(addressInfo.getSubdistrictName())
                .districtCode(address.getDistrictCode())
                .districtName(addressInfo.getDistrictName())
                .provinceCode(address.getProvinceCode())
                .provinceName(addressInfo.getProvinceName())
                .zipCode(address.getZipCode())
                .build();
    }
}
