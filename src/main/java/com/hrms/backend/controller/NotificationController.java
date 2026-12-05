
package com.hrms.backend.controller;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.hrms.backend.service.EmailService;

@RestController
@RequestMapping("/api/v1/notifications")
@CrossOrigin(origins = "*")
public class NotificationController {

    @Autowired
    private EmailService emailService;

    @PostMapping("/test-email")
    public ResponseEntity<String> sendTestEmail(@RequestBody Map<String, String> payload) {
        String toAddress = payload.get("email");
        String templateName = payload.get("template");
        String templateData = payload.get("templateData"); 

        String messageId = emailService.sendTemplatedEmail(toAddress, templateName, templateData);
        return ResponseEntity.ok("Email successfully triggered! SES Message ID: " + messageId);
    }

    @PostMapping("/test-email-mock")
    public ResponseEntity<String> sendMockEmail(@RequestBody Map<String, String> payload) {

        String recipient = payload.get("email");
        String subject = payload.get("subject");
        String message = payload.get("message");

        if (recipient == null || recipient.isBlank()) {
            return ResponseEntity.badRequest()
                    .body("Email address is required");
        }

        if (subject == null || subject.isBlank()) {
            return ResponseEntity.badRequest()
                    .body("Subject is required");
        }

        if (message == null || message.isBlank()) {
            return ResponseEntity.badRequest()
                    .body("Message is required");
        }

        emailService.sendTemplatedEmail(
                recipient,
                subject,
                message
        );

        return ResponseEntity.ok(
                "Email notification mocked successfully"
        );
    }
}
