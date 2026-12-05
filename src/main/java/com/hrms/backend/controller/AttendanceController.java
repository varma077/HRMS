package com.hrms.backend.controller;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.io.IOException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.hrms.backend.dto.DailyAttendanceResponse;
import com.hrms.backend.entity.Attendance;
import com.hrms.backend.entity.Employee;
import com.hrms.backend.repository.AttendanceRepository;
import com.hrms.backend.repository.EmployeeRepository;
import com.hrms.backend.service.AttendanceCalculationService;
import com.hrms.backend.service.MonthlyAttendanceExcelExportService;

@RestController
@RequestMapping("/api/v1/attendance")
@CrossOrigin(originPatterns = "*")
@Tag(name = "Attendance", description = "Employee attendance management APIs")
public class AttendanceController {

    private final AttendanceRepository attendanceRepository;
    private final EmployeeRepository employeeRepository;
    private final AttendanceCalculationService calculationService;
    private final StringRedisTemplate redisTemplate;
    private final MonthlyAttendanceExcelExportService excelExportService;

    public AttendanceController(
            AttendanceRepository attendanceRepository,
            EmployeeRepository employeeRepository,
            AttendanceCalculationService calculationService,
            StringRedisTemplate redisTemplate,
            MonthlyAttendanceExcelExportService excelExportService) {

        this.attendanceRepository = attendanceRepository;
        this.employeeRepository = employeeRepository;
        this.calculationService = calculationService;
        this.redisTemplate = redisTemplate;
        this.excelExportService = excelExportService;
    }

    // Helper method to convert Entity to DTO
    private DailyAttendanceResponse mapToResponse(Attendance att) {

        String empName = att.getEmployee().getFirstName() + " "
                + att.getEmployee().getLastName();

        String deptName = att.getEmployee().getDepartment() != null
                ? att.getEmployee().getDepartment()
                : "General";

        return new DailyAttendanceResponse(
                att.getId(),
                att.getEmployee().getId(),
                empName,
                deptName,
                att.getAttendanceDate(),
                att.getCheckInTime(),
                att.getCheckOutTime(),
                att.getWorkingMinutes(),
                att.getStatus(),
                att.getIsLate(),
                att.getIsEarlyExit()
        );
    }

    // 1. Task T-8: Check today's clock-in status
    @GetMapping("/today/{employeeId}")
    @Operation(
            summary = "Get today's attendance status",
            description = "Checks whether an employee has checked in or checked out today"
    )
    public ResponseEntity<?> getTodayStatus(
            @PathVariable Long employeeId) {

        LocalDate today = LocalDate.now();

        return attendanceRepository
                .findByEmployeeIdAndAttendanceDate(employeeId, today)
                .map(att -> ResponseEntity.ok(Map.of(
                        "checkedIn", att.getCheckInTime() != null,
                        "checkedOut", att.getCheckOutTime() != null,
                        "checkInTime", att.getCheckInTime() != null
                                ? att.getCheckInTime().toString() : "",
                        "checkOutTime", att.getCheckOutTime() != null
                                ? att.getCheckOutTime().toString() : "",
                        "status", att.getStatus()
                )))
                .orElseGet(() -> ResponseEntity.ok(Map.of(
                        "checkedIn", false,
                        "checkedOut", false,
                        "status", "NOT_CHECKED_IN"
                )));
    }

    // 2. Task T-8 & J-8/J-9: Employee Clock-In
    @PostMapping("/check-in")
    @Operation(
            summary = "Employee check-in",
            description = "Records an employee's clock-in"
    )
    public ResponseEntity<?> checkIn(
            @RequestBody Map<String, Long> payload) {

        Long employeeId = payload.get("employeeId");

        if (employeeId == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "employeeId is required"));
        }

        Employee emp = employeeRepository.findById(employeeId)
                .orElse(null);

        if (emp == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Employee not found"));
        }

        LocalDate today = LocalDate.now();

        if (attendanceRepository
                .findByEmployeeIdAndAttendanceDate(employeeId, today)
                .isPresent()) {

            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", "Already checked in today"));
        }

        LocalTime now = LocalTime.now().withNano(0);

        Attendance attendance = new Attendance();
        attendance.setEmployee(emp);
        attendance.setShift(emp.getShift());
        attendance.setAttendanceDate(today);
        attendance.setCheckInTime(now);

        calculationService.calculateAttendanceMetrics(
                attendance, emp.getShift());

        Attendance saved = attendanceRepository.save(attendance);

        // Cache check-in event in Redis for 24 hours
        try {
            String redisKey = "attendance:checkin:EMP"
                    + String.format("%03d", employeeId);

            redisTemplate.opsForValue().set(
                    redisKey,
                    now.toString(),
                    86400,
                    TimeUnit.SECONDS);

        } catch (Exception ignored) {
            // Prevent API failure if Redis is unavailable
        }

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of(
                        "message", "Clocked in successfully at " + now,
                        "checkInTime", now.toString(),
                        "status", saved.getStatus()
                ));
    }

    // 3. Task T-8 & N-9: Employee Clock-Out
    @PostMapping("/check-out")
    @Operation(
            summary = "Employee check-out",
            description = "Records an employee's clock-out"
    )
    public ResponseEntity<?> checkOut(
            @RequestBody Map<String, Long> payload) {

        Long employeeId = payload.get("employeeId");

        if (employeeId == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "employeeId is required"));
        }

        LocalDate today = LocalDate.now();

        Attendance attendance = attendanceRepository
                .findByEmployeeIdAndAttendanceDate(employeeId, today)
                .orElse(null);

        if (attendance == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of(
                            "message",
                            "Cannot clock out without clocking in first"));
        }

        if (attendance.getCheckOutTime() != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", "Already clocked out today"));
        }

        LocalTime now = LocalTime.now().withNano(0);

        attendance.setCheckOutTime(now);

        calculationService.calculateAttendanceMetrics(
                attendance, attendance.getShift());

        Attendance saved = attendanceRepository.save(attendance);

        return ResponseEntity.ok(Map.of(
                "message", "Clocked out successfully at " + now,
                "checkOutTime", now.toString(),
                "workingMinutes", saved.getWorkingMinutes(),
                "status", saved.getStatus()
        ));
    }

    // 4. Task N-9: Get Daily Attendance by Single Date
    @GetMapping("/daily/{date}")
    @Operation(
            summary = "Get daily attendance",
            description = "Retrieves attendance records for a specified date"
    )
    public ResponseEntity<List<DailyAttendanceResponse>>
            getDailyAttendance(
                    @PathVariable
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate date) {

        List<Attendance> records =
                attendanceRepository.findByAttendanceDate(date);

        List<DailyAttendanceResponse> response = records.stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());

        return ResponseEntity.ok(response);
    }

    // 5. Task S-9: Get Attendance History with Filters
    @GetMapping("/history")
    @Operation(
            summary = "Get attendance history",
            description = "Retrieves attendance history with optional date, department, and status filters"
    )
    public ResponseEntity<List<DailyAttendanceResponse>>
            getAttendanceHistory(
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate startDate,

                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate endDate,

                    @RequestParam(required = false)
                    String department,

                    @RequestParam(required = false)
                    String status) {

        LocalDate start = (startDate != null)
                ? startDate
                : LocalDate.now().withDayOfMonth(1);

        LocalDate end = (endDate != null)
                ? endDate
                : LocalDate.now();

        List<Attendance> records =
                attendanceRepository.findByAttendanceDateBetween(
                        start, end);

        List<DailyAttendanceResponse> filtered = records.stream()
                .map(this::mapToResponse)
                .filter(dto -> department == null
                        || department.isEmpty()
                        || dto.getDepartmentName()
                                .equalsIgnoreCase(department))
                .filter(dto -> status == null
                        || status.isEmpty()
                        || dto.getStatus().equalsIgnoreCase(status))
                .collect(Collectors.toList());

        return ResponseEntity.ok(filtered);
    }

    // V-47: Export Monthly Attendance Report to Excel
    @GetMapping("/monthly/export")
    @Operation(
            summary = "Export monthly attendance",
            description = "Exports the monthly attendance report as an Excel file"
    )
    public ResponseEntity<byte[]> exportMonthlyAttendance(
            @RequestParam int year,
            @RequestParam int month) throws IOException {

        byte[] excelFile =
                excelExportService.generateMonthlyAttendanceReport(
                        year, month);

        String fileName = String.format(
                "Monthly_Attendance_%d_%02d.xlsx",
                year, month);

        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(excelFile);
    }
}