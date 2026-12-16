package com.core.repository;

import com.core.entity.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UserProfileRepository extends JpaRepository<UserProfile, Integer> {

    /**
     * "ไม่ว่าง" is for today only: every BUSY driver set before :before goes back to AVAILABLE ("ปิดรับงาน" stays).
     * Returns the number of profiles changed.
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update UserProfile p set p.availabilityStatus = :available, "
            + "p.availabilityUpdatedAt = :now where p.availabilityStatus = :busy "
            + "and (p.availabilityUpdatedAt is null or p.availabilityUpdatedAt < :before)")
    int resetBusy(@org.springframework.data.repository.query.Param("busy") String busy,
                  @org.springframework.data.repository.query.Param("available") String available,
                  @org.springframework.data.repository.query.Param("before") java.time.LocalDateTime before,
                  @org.springframework.data.repository.query.Param("now") java.time.LocalDateTime now);
}
