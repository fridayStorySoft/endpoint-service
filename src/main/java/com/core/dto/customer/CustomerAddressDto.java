package com.core.dto.customer;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * An address of a customer post (pickup / drop-off) or a saved place. Input: label, addressLine, subdistrictCode,
 * mapLink (+ placeId = picked from this saved place). District / province and the names always come from the
 * subdistrict, never from the client.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Address of a customer post or a saved place")
public class CustomerAddressDto {

    @Schema(description = "Saved place id — input: the place this address was picked from (marks it as used); "
            + "output: the place itself (saved places only)")
    private Long placeId;

    @Schema(description = "Name shown to the customer, e.g. บ้าน / โรงสี", example = "โรงสีลุงหมาน")
    @Size(max = 100)
    private String label;

    @Schema(description = "House number / street / landmark — optional", example = "ข้างวัดท่าแร่")
    @Size(max = 255)
    private String addressLine;

    @Schema(description = "Required", example = "470107")
    @Size(max = 10)
    private String subdistrictCode;

    @Schema(description = "Google Maps link — optional")
    @Size(max = 500)
    private String mapLink;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String districtCode;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String provinceCode;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String subdistrictName;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String districtName;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String provinceName;

    @Schema(description = "Saved places only: last picked in a post")
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private LocalDateTime lastUsedAt;
}
