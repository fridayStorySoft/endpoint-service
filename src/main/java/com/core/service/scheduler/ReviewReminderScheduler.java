package com.core.service.scheduler;

import com.core.service.notification.reminder.ReviewReminderService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily at 10:00 by default: remind customers to rate the owner of a delivered post (once per post). */
@Component
@RequiredArgsConstructor
public class ReviewReminderScheduler {

    private final ScheduledTaskRunner runner;
    private final ReviewReminderService reviewReminderService;

    @Scheduled(cron = "${scheduler.review-reminder.cron:0 0 10 * * *}", zone = "Asia/Bangkok")
    public void trigger() {
        runner.run("review-reminder", reviewReminderService::run);
    }
}
