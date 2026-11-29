package com.core.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Posting defaults of a customer (เมนู "จัดการ" → "ค่าเริ่มต้นตอนโพสงาน"). No row = HOME / ANY / ANY
 * ({@link com.core.constant.CustomerPostOptions}).
 */
@Entity
@Table(name = "customer_preferences")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerPreference {

    @Id
    @Column(name = "user_id")
    private Integer userId;

    @Column(name = "default_pickup", nullable = false, length = 10)
    private String defaultPickup;

    @Column(name = "default_pickup_place_id")
    private Long defaultPickupPlaceId;

    @Column(name = "default_time_window", nullable = false, length = 20)
    private String defaultTimeWindow;

    @Column(name = "default_vehicle_size", nullable = false, length = 20)
    private String defaultVehicleSize;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "updated_by", length = 50)
    private String updatedBy;
}
