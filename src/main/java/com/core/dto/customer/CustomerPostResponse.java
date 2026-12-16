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
    private String itemCategory;
    private boolean itemCategoryManual;
    private String vehicleSize;
    private String carrierName;
    private Integer carrierUserId;
    private String carrierPictureUrl;
    private String carrierFrameLevel;   // ProfileFrame: BRONZE / SILVER / GOLD
    private String carrierPhone;
    private String carrierAddress;
    private String carrierVehiclePlate;

    @Schema(description = "Stars of the linked owner (as OWNER) — set when carrierUserId is set")
    private com.core.dto.review.ReviewDtos.RatingSummary carrierRating;

    @Schema(description = "My review of the owner for this post (null = not reviewed)")
    private com.core.dto.review.ReviewDtos.MyReview review;

    @Schema(description = "Last moment to review / edit the review — only COMPLETED posts with an owner (delivered + 14 days)")
    private LocalDateTime reviewDeadline;
    @Schema(description = "Day of the owner's job this post's order is on (ACCEPTED / IN_PROGRESS) — may differ from deliveryDate")
    private LocalDate scheduledDate;
    @Schema(description = "I reported a delivery problem that an admin has not closed yet")
    private boolean problemReported;
    private boolean directRequestPending;
    @Schema(description = "Waiting offers from owners in the feed (OPEN posts)")
    private long offerCount;
    @Schema(description = "The customer asked to cancel while the order is on the road — waits for the owner")
    private boolean cancelRequested;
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
