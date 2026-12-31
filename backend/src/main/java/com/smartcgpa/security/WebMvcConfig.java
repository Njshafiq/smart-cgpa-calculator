package com.smartcgpa.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final EndpointRateLimitInterceptor endpointRateLimitInterceptor;

    public WebMvcConfig(EndpointRateLimitInterceptor endpointRateLimitInterceptor) {
        this.endpointRateLimitInterceptor = endpointRateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(endpointRateLimitInterceptor)
                .addPathPatterns(
                        "/api/auth/login",
                        "/api/auth/register",
                        "/api/auth/google",
                        "/api/auth/forgot-password",
                        "/api/auth/reset-password",
                        "/api/marksheet/upload",
                        "/api/marksheet/parse-guest"
                );
    }
}

