package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.PermissionDeniedException;
import com.core.constant.AccountRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The customer endpoints are for role CUSTOMER only. The permission table guards them in prod, but the security
 * filter is off in dev / local — every customer service method checks here too (like TeamService.requireOwner).
 */
@Component
@RequiredArgsConstructor
public class CustomerAccess {

    static final String CUSTOMER_ONLY = "สำหรับบัญชีลูกค้าเท่านั้น";

    private final UserRepository userRepository;

    public User requireCustomer(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new PermissionDeniedException(CUSTOMER_ONLY));
        if (!isCustomer(user)) {
            throw new PermissionDeniedException(CUSTOMER_ONLY);
        }
        return user;
    }

    public static boolean isCustomer(User user) {
        return user != null && user.getRole() != null && AccountRole.CUSTOMER.equals(user.getRole().getRoleName());
    }
}
