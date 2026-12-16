package com.core.constant;

import java.util.Set;

/**
 * Choices of a customer post and of the posting defaults (CHECK constraints in db/alter-add-customer-posts.sql).
 */
public final class CustomerPostOptions {

    // ต้องใช้รถแบบไหน — ANY = ไม่แน่ใจ (ค่าเริ่มต้น)
    public static final String VEHICLE_ANY = "ANY";
    public static final Set<String> VEHICLE_SIZES = Set.of("MOTORCYCLE", "PICKUP", "TRUCK", VEHICLE_ANY);

    public static final Set<String> ITEM_CATEGORIES = Set.of(
            "SACK", "FOOD", "APPLIANCE", "HARDWARE", "DOCUMENT", "APPAREL", "PLANT", "PARCEL");

    // ช่วงเวลา — เช้า 06–12 / บ่าย 12–17 / เย็น 17–20 / ANY = เวลาไหนก็ได้ (ค่าเริ่มต้น)
    public static final String TIME_ANY = "ANY";
    public static final Set<String> TIME_WINDOWS = Set.of("MORNING", "AFTERNOON", "EVENING", TIME_ANY);
    // โพสเลือก "ระบุเวลา" ได้อีกแบบ (deliveryTime) — ไม่ใช้เป็นค่าเริ่มต้นในเมนูจัดการ
    public static final String TIME_EXACT = "EXACT";
    public static final Set<String> POST_TIME_WINDOWS = Set.of("MORNING", "AFTERNOON", "EVENING", TIME_ANY, TIME_EXACT);

    // ค่าเริ่มต้น "รับของที่" — HOME = ที่อยู่ประจำในโปรไฟล์ · PLACE = ที่อยู่ที่บันทึกไว้ · ASK = ถามทุกครั้ง
    public static final String PICKUP_HOME = "HOME";
    public static final String PICKUP_PLACE = "PLACE";
    public static final String PICKUP_ASK = "ASK";
    public static final Set<String> DEFAULT_PICKUPS = Set.of(PICKUP_HOME, PICKUP_PLACE, PICKUP_ASK);

    // วันส่งเลือกได้ วันนี้ … +30 วัน
    public static final int MAX_DAYS_AHEAD = 30;
    // โพสที่ยังรอคนรับพร้อมกันได้ไม่เกิน (กันสแปม — design.md Q15)
    public static final int MAX_OPEN_POSTS = 10;
    // ที่อยู่ที่บันทึกไว้ไม่เกินต่อคน
    public static final int MAX_PLACES = 20;

    private CustomerPostOptions() {
    }
}
