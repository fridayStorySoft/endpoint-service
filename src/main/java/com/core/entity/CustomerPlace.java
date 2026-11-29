package com.core.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A customer's saved place ("ที่อยู่ของฉัน" — new-menu-customers design §6.2), picked when posting. The home address
 * stays in {@link UserProfile}. Soft delete ({@code deletedAt}); posts keep their own copy of the address.
 */
@Entity
@Table(name = "customer_places")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerPlace {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "customer_places_seq")
    @SequenceGenerator(name = "customer_places_seq", sequenceName = "customer_places_place_id_seq", allocationSize = 1)
    @Column(name = "place_id")
    private Long placeId;

    @Column(name = "user_id", nullable = false)
    private Integer userId;

    @Column(name = "label", nullable = false, length = 100)
    private String label;

    @Column(name = "address_line", length = 255)
    private String addressLine;

    @Column(name = "subdistrict_code", nullable = false, length = 10)
    private String subdistrictCode;

    @Column(name = "district_code", length = 10)
    private String districtCode;

    @Column(name = "province_code", length = 10)
    private String provinceCode;

    @Column(name = "map_link", length = 500)
    private String mapLink;

    @Column(name = "lat")
    private BigDecimal lat;

    @Column(name = "lng")
    private BigDecimal lng;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
