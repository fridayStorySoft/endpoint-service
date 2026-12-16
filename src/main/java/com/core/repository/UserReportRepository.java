package com.core.repository;

import com.core.entity.UserReport;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserReportRepository extends JpaRepository<UserReport, Long> {

    Optional<UserReport> findByReportTypeAndTargetIdAndReporterUserIdAndReportStatus(String reportType, Long targetId,
                                                                                    Integer reporterUserId, String reportStatus);

    /** Admin list: one status (null = every status), newest first. */
    @Query("select r from UserReport r where (:status is null or r.reportStatus = :status) "
            + "order by r.createdAt desc, r.reportId desc")
    List<UserReport> findForAdmin(@Param("status") String status, Pageable pageable);

    long countByReportStatus(String reportStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from UserReport r where r.reportId = :id")
    Optional<UserReport> findForUpdate(@Param("id") Long id);

    /** The reporter's open reports of one type on these targets — e.g. the customer's open delivery reports. */
    @Query("select r.targetId from UserReport r where r.reportType = :type and r.reporterUserId = :reporterId "
            + "and r.reportStatus = 'OPEN' and r.targetId in :targetIds")
    List<Long> findOpenTargets(@Param("type") String type, @Param("reporterId") Integer reporterId,
                               @Param("targetIds") Collection<Long> targetIds);
}
