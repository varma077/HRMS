package com.hrms.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

class ProductionConfigValidatorTest {

    @Test
    void allowsDefaultsInLocalProfileAndSetsIstTimezone() {
        MockEnvironment env = new MockEnvironment();
        ProductionConfigValidator validator = new ProductionConfigValidator(
                env,
                ProductionConfigValidator.DEFAULT_DEV_JWT_SECRET,
                "local",
                ProductionConfigValidator.DEFAULT_LOCAL_BUCKET,
                "Asia/Kolkata",
                false
        );

        assertDoesNotThrow(validator::afterPropertiesSet);
        assertEquals("Asia/Kolkata", TimeZone.getDefault().getID());
    }

    @Test
    void failsFastInCloudProfileWhenJwtSecretIsDefault() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("cloud");
        ProductionConfigValidator validator = new ProductionConfigValidator(
                env,
                ProductionConfigValidator.DEFAULT_DEV_JWT_SECRET,
                "s3",
                "hrms-prod-uploads",
                "Asia/Kolkata",
                false
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, validator::afterPropertiesSet);
        assertTrue(ex.getMessage().contains("JWT_SECRET"));
    }

    @Test
    void failsFastInProdProfileWhenStorageIsLocalOrBucketIsDefault() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        ProductionConfigValidator validator = new ProductionConfigValidator(
                env,
                "a-very-strong-production-jwt-secret-key-at-least-32-bytes",
                "local",
                ProductionConfigValidator.DEFAULT_LOCAL_BUCKET,
                "Asia/Kolkata",
                false
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, validator::afterPropertiesSet);
        assertTrue(ex.getMessage().contains("APP_STORAGE_TYPE"));
        assertTrue(ex.getMessage().contains("AWS_S3_BUCKET_NAME"));
    }

    @Test
    void failsFastInEcsEvenWithoutSpringProfile() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("ECS_CONTAINER_METADATA_URI_V4", "http://169.254.170.2/v4/test");
        ProductionConfigValidator validator = new ProductionConfigValidator(
                env,
                ProductionConfigValidator.DEFAULT_DEV_JWT_SECRET,
                "s3",
                "hrms-prod-uploads",
                "Asia/Kolkata",
                false
        );

        assertThrows(IllegalStateException.class, validator::afterPropertiesSet);
    }

    @Test
    void passesInProdProfileWhenValidSettingsProvided() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        ProductionConfigValidator validator = new ProductionConfigValidator(
                env,
                "a-very-strong-production-jwt-secret-key-at-least-32-bytes",
                "s3",
                "hrms-prod-uploads",
                "Asia/Kolkata",
                false
        );

        assertDoesNotThrow(validator::afterPropertiesSet);
    }
}