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

    long countByCustomerUserIdAndPostStatusAndDeletedAtIsNull(Integer customerUserId, String postStatus);

    /** OPEN posts whose delivery day is over (delivery_date before today), locked. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CustomerPost p where p.postStatus = 'OPEN' and p.deliveryDate < :today "
            + "and p.deletedAt is null")
    List<CustomerPost> findOpenDueBefore(@Param("today") LocalDate today);
}
