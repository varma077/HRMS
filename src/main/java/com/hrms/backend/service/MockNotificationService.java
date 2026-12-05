package com.hrms.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MockNotificationService implements NotificationService {

    private static final Logger log =
            LoggerFactory.getLogger(MockNotificationService.class);

    @Override
    public void sendEmail(String recipient, String subject, String message) {

        log.info("========== LOCAL EMAIL MOCK ==========");
        log.info("To: {}", recipient);
        log.info("Subject: {}", subject);
        log.info("Message: {}", message);
        log.info("Email notification mocked successfully.");
        log.info("=====================================");
    }

    @Override
    public void sendSms(String phoneNumber, String message) {

        log.info("========== LOCAL SMS MOCK ==========");
        log.info("Phone Number: {}", phoneNumber);
        log.info("Message: {}", message);
        log.info("SMS notification mocked successfully.");
        log.info("===================================");
    }
}