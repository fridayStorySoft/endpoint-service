package com.core.service.scheduler;

import com.core.service.profile.AvailabilityResetService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily at 05:00 by default: drivers set to "ไม่ว่าง" before today go back to "เปิดรับงาน". */
@Component
@RequiredArgsConstructor
public class AvailabilityResetScheduler {

    private final ScheduledTaskRunner runner;
    private final AvailabilityResetService availabilityResetService;

    @Scheduled(cron = "${scheduler.availability-reset.cron:0 0 5 * * *}", zone = "Asia/Bangkok")
    public void trigger() {
        runner.run("availability-reset", availabilityResetService::run);
    }
}
