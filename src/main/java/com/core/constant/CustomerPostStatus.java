package com.core.constant;

/**
 * Values of {@code customer_posts.post_status} (docs/task/enhanment/new-menu-customers/design.md §4).
 * OPEN → CANCELLED (customer) / EXPIRED (scheduler) / ACCEPTED (matched with an owner, an order is made) →
 * IN_PROGRESS → COMPLETED, following that order (CustomerPostOrderSync — customer-owner-sync/design.md §7).
 */
public final class CustomerPostStatus {

    // โพสแล้ว ยังไม่มีเจ้าของรถรับ — แก้ / ยกเลิกได้
    public static final String OPEN = "OPEN";
    // เจ้าของรถได้งานแล้ว (มี order แล้ว ยังไม่ออกรถ)
    public static final String ACCEPTED = "ACCEPTED";
    // order ของโพสนี้ออกรถแล้ว
    public static final String IN_PROGRESS = "IN_PROGRESS";
    // ส่งสำเร็จ
    public static final String COMPLETED = "COMPLETED";
    // เลยวันส่งแล้วยังไม่มีใครรับ — ระบบปิดเอง (CustomerPostExpiryScheduler)
    public static final String EXPIRED = "EXPIRED";
    // ลูกค้ายกเลิกเอง
    public static final String CANCELLED = "CANCELLED";
    // เจ้าของรถยกเลิก / ส่งไม่สำเร็จ หลังเลยวันส่งแล้ว
    public static final String FAILED = "FAILED";

    private CustomerPostStatus() {
    }
}
