package com.core.repository;

import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerDeliveryRequest.Initiator;
import com.core.entity.CustomerDeliveryRequest.Status;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerDeliveryRequestRepository extends JpaRepository<CustomerDeliveryRequest, Long> {

    @EntityGraph(attributePaths = "post")
    List<CustomerDeliveryRequest> findByPost_CustomerUserIdAndPost_DeletedAtIsNullOrderByRequestIdDesc(Integer customerId);

    @EntityGraph(attributePaths = "post")
    List<CustomerDeliveryRequest> findByCarrierUserIdAndPost_DeletedAtIsNullOrderByRequestIdDesc(Integer carrierUserId);

    Optional<CustomerDeliveryRequest> findByPost_PostIdAndStatus(Long postId, Status status);

    /** The waiting direct request of a post (at most one). */
    Optional<CustomerDeliveryRequest> findByPost_PostIdAndStatusAndInitiatedBy(Long postId, Status status, Initiator initiatedBy);

    /** Every waiting request / offer of a post. */
    List<CustomerDeliveryRequest> findAllByPost_PostIdAndStatus(Long postId, Status status);

    /** An owner's requests / offers in one status (admin closes the owner's account). */
    @EntityGraph(attributePaths = "post")
    List<CustomerDeliveryRequest> findAllByCarrierUserIdAndStatus(Integer carrierUserId, Status status);

    Optional<CustomerDeliveryRequest> findByPost_PostIdAndCarrierUserIdAndStatusAndInitiatedBy(
            Long postId, Integer carrierUserId, Status status, Initiator initiatedBy);

    Optional<CustomerDeliveryRequest> findByOrderIdAndStatus(Long orderId, Status status);

    long countByPost_PostIdAndStatusAndInitiatedBy(Long postId, Status status, Initiator initiatedBy);

    /** Offers (CARRIER) of the customer's posts, newest first. */
    @EntityGraph(attributePaths = "post")
    List<CustomerDeliveryRequest> findByPost_CustomerUserIdAndPost_DeletedAtIsNullAndInitiatedByOrderByRequestIdDesc(
            Integer customerId, Initiator initiatedBy);

    /** The owner's own requests of one kind (CUSTOMER = received, CARRIER = offers made), newest first. */
    @EntityGraph(attributePaths = "post")
    List<CustomerDeliveryRequest> findByCarrierUserIdAndPost_DeletedAtIsNullAndInitiatedByOrderByRequestIdDesc(
            Integer carrierUserId, Initiator initiatedBy);

    /** postId → number of waiting offers. */
    @Query("select r.post.postId, count(r) from CustomerDeliveryRequest r where r.post.postId in :postIds "
            + "and r.status = com.core.entity.CustomerDeliveryRequest.Status.PENDING "
            + "and r.initiatedBy = com.core.entity.CustomerDeliveryRequest.Initiator.CARRIER group by r.post.postId")
    List<Object[]> countPendingOffers(@Param("postIds") java.util.Collection<Long> postIds);

    /** Waiting offers of one owner on these posts. */
    @Query("select r from CustomerDeliveryRequest r where r.post.postId in :postIds and r.carrierUserId = :carrierId "
            + "and r.status = com.core.entity.CustomerDeliveryRequest.Status.PENDING "
            + "and r.initiatedBy = com.core.entity.CustomerDeliveryRequest.Initiator.CARRIER")
    List<CustomerDeliveryRequest> findMyPendingOffers(@Param("postIds") java.util.Collection<Long> postIds,
                                                      @Param("carrierId") Integer carrierId);

    /** Direct requests waiting since before :createdBefore, or whose delivery day is :cutoffDay or earlier (design §9). */
    @EntityGraph(attributePaths = "post")
    @Query("select r from CustomerDeliveryRequest r where r.status = com.core.entity.CustomerDeliveryRequest.Status.PENDING "
            + "and r.initiatedBy = com.core.entity.CustomerDeliveryRequest.Initiator.CUSTOMER "
            + "and (r.createdAt < :createdBefore or r.post.deliveryDate <= :cutoffDay)")
    List<CustomerDeliveryRequest> findDirectDue(@Param("createdBefore") java.time.LocalDateTime createdBefore,
                                                @Param("cutoffDay") java.time.LocalDate cutoffDay);

    @Query("select r.post.postId from CustomerDeliveryRequest r where r.requestId = :requestId and r.carrierUserId = :carrierId")
    Optional<Long> findTargetPostId(@Param("requestId") Long requestId, @Param("carrierId") Integer carrierId);

    @Query("select r.post.postId from CustomerDeliveryRequest r where r.post.postId in :postIds and r.status = :status "
            + "and r.initiatedBy = :initiatedBy")
    List<Long> findPostIdsByStatus(@Param("postIds") List<Long> postIds, @Param("status") Status status,
                                   @Param("initiatedBy") Initiator initiatedBy);
}
