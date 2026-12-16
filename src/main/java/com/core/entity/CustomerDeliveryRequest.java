package com.core.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "customer_delivery_requests")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerDeliveryRequest {

    /**
     * RELEASED = matched, then the owner cancelled and the post reopened · CLOSED = another owner got the post ·
     * EXPIRED = a direct request nobody answered in time.
     */
    public enum Status { PENDING, ACCEPTED, DECLINED, CANCELLED, RELEASED, CLOSED, EXPIRED }

    /** CUSTOMER = direct request to a favorite owner · CARRIER = an owner's offer from the post feed. */
    public enum Initiator { CUSTOMER, CARRIER }

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "customer_delivery_requests_seq")
    @SequenceGenerator(name = "customer_delivery_requests_seq", sequenceName = "customer_delivery_requests_request_id_seq", allocationSize = 1)
    @Column(name = "request_id")
    private Long requestId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private CustomerPost post;

    @Column(name = "carrier_user_id", nullable = false)
    private Integer carrierUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_status", nullable = false, length = 20)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "initiated_by", nullable = false, length = 10)
    @Builder.Default
    private Initiator initiatedBy = Initiator.CUSTOMER;

    /** Price the owner offers (whole baht) — null = the customer's budget. */
    @Column(name = "offer_price")
    private Integer offerPrice;

    /** Owner's message to the customer (offers only). */
    @Column(name = "message", length = 300)
    private String message;

    /** The order made when this request / offer was accepted. */
    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "responded_at")
    private LocalDateTime respondedAt;
}
