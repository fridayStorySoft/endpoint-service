package com.core.constant;

/**
 * System roles ({@code roles.role_name}) the core service makes decisions on. Every role other than
 * {@link #DRIVER}, {@link #ADMIN} and {@link #CUSTOMER} is an owner account (creates orders and jobs).
 */
public final class AccountRole {

    // บัญชีคนส่ง — ไม่มีเมนูออเดอร์ ทำได้เฉพาะงานที่ถูก assign
    public static final String DRIVER = "DRIVER";

    // ผู้ดูแลระบบ — เห็นเฉพาะเมนูผู้ดูแลระบบ (admin.md) · สิทธิ์ endpoint: db/permissions-admin-data.sql
    public static final String ADMIN = "ADMIN";

    // ลูกค้า — โพสงานหาคนมาส่งของ ไม่มีออเดอร์ / งาน / ทีม (docs/task/enhanment/new-menu-customers/design.md)
    // สิทธิ์ endpoint: db/permissions-customer-data.sql · กันใน service ด้วย CustomerRoleGuard + CustomerAccess
    public static final String CUSTOMER = "CUSTOMER";

    public static boolean isOwner(String role) {
        return role != null && !DRIVER.equals(role) && !ADMIN.equals(role) && !CUSTOMER.equals(role);
    }

    private AccountRole() {
    }
}
