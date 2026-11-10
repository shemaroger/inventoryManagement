package com.company.tai.config;

import com.company.tai.common.config.AuditLoggingInterceptor;
import com.company.tai.common.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// CORS is configured once, in SecurityConfig.corsConfigurationSource().
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final AuditService auditService;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AuditLoggingInterceptor(auditService)).addPathPatterns("/api/**");
    }
}
