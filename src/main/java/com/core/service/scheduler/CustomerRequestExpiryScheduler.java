package com.core.service.scheduler;

import com.core.service.customer.CustomerDeliveryRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every 10 minutes by default: direct requests nobody answered within 24 hours / by 08:00 of the delivery day →
 * EXPIRED, so the post shows in the owners' feed (customer-owner-sync/design.md §9).
 */
@Component
@RequiredArgsConstructor
public class CustomerRequestExpiryScheduler {

    private final ScheduledTaskRunner runner;
    private final CustomerDeliveryRequestService customerDeliveryRequestService;

    @Scheduled(cron = "${scheduler.customer-request-expiry.cron:0 */10 * * * *}", zone = "Asia/Bangkok")
    public void trigger() {
        runner.run("customer-request-expiry", customerDeliveryRequestService::expireUnanswered);
    }
}
