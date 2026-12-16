package com.core.repository;

import com.core.entity.CustomerPost;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface CustomerPostRepository extends JpaRepository<CustomerPost, Long> {

    /** Every post of this customer (not deleted), newest first — the screen splits them into active / past. */
    @Query("select p from CustomerPost p where p.customerUserId = :userId and p.deletedAt is null "
            + "order by p.postedAt desc")
    List<CustomerPost> findMine(@Param("userId") Integer userId);

    /** One post of this customer — empty when it is someone else's (answered as 404). */
    @Query("select p from CustomerPost p where p.postId = :postId and p.customerUserId = :userId "
            + "and p.deletedAt is null")
    Optional<CustomerPost> findMine(@Param("postId") Long postId, @Param("userId") Integer userId);

    /** Same, locked — edit / cancel and the expiry job are applied one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CustomerPost p where p.postId = :postId and p.customerUserId = :userId "
            + "and p.deletedAt is null")
    Optional<CustomerPost> findMineForUpdate(@Param("postId") Long postId, @Param("userId") Integer userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CustomerPost p where p.postId = :postId and p.deletedAt is null")
    Optional<CustomerPost> findByIdForUpdate(@Param("postId") Long postId);

    /** The post an order was made for, locked — status sync (customer-owner-sync/design.md §7). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CustomerPost p where p.orderId = :orderId and p.deletedAt is null")
    Optional<CustomerPost> findByOrderIdForUpdate(@Param("orderId") Long orderId);

    boolean existsByOrderIdAndDeletedAtIsNull(Long orderId);

    /** order id → post id, for the order screens ("จากโพสลูกค้า"). */
    @Query("select p.orderId, p.postId from CustomerPost p where p.orderId in :orderIds and p.deletedAt is null")
    List<Object[]> findPostIdsByOrderIds(@Param("orderIds") java.util.Collection<Long> orderIds);

    /**
     * The owner's post feed (design §4): OPEN, delivery day not over, active customer, no direct request waiting,
     * pickup or drop-off in the area (null = any). Nearest delivery day first, then newest.
     */
    @Query(value = """
            select p from CustomerPost p, com.authen.entity.User u
            where u.userId = p.customerUserId and u.deletedAt is null and u.isActive = true
              and p.postStatus = 'OPEN' and p.deletedAt is null
              and p.deliveryDate >= :fromDate and p.deliveryDate <= :toDate
              and (:vehicle is null or p.vehicleSize = :vehicle or p.vehicleSize = 'ANY')
              and (:province is null or p.pickupProvinceCode = :province or p.dropoffProvinceCode = :province)
              and (:district is null or p.pickupDistrictCode = :district or p.dropoffDistrictCode = :district)
              and not exists (select r.requestId from CustomerDeliveryRequest r where r.post = p
                              and r.status = com.core.entity.CustomerDeliveryRequest.Status.PENDING
                              and r.initiatedBy = com.core.entity.CustomerDeliveryRequest.Initiator.CUSTOMER)
            order by p.deliveryDate asc, p.postedAt desc
            """)
    List<CustomerPost> findFeed(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate,
                                @Param("vehicle") String vehicle, @Param("province") String province,
                                @Param("district") String district, org.springframework.data.domain.Pageable page);

    long countByCustomerUserIdAndPostStatusAndDeletedAtIsNull(Integer customerUserId, String postStatus);

    /** An owner's posts in one status (admin closes the owner's account — flow-gap fix 2026-12-12). */
    List<CustomerPost> findByAcceptedByUserIdAndPostStatusAndDeletedAtIsNull(Integer acceptedByUserId, String postStatus);

    /** A customer's posts in one status (admin deletes the customer's account). */
    List<CustomerPost> findByCustomerUserIdAndPostStatusAndDeletedAtIsNull(Integer customerUserId, String postStatus);

    interface CarrierHistory {
        Integer getCarrierId();
        long getAcceptedJobs();
        long getDeliveredJobs();
    }

    @Query("""
            select p.acceptedByUserId as carrierId, count(p) as acceptedJobs,
                   sum(case when p.postStatus = 'COMPLETED' then 1 else 0 end) as deliveredJobs
            from CustomerPost p
            where p.customerUserId = :customerId and p.deletedAt is null and p.acceptedByUserId in :carrierIds
              and p.postStatus in ('ACCEPTED', 'IN_PROGRESS', 'COMPLETED')
            group by p.acceptedByUserId
            """)
    List<CarrierHistory> summarizeCarrierHistory(@Param("customerId") Integer customerId, @Param("carrierIds") List<Integer> carrierIds);

    /** OPEN posts whose delivery day is over (delivery_date before today), locked. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CustomerPost p where p.postStatus = 'OPEN' and p.deliveryDate < :today "
            + "and p.deletedAt is null")
    List<CustomerPost> findOpenDueBefore(@Param("today") LocalDate today);

    /**
     * Delivered posts (with an owner) the customer has not rated yet, delivered between :from and :to — the
     * "อย่าลืมให้คะแนน" reminder (flow-gap fix 2026-12-12).
     */
    @Query(value = "select p.* from customer_posts p where p.post_status = 'COMPLETED' and p.deleted_at is null "
            + "and p.accepted_by_user_id is not null and p.closed_at >= :from and p.closed_at < :to "
            + "and not exists (select 1 from user_reviews r where r.subject_type = 'CUSTOMER_POST' "
            + "  and r.subject_id = p.post_id and r.reviewer_user_id = p.customer_user_id)", nativeQuery = true)
    List<CustomerPost> findDeliveredNotReviewed(@Param("from") java.time.LocalDateTime from,
                                                @Param("to") java.time.LocalDateTime to);
}
