package com.core.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A customer's job post (role CUSTOMER — docs/task/enhanment/new-menu-customers/design.md §6.1): what to send, from
 * where to where, on which day. Addresses are copied in (a deleted saved place leaves the post intact).
 * Status values: {@link com.core.constant.CustomerPostStatus}. {@code acceptedByUserId}, {@code acceptedAt} and
 * {@code orderId} are reserved for the owner-side integration.
 */
@Entity
@Table(name = "customer_posts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerPost {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "customer_posts_seq")
    @SequenceGenerator(name = "customer_posts_seq", sequenceName = "customer_posts_post_id_seq", allocationSize = 1)
    @Column(name = "post_id")
    private Long postId;

    @Column(name = "customer_user_id", nullable = false)
    private Integer customerUserId;

    @Column(name = "post_status", nullable = false, length = 20)
    private String postStatus;

    @Column(name = "item_text", nullable = false, length = 200)
    private String itemText;

    @Column(name = "item_category", length = 20)
    private String itemCategory;

    @Column(name = "item_category_manual", nullable = false)
    private boolean itemCategoryManual;

    @Column(name = "vehicle_size", nullable = false, length = 20)
    private String vehicleSize;

    @Column(name = "pickup_label", length = 100)
    private String pickupLabel;
    @Column(name = "pickup_address_line", length = 255)
    private String pickupAddressLine;
    @Column(name = "pickup_subdistrict_code", length = 10)
    private String pickupSubdistrictCode;
    @Column(name = "pickup_district_code", length = 10)
    private String pickupDistrictCode;
    @Column(name = "pickup_province_code", length = 10)
    private String pickupProvinceCode;
    @Column(name = "pickup_map_link", length = 500)
    private String pickupMapLink;
    @Column(name = "pickup_lat")
    private BigDecimal pickupLat;
    @Column(name = "pickup_lng")
    private BigDecimal pickupLng;

    @Column(name = "dropoff_label", length = 100)
    private String dropoffLabel;
    @Column(name = "dropoff_address_line", length = 255)
    private String dropoffAddressLine;
    @Column(name = "dropoff_subdistrict_code", nullable = false, length = 10)
    private String dropoffSubdistrictCode;
    @Column(name = "dropoff_district_code", length = 10)
    private String dropoffDistrictCode;
    @Column(name = "dropoff_province_code", length = 10)
    private String dropoffProvinceCode;
    @Column(name = "dropoff_map_link", length = 500)
    private String dropoffMapLink;
    @Column(name = "dropoff_lat")
    private BigDecimal dropoffLat;
    @Column(name = "dropoff_lng")
    private BigDecimal dropoffLng;

    @Column(name = "receiver_name", length = 100)
    private String receiverName;

    @Column(name = "receiver_phone", length = 20)
    private String receiverPhone;

    @Column(name = "delivery_date", nullable = false)
    private LocalDate deliveryDate;

    @Column(name = "delivery_time")
    private java.time.LocalTime deliveryTime;

    @Column(name = "time_window", nullable = false, length = 20)
    private String timeWindow;

    @Column(name = "contact_phone", nullable = false, length = 20)
    private String contactPhone;

    @Column(name = "budget")
    private Integer budget;

    @Column(name = "note", length = 300)
    private String note;

    @Column(name = "posted_at", nullable = false)
    private LocalDateTime postedAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(name = "accepted_by_user_id")
    private Integer acceptedByUserId;

    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;

    @Column(name = "order_id")
    private Long orderId;

    /** The customer asked to cancel while the order is on the road (waits for the owner's approval). */
    @Column(name = "cancel_requested_at")
    private LocalDateTime cancelRequestedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "created_by", length = 50)
    private String createdBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
