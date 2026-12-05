package com.hrms.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

@Component
public class ProductionConfigValidator implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ProductionConfigValidator.class);

    static final String DEFAULT_DEV_JWT_SECRET = "dev-local-jwt-key-0000000000000000";
    static final String DEFAULT_LOCAL_BUCKET = "local-test-bucket";
    private static final int MIN_JWT_SECRET_BYTES = 32;

    private final Environment environment;
    private final String jwtSecret;
    private final String storageType;
    private final String s3BucketName;
    private final String appTimezone;
    private final boolean failFast;

    public ProductionConfigValidator(
            Environment environment,
            @Value("${jwt.secret:}") String jwtSecret,
            @Value("${app.storage.type:local}") String storageType,
            @Value("${aws.s3.bucket-name:}") String s3BucketName,
            @Value("${app.timezone:Asia/Kolkata}") String appTimezone,
            @Value("${app.config.fail-fast:false}") boolean failFast
    ) {
        this.environment = environment;
        this.jwtSecret = jwtSecret;
        this.storageType = storageType;
        this.s3BucketName = s3BucketName;
        this.appTimezone = appTimezone;
        this.failFast = failFast;
    }

    @Override
    public void afterPropertiesSet() {
        ZoneId zoneId = ZoneId.of(appTimezone);
        TimeZone.setDefault(TimeZone.getTimeZone(zoneId));
        log.info("Configured JVM default timezone to {}", zoneId);

        if (!isCloudEnforcementEnabled()) {
            return;
        }

        List<String> errors = new ArrayList<>();

        if (jwtSecret == null || jwtSecret.isBlank()
                || DEFAULT_DEV_JWT_SECRET.equals(jwtSecret.trim())
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < MIN_JWT_SECRET_BYTES) {
            errors.add("JWT_SECRET must be set to a non-default secret of at least 32 bytes in cloud environments.");
        }

        if (storageType == null || "local".equalsIgnoreCase(storageType.trim())) {
            errors.add("APP_STORAGE_TYPE cannot be 'local' in cloud environments (expected 's3').");
        }

        if (s3BucketName == null || s3BucketName.isBlank()
                || DEFAULT_LOCAL_BUCKET.equalsIgnoreCase(s3BucketName.trim())) {
            errors.add("AWS_S3_BUCKET_NAME must be set to a real S3 bucket (not '" + DEFAULT_LOCAL_BUCKET + "') in cloud environments.");
        }

        if (!errors.isEmpty()) {
            throw new IllegalStateException("Cloud fail-fast configuration check failed:\n - " + String.join("\n - ", errors));
        }

        log.info("Cloud configuration fail-fast validation passed.");
    }

    private boolean isCloudEnforcementEnabled() {
        if (failFast) {
            return true;
        }
        String ecsMetadataUri = environment.getProperty("ECS_CONTAINER_METADATA_URI_V4");
        if (ecsMetadataUri != null && !ecsMetadataUri.isBlank()) {
            return true;
        }
        return Arrays.stream(environment.getActiveProfiles())
                .map(p -> p.toLowerCase(Locale.ROOT))
                .anyMatch(p -> p.equals("cloud") || p.equals("prod") || p.equals("production") || p.equals("staging") || p.equals("aws"));
    }
}