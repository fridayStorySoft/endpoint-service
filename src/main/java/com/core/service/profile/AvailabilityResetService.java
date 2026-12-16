package com.core.service.profile;

import com.core.constant.DriverAvailability;
import com.core.repository.UserProfileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * A driver's "ไม่ว่าง" lasts for the day it was set (flow-gap fix 2026-12-12): the morning run puts every BUSY
 * driver back to "เปิดรับงาน". "ปิดรับงาน" (OFF) is a deliberate stop and stays until the driver changes it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AvailabilityResetService {

    private final UserProfileRepository profiles;
    private final Clock clock;

    @Transactional
    public int run() {
        LocalDateTime now = LocalDateTime.now(clock);
        // set before today's start = yesterday or earlier; set after midnight (e.g. 04:30) counts for today
        int changed = profiles.resetBusy(DriverAvailability.BUSY, DriverAvailability.AVAILABLE,
                now.toLocalDate().atStartOfDay(), now);
        log.info("Driver availability reset: {} BUSY driver(s) back to AVAILABLE", changed);
        return changed;
    }
}
