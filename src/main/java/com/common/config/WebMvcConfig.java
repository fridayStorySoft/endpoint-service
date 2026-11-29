package com.common.config;

import com.core.service.customer.CustomerRoleGuard;
import com.core.service.profile.LastSeenInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final LastSeenInterceptor lastSeenInterceptor;
    private final CustomerRoleGuard customerRoleGuard;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(lastSeenInterceptor).addPathPatterns("/endpoint-core-service/**");
        // บัญชีลูกค้าเรียกได้เฉพาะ API ลูกค้า / โปรไฟล์ / กระดิ่ง (master data อ่านได้ — สิทธิ์ใน permissions-customer-data.sql)
        registry.addInterceptor(customerRoleGuard)
                .addPathPatterns("/endpoint-core-service/**", "/endpoint-search-service/**");
    }
}
