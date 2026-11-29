package com.core.repository;

import com.core.entity.CustomerPlace;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CustomerPlaceRepository extends JpaRepository<CustomerPlace, Long> {

    /** Saved places of this user, last used first (never used = by creation). */
    @Query("select p from CustomerPlace p where p.userId = :userId and p.deletedAt is null "
            + "order by coalesce(p.lastUsedAt, p.createdAt) desc, p.placeId desc")
    List<CustomerPlace> findMine(@Param("userId") Integer userId);

    @Query("select p from CustomerPlace p where p.placeId = :placeId and p.userId = :userId and p.deletedAt is null")
    Optional<CustomerPlace> findMine(@Param("placeId") Long placeId, @Param("userId") Integer userId);

    long countByUserIdAndDeletedAtIsNull(Integer userId);
}
