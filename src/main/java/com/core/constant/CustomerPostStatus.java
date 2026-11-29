package com.core.constant;

/**
 * Values of {@code customer_posts.post_status} (docs/task/enhanment/new-menu-customers/design.md §4).
 * Used now: {@link #OPEN} → {@link #CANCELLED} (customer) / {@link #EXPIRED} (scheduler). The other values are
 * reserved for the owner-side integration.
 */
public final class CustomerPostStatus {

    // โพสแล้ว ยังไม่มีเจ้าของรถรับ — แก้ / ยกเลิกได้
    public static final String OPEN = "OPEN";
    // PLANNED (integrate): เจ้าของรถรับงานแล้ว
    public static final String ACCEPTED = "ACCEPTED";
    // PLANNED (integrate): งานของเจ้าของรถที่มีโพสนี้เริ่มแล้ว
    public static final String IN_PROGRESS = "IN_PROGRESS";
    // PLANNED (integrate): ส่งสำเร็จ
    public static final String COMPLETED = "COMPLETED";
    // เลยวันส่งแล้วยังไม่มีใครรับ — ระบบปิดเอง (CustomerPostExpiryScheduler)
    public static final String EXPIRED = "EXPIRED";
    // ลูกค้ายกเลิกเอง
    public static final String CANCELLED = "CANCELLED";

    private CustomerPostStatus() {
    }
}
