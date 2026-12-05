package com.hrms.backend.controller;

import java.time.LocalDate;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.hrms.backend.entity.Holiday;
import com.hrms.backend.repository.UserRepository;
import com.hrms.backend.service.HolidayCalendarService;

@RestController
@RequestMapping("/api/v1")
@CrossOrigin(originPatterns = "*")
public class HolidayController {

    private final HolidayCalendarService holidayCalendarService;
    private final UserRepository userRepository;

    public HolidayController(
            HolidayCalendarService holidayCalendarService,
            UserRepository userRepository) {
        this.holidayCalendarService = holidayCalendarService;
        this.userRepository = userRepository;
    }

    // GET /api/v1/holidays?year=2026
    @GetMapping("/holidays")
    public ResponseEntity<?> getHolidaysForYear(
            @RequestParam(required = false) Integer year) {

        if (year != null && (year < 1900 || year > 9999)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message",
                            "year must be between 1900 and 9999"));
        }

        int targetYear = (year == null) ? Year.now().getValue() : year;

        List<Map<String, Object>> holidays = holidayCalendarService
                .getActiveHolidaysForYear(targetYear)
                .stream()
                .map(this::toResponse)
                .toList();

        return ResponseEntity.ok(holidays);
    }

    // Organization-specific holiday calendar
    @GetMapping("/organizations/{organizationId}/holidays")
    public ResponseEntity<?> getOrganizationHolidays(
            @PathVariable Long organizationId,
            @RequestParam(required = false) Integer year) {

        if (year != null && (year < 1900 || year > 9999)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message",
                            "year must be between 1900 and 9999"));
        }

        int targetYear = (year == null) ? Year.now().getValue() : year;

        List<Map<String, Object>> holidays = holidayCalendarService
                .getOrganizationHolidaysForYear(organizationId, targetYear)
                .stream()
                .map(this::toResponse)
                .toList();

        return ResponseEntity.ok(holidays);
    }

    @PostMapping("/organizations/{organizationId}/holidays")
    public ResponseEntity<?> createHoliday(
            @PathVariable Long organizationId,
            @RequestBody HolidayRequest request,
            Authentication auth) {

        if (!isAdmin(auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message",
                            "Only HR Admin or Super Admin can manage company holidays"));
        }

        try {
            Holiday saved = holidayCalendarService.createHoliday(
                    organizationId,
                    request.getHolidayDate(),
                    request.getName());

            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(toResponse(saved));

        } catch (IllegalArgumentException ex) {
            HttpStatus status = "Organization not found".equals(ex.getMessage())
                    ? HttpStatus.NOT_FOUND
                    : HttpStatus.BAD_REQUEST;

            return ResponseEntity.status(status)
                    .body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/holidays/{holidayId}")
    public ResponseEntity<?> updateHoliday(
            @PathVariable Long holidayId,
            @RequestBody HolidayRequest request,
            Authentication auth) {

        if (!isAdmin(auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message",
                            "Only HR Admin or Super Admin can manage company holidays"));
        }

        try {
            Holiday updated = holidayCalendarService.updateHoliday(
                    holidayId,
                    request.getHolidayDate(),
                    request.getName(),
                    request.getActive());

            return ResponseEntity.ok(toResponse(updated));

        } catch (IllegalArgumentException ex) {
            HttpStatus status = "Holiday not found".equals(ex.getMessage())
                    ? HttpStatus.NOT_FOUND
                    : HttpStatus.BAD_REQUEST;

            return ResponseEntity.status(status)
                    .body(Map.of("message", ex.getMessage()));
        }
    }

    // Soft-delete: preserve historical records while excluding the holiday
    // from calculations.
    @DeleteMapping("/holidays/{holidayId}")
    public ResponseEntity<?> deactivateHoliday(
            @PathVariable Long holidayId,
            Authentication auth) {

        if (!isAdmin(auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message",
                            "Only HR Admin or Super Admin can manage company holidays"));
        }

        try {
            holidayCalendarService.deactivateHoliday(holidayId);

            return ResponseEntity.ok(Map.of(
                    "message", "Holiday deactivated successfully"));

        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", ex.getMessage()));
        }
    }

    private boolean isAdmin(Authentication auth) {
        if (auth == null) {
            return false;
        }

        return userRepository.findByEmail(auth.getName())
                .map(user -> user.getRole() != null
                        && ("SUPER_ADMIN".equals(user.getRole().getName())
                        || "HR_ADMIN".equals(user.getRole().getName())))
                .orElse(false);
    }

    private Map<String, Object> toResponse(Holiday holiday) {
        Map<String, Object> response = new LinkedHashMap<>();

        response.put("id", holiday.getId());
        response.put("organizationId",
                holiday.getOrganization() == null
                        ? null
                        : holiday.getOrganization().getId());
        response.put("holidayDate", holiday.getHolidayDate());
        response.put("name", holiday.getName());
        response.put("active", holiday.isActive());

        return response;
    }

    public static class HolidayRequest {

        private LocalDate holidayDate;
        private String name;
        private Boolean active;

        public LocalDate getHolidayDate() {
            return holidayDate;
        }

        public void setHolidayDate(LocalDate holidayDate) {
            this.holidayDate = holidayDate;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Boolean getActive() {
            return active;
        }

        public void setActive(Boolean active) {
            this.active = active;
        }
    }
}