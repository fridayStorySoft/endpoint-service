package com.core.service.scheduler;

import com.core.service.customer.CustomerPostService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily at 00:05 by default: OPEN customer posts whose delivery day is over → EXPIRED + POST_EXPIRED notification
 * (new-menu-customers design §4, Q7 "สิ้นวันส่ง").
 */
@Component
@RequiredArgsConstructor
public class CustomerPostExpiryScheduler {

    private final ScheduledTaskRunner runner;
    private final CustomerPostService customerPostService;

    @Scheduled(cron = "${scheduler.customer-post-expiry.cron:0 5 0 * * *}", zone = "Asia/Bangkok")
    public void trigger() {
        runner.run("customer-post-expiry", customerPostService::expireOverdue);
    }
}
