package com.core.service.customer;

import com.authen.util.JwtUtil;
import com.common.dto.ApiResponse;
import com.core.constant.AccountRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * A CUSTOMER token may call only the customer endpoints, its own profile and the bell — never the owner endpoints
 * (orders, jobs, team, admin, search). The permission table already says so in prod; the security filter is off in
 * dev / local and the owner services do not check the role, so this guard answers 403 in every profile.
 * Other roles are not touched here (the customer services check {@link CustomerAccess} themselves).
 */
@Component
@RequiredArgsConstructor
public class CustomerRoleGuard implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";
    private static final String CORE_API = "/endpoint-core-service/api/";

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER)) {
            return true;
        }
        String role;
        try {
            role = jwtUtil.extractRole(header.substring(BEARER.length()));
        } catch (RuntimeException e) {
            return true; // invalid or expired token — refused elsewhere
        }
        if (!AccountRole.CUSTOMER.equals(role) || allowed(request)) {
            return true;
        }
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(),
                ApiResponse.error(HttpStatus.FORBIDDEN.value(), "ไม่มีสิทธิ์ทำรายการนี้"));
        return false;
    }

    static boolean allowed(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.startsWith(CORE_API + "customer-") || path.startsWith(CORE_API + "notifications")) {
            return true;
        }
        String method = request.getMethod();
        if (path.equals(CORE_API + "reports")) {
            return "POST".equals(method);  // report a delivery problem / comment / review (flow-gap fix 2026-12-12)
        }
        if (path.equals(CORE_API + "profile/me/reviews")) {
            return "GET".equals(method);   // my received reviews (docs/task/enhanment/review/design.md)
        }
        return path.equals(CORE_API + "profile/me") && ("GET".equals(method) || "PUT".equals(method));
    }
}
