package com.core.dto.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** Create / edit a customer post — the rules are checked in CustomerPostService (Thai messages for the form). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "A customer post: what, from where to where, when")
public class CustomerPostRequest {

    @Schema(description = "Required, 1–200 characters", example = "ข้าวสาร 10 กระสอบ")
    @Size(max = 200)
    private String itemText;

    @Schema(description = "SACK / FOOD / APPLIANCE / HARDWARE / DOCUMENT / APPAREL / PLANT / PARCEL", example = "SACK")
    private String itemCategory;

    @Schema(description = "True when the customer picked the category instead of using the suggestion")
    private boolean itemCategoryManual;

    @Schema(description = "MOTORCYCLE / PICKUP / TRUCK / ANY (default)", example = "PICKUP")
    private String vehicleSize;

    @Valid
    @Schema(description = "Optional — null / no subdistrictCode = no pickup (customer just wants the item delivered)")
    private CustomerAddressDto pickup;

    @Valid
    private CustomerAddressDto dropoff;

    @Size(max = 100)
    private String receiverName;

    @Schema(description = "Optional, 10 digits starting with 0")
    @Size(max = 20)
    private String receiverPhone;

    @Schema(description = "Today … today + 30 days", example = "2026-11-09")
    private LocalDate deliveryDate;

    @Schema(description = "Exact time HH:mm — required when timeWindow = EXACT, ignored otherwise", example = "14:30")
    @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm")
    private java.time.LocalTime deliveryTime;

    @Schema(description = "MORNING / AFTERNOON / EVENING / ANY (default) / EXACT (uses deliveryTime)", example = "ANY")
    private String timeWindow;

    @Schema(description = "Required, 10 digits starting with 0", example = "0812345678")
    @Size(max = 20)
    private String contactPhone;

    @Schema(description = "Also save contactPhone as the profile phone (only when the profile has none)")
    private boolean saveContactPhone;

    @Schema(description = "Optional whole baht > 0", example = "500")
    private Integer budget;

    @Size(max = 300)
    private String note;
}
