package com.core.dto.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A post as its owner (the customer) sees it — every field they entered. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "A customer post, for its owner")
public class CustomerPostResponse {

    private Long postId;

    @Schema(description = "OPEN / EXPIRED / CANCELLED (ACCEPTED / IN_PROGRESS / COMPLETED reserved)", example = "OPEN")
    private String postStatus;

    private String itemText;
    private String vehicleSize;
    private CustomerAddressDto pickup;
    private CustomerAddressDto dropoff;
    private String receiverName;
    private String receiverPhone;
    private LocalDate deliveryDate;
    @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm")
    private java.time.LocalTime deliveryTime;   // only when timeWindow = EXACT
    private String timeWindow;
    private String contactPhone;
    private Integer budget;
    private String note;
    private LocalDateTime postedAt;

    @Schema(description = "When it was cancelled / expired")
    private LocalDateTime closedAt;

    private LocalDateTime updatedAt;

    @Schema(description = "Number of comments (not deleted)", example = "3")
    private long commentCount;
}
