package com.core.dto.customer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public final class CustomerDeliveryDtos {
    private CustomerDeliveryDtos() {}

    /** rating = the owner's stars as OWNER (count 0 = ยังไม่มีรีวิว). */
    public record Carrier(Integer carrierId, String name, String pictureUrl, String frameLevel, boolean favorite,
                          String baseArea, long acceptedJobs, long deliveredJobs, CarrierContact contact,
                          com.core.dto.review.ReviewDtos.RatingSummary rating) {}

    public record CarrierContact(String phone, String address, String vehiclePlate) {}

    public record SendExisting(@NotNull @Positive Long postId, @NotNull @Positive Integer carrierId) {}

    public record SendNew(@NotNull @Positive Integer carrierId, @NotNull @Valid CustomerPostRequest post) {}

    public record DeliveryRequest(
            Long requestId, Long postId, Integer carrierId, String carrierName, String carrierPictureUrl, String carrierFrameLevel,
            String status, String itemText, String vehicleSize, LocalDate deliveryDate, String timeWindow,
            @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") LocalTime deliveryTime,
            Integer budget, CustomerAddressDto pickup, CustomerAddressDto dropoff,
            String customerName, String contactPhone, String receiverName, String receiverPhone, String note,
            LocalDateTime createdAt, LocalDateTime respondedAt,
            com.core.dto.review.ReviewDtos.RatingSummary carrierRating,   // stars of the owner — customer's view only
            String initiatedBy,          // CUSTOMER = direct request · CARRIER = offer from the post feed
            Integer offerPrice, String message, String itemCategory,
            Long orderId, String orderCode,     // the order made when accepted (owner's view)
            String postStatus,                  // owner's view of a request they got: the post's status (e.g. COMPLETED)
            com.core.dto.review.ReviewDtos.MyReview customerReview,  // owner's own review of the customer, if any
            LocalDateTime customerReviewDeadline) {}  // owner may rate the customer until then (null = not now)

    /** An owner's offer on a post in the feed (customer-owner-sync/design.md §5) — price null = the customer's budget. */
    public record OfferCommand(@NotNull @Positive Long postId, Integer offerPrice, String message) {}

    public record OfferUpdate(Integer offerPrice, String message) {}

    /**
     * A post in the owner's feed (design §4): only the area of pickup / drop-off, no house number, map link, names or
     * phones; phone numbers and links in the note are masked.
     */
    /** customerFirstName / picture / frame / stars (reviews from owners) only — no last name, phone or house number before the customer chooses. */
    public record FeedPost(Long postId, String itemText, String itemCategory, String vehicleSize, LocalDate deliveryDate,
                           String timeWindow,
                           @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") LocalTime deliveryTime,
                           Integer budget, CustomerAddressDto pickup, CustomerAddressDto dropoff, String note,
                           LocalDateTime postedAt, long offerCount, DeliveryRequest myOffer,
                           String customerFirstName, String customerPictureUrl, String customerFrameLevel,
                           com.core.dto.review.ReviewDtos.RatingSummary customerRating, long commentCount,
                           long customerDeliveredPosts) {}

    /** defaultProvinceCode = province of the owner's shop / depot (null = none saved). */
    public record FeedPage(java.util.List<FeedPost> items, boolean hasMore, String defaultProvinceCode) {}
}
