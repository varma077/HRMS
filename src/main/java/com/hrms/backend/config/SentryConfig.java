package com.hrms.backend.config;

import io.sentry.Sentry;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

@Configuration
public class SentryConfig {

    private static final Logger log = LoggerFactory.getLogger(SentryConfig.class);

    @Value("${sentry.dsn:}")
    private String sentryDsn;

    @Value("${sentry.release:local}")
    private String sentryRelease;

    @Value("${sentry.environment:production}")
    private String sentryEnvironment;

    @PostConstruct
    public void initSentry() {
        if (sentryDsn == null || sentryDsn.isBlank()) {
            log.info("SENTRY_DSN is not set; Sentry error reporting is disabled.");
            return;
        }
        Sentry.init(options -> {
            options.setDsn(sentryDsn.trim());
            options.setRelease(sentryRelease);
            options.setEnvironment(sentryEnvironment);
        });
        log.info("Sentry initialized (release={}, environment={}).", sentryRelease, sentryEnvironment);
    }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    HandlerExceptionResolver sentryExceptionReporter() {
        return new HandlerExceptionResolver() {
            @Override
            public ModelAndView resolveException(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    Object handler,
                    Exception ex) {
                if (Sentry.isEnabled()) {
                    String requestId = MDC.get(RequestIdFilter.MDC_KEY);
                    Sentry.withScope(scope -> {
                        if (requestId != null) {
                            scope.setTag(RequestIdFilter.MDC_KEY, requestId);
                        }
                        scope.setTag("http.method", request.getMethod());
                        scope.setTag("http.path", request.getRequestURI());
                        Sentry.captureException(ex);
                    });
                }
                return null; // delegate to standard Spring / GlobalExceptionHandler
            }
        };
    }
}