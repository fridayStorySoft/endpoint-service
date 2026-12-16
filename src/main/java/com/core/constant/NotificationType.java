package com.core.constant;

/**
 * Values of {@code notifications.notification_type}. Free text in the database, so a new type only needs a
 * constant here plus the code that publishes it.
 */
public final class NotificationType {

    public static final String CUSTOMER_DELIVERY_REQUESTED = "CUSTOMER_DELIVERY_REQUESTED";
    public static final String CUSTOMER_DELIVERY_RESPONDED = "CUSTOMER_DELIVERY_RESPONDED";

    // ฟีดโพส + ข้อเสนอ + ผูกโพสกับออเดอร์ (customer-owner-sync/design.md §11)
    // ลูกค้า: คำขอส่งตรงไม่มีคนตอบภายในเวลา — โพสขึ้นฟีดแล้ว
    public static final String CUSTOMER_DELIVERY_EXPIRED = "CUSTOMER_DELIVERY_EXPIRED";
    // เจ้าของรถ: ลูกค้าถอนคำขอส่งตรง
    public static final String CUSTOMER_DELIVERY_WITHDRAWN = "CUSTOMER_DELIVERY_WITHDRAWN";
    // ลูกค้า: มีเจ้าของรถเสนอรับงาน (รวม 1 รายการต่อโพสต่อวัน)
    public static final String POST_OFFER_RECEIVED = "POST_OFFER_RECEIVED";
    // เจ้าของรถ: ลูกค้าเลือกข้อเสนอของคุณ (สร้างออเดอร์แล้ว) / ไม่เลือก / เลือกคนอื่น / แก้โพส
    public static final String POST_OFFER_ACCEPTED = "POST_OFFER_ACCEPTED";
    public static final String POST_OFFER_DECLINED = "POST_OFFER_DECLINED";
    public static final String POST_OFFER_CLOSED = "POST_OFFER_CLOSED";
    // ลูกค้า: สถานะออเดอร์ของโพสเปลี่ยน
    public static final String POST_IN_PROGRESS = "POST_IN_PROGRESS";
    public static final String POST_DELIVERED = "POST_DELIVERED";
    public static final String POST_RESCHEDULED = "POST_RESCHEDULED";
    public static final String POST_RELEASED = "POST_RELEASED";
    public static final String POST_FAILED = "POST_FAILED";
    public static final String POST_CANCEL_REJECTED = "POST_CANCEL_REJECTED";
    // เจ้าของรถ: ลูกค้ายกเลิกโพสที่ได้งานไปแล้ว (ก่อนออกรถ)
    public static final String CUSTOMER_POST_CANCELLED = "CUSTOMER_POST_CANCELLED";

    // งาน (job) ที่นัดส่งพรุ่งนี้ และยังไม่ออกรถ
    public static final String JOB_DUE_TOMORROW = "JOB_DUE_TOMORROW";

    // เจ้าของ: order ที่ยังไม่ได้จัดเข้างาน ใกล้ถึงวันนัดส่ง (≤ 7 วัน) — รวม 1 รายการต่อวัน กดแล้วไปรายการ order ที่กรองไว้
    public static final String ORDER_DUE_SOON = "ORDER_DUE_SOON";

    // ทีม (design roleAndPermission §6.6) — กดแล้วไปหน้าทีม
    // คนส่ง: ถูกเจ้าของเชิญเข้าทีม
    public static final String TEAM_INVITED = "TEAM_INVITED";
    // เจ้าของ: คนส่งตอบรับคำเชิญ
    public static final String TEAM_INVITE_ACCEPTED = "TEAM_INVITE_ACCEPTED";
    // เจ้าของ: คนส่งปฏิเสธคำเชิญ
    public static final String TEAM_INVITE_DECLINED = "TEAM_INVITE_DECLINED";
    // คนส่ง: ถูกเจ้าของนำออกจากทีม
    public static final String TEAM_REMOVED = "TEAM_REMOVED";
    // เจ้าของ: คนส่งออกจากทีมเอง
    public static final String TEAM_MEMBER_LEFT = "TEAM_MEMBER_LEFT";

    // คนส่ง: ได้รับมอบหมายงาน — กดแล้วเปิดงาน · ไม่สร้างแล้วตั้งแต่มีคำขอรับงาน (แทนด้วย JOB_REQUESTED) แต่ของเก่ายังแสดงได้
    public static final String JOB_ASSIGNED = "JOB_ASSIGNED";

    // คำขอรับงาน (design assignConfirm §5)
    // คนส่ง: เจ้าของขอให้รับงาน — กดแล้วไปรายการงาน ส่วน "รอตอบรับ"
    public static final String JOB_REQUESTED = "JOB_REQUESTED";
    // เจ้าของ: คนส่งรับงานแล้ว — กดแล้วเปิดงาน
    public static final String JOB_REQUEST_ACCEPTED = "JOB_REQUEST_ACCEPTED";
    // เจ้าของ: คนส่งปฏิเสธงาน (+ เหตุผล) — กดแล้วเปิดงาน
    public static final String JOB_REQUEST_DECLINED = "JOB_REQUEST_DECLINED";
    // คนส่ง: คำขอถูกยกเลิก (เจ้าของเปลี่ยนคน / ปลด / เริ่มงานเอง / ลบงาน) — กดแล้วไปรายการงาน
    public static final String JOB_REQUEST_CANCELLED = "JOB_REQUEST_CANCELLED";
    // คนส่ง: ถูกปลดจากงาน (เปลี่ยนคนส่ง / ปลด / ลบงาน) — กดแล้วไปหน้าทีม เพราะเปิดงานนั้นไม่ได้แล้ว
    public static final String JOB_UNASSIGNED = "JOB_UNASSIGNED";

    // แจ้งยกเลิกจุดส่ง (driver-risk รอบ 2) — กดแล้วเปิดงาน
    // เจ้าของ: คนส่งแจ้งว่าลูกค้ายกเลิก รออนุมัติ
    public static final String STOP_CANCEL_REQUESTED = "STOP_CANCEL_REQUESTED";
    // คนส่ง: เจ้าของอนุมัติ / ไม่อนุมัติการยกเลิก
    public static final String STOP_CANCEL_APPROVED = "STOP_CANCEL_APPROVED";
    public static final String STOP_CANCEL_REJECTED = "STOP_CANCEL_REJECTED";

    // driver-risk รอบ 3 (ข้อ 16) — กดแล้วเปิดงาน
    // เจ้าของ: คนส่งไม่ตอบคำขอภายในเวลา คำขอหมดอายุ
    public static final String JOB_REQUEST_EXPIRED = "JOB_REQUEST_EXPIRED";
    // เจ้าของ: คนส่งคืนงานที่รับไว้ (ก่อนเริ่มงาน)
    public static final String JOB_RELEASED = "JOB_RELEASED";
    // เจ้าของ + คนส่ง: ถึงวันนัดแล้ว (หลังเวลาที่ตั้งไว้) งานยังไม่เริ่ม
    public static final String JOB_NOT_STARTED = "JOB_NOT_STARTED";
    // เจ้าของ: คนส่งในทีมเข้าสู่ระบบจากเครื่องใหม่ (ข้อ 15) — กดแล้วไปหน้าทีม
    public static final String DRIVER_NEW_DEVICE = "DRIVER_NEW_DEVICE";

    // ลูกค้า: โพสงานเลยวันส่งแล้วไม่มีคนรับ ระบบปิดเอง — กดแล้วไปหน้า "โพสต์ของฉัน" (new-menu-customers design §4)
    public static final String POST_EXPIRED = "POST_EXPIRED";

    // ทุกคน / เจ้าของ / คนส่ง: ประกาศระบบ (ปิดปรับปรุง / กรณีพิเศษ) จากตาราง system_announcements — กดแล้วเปิดดูข้อความเต็ม
    public static final String SYSTEM_ANNOUNCEMENT = "SYSTEM_ANNOUNCEMENT";

    // ---- flow-gap fixes (2026-12-12) ----
    // ลูกค้า / เจ้าของรถ: มีคอมเมนต์ใหม่ในโพส (เก็บ 1 รายการที่ยังไม่อ่านต่อโพส) — กดแล้วเปิดโพส
    public static final String POST_COMMENT = "POST_COMMENT";
    // ลูกค้า: เจ้าของรถจัดออเดอร์ของโพสเข้างาน / เปลี่ยนวันงาน → นัดส่งวันที่ใหม่ — กดแล้วเปิดโพส
    public static final String POST_SCHEDULED = "POST_SCHEDULED";
    // ลูกค้า: อย่าลืมให้คะแนนเจ้าของรถ (วันถัดจากวันที่ส่งเสร็จ) — กดแล้วเปิดโพส
    public static final String REVIEW_REMINDER = "REVIEW_REMINDER";
    // ทุกบทบาท: ได้รับรีวิวใหม่ — กดแล้วไปโปรไฟล์ (รีวิวของฉัน)
    public static final String REVIEW_RECEIVED = "REVIEW_RECEIVED";
    // ลูกค้า: เจ้าของรถที่รับงาน / ที่ส่งคำขอไป ไม่พร้อมแล้ว (บัญชีถูกปิด / ลบ) — กดแล้วเปิดโพส
    public static final String CARRIER_UNAVAILABLE = "CARRIER_UNAVAILABLE";
    // ผู้ดูแลระบบ: มีรายงานปัญหาใหม่ — กดแล้วไปเมนูรายงาน
    public static final String REPORT_CREATED = "REPORT_CREATED";
    // ผู้รายงาน: ผู้ดูแลระบบปิดเรื่องที่รายงานแล้ว (+ หมายเหตุ)
    public static final String REPORT_CLOSED = "REPORT_CLOSED";
    // เจ้าของรถ: ลูกค้าแจ้งว่ายังไม่ได้รับของ / มีปัญหากับงานที่ส่งแล้ว — กดแล้วไปรายการออเดอร์
    public static final String DELIVERY_DISPUTED = "DELIVERY_DISPUTED";
    // ลูกค้า: ผู้ดูแลระบบปิดโพสที่ถูกรายงาน
    public static final String POST_CLOSED_BY_ADMIN = "POST_CLOSED_BY_ADMIN";

    private NotificationType() {
    }
}
