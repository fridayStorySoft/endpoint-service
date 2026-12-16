package com.core.constant;

/**
 * Profile picture frame by finished work (profile.md): BRONZE 0–4 (new accounts too), SILVER 5–19, GOLD 20+.
 * Finished work per role is counted in {@code User.finishedJobCount}.
 */
public final class ProfileFrame {

    public static final String BRONZE = "BRONZE";
    public static final String SILVER = "SILVER";
    public static final String GOLD = "GOLD";

    public static final int SILVER_FROM = 5;
    public static final int GOLD_FROM = 20;

    public static String of(Long finishedJobs) {
        long count = finishedJobs == null ? 0 : finishedJobs;
        if (count >= GOLD_FROM) return GOLD;
        if (count >= SILVER_FROM) return SILVER;
        return BRONZE;
    }

    private ProfileFrame() {
    }
}
