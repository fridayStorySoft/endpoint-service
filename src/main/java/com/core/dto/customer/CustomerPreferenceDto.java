package com.core.dto.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Posting defaults (เมนู "จัดการ"). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Posting defaults of a customer")
public class CustomerPreferenceDto {

    @Schema(description = "HOME (home address, default) / PLACE (defaultPickupPlaceId) / ASK (start empty)", example = "HOME")
    private String defaultPickup;

    @Schema(description = "Saved place id when defaultPickup = PLACE")
    private Long defaultPickupPlaceId;

    @Schema(description = "MORNING / AFTERNOON / EVENING / ANY (default)", example = "ANY")
    private String defaultTimeWindow;

    @Schema(description = "MOTORCYCLE / PICKUP / TRUCK / ANY (default)", example = "ANY")
    private String defaultVehicleSize;
}
