package com.hrms.backend.service;

public interface NotificationService {

    void sendEmail(String recipient, String subject, String message);

    void sendSms(String phoneNumber, String message);
}