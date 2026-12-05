package com.hrms.backend.controller;

import com.hrms.backend.entity.AuditLog;
import com.hrms.backend.entity.Employee;
import com.hrms.backend.service.EmployeeService;
import com.hrms.backend.service.ShiftService;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/employees")
@CrossOrigin(originPatterns = "*")
@Tag(name = "Employees", description = "Employee management APIs")
public class EmployeeController {

    private final EmployeeService employeeService;
    private final ShiftService shiftService;

    public EmployeeController(EmployeeService employeeService, ShiftService shiftService) {
        this.employeeService = employeeService;
        this.shiftService = shiftService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @Operation(
            summary = "Create employee",
            description = "Creates a new employee"
    )
    public ResponseEntity<Employee> createEmployee(
            @Valid @RequestBody Employee employee) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(employeeService.saveEmployee(employee));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'FINANCE_ADMIN', 'MANAGER', 'SUPER_ADMIN')")
    @Operation(
            summary = "Get all employees",
            description = "Retrieves employees with optional department, status, and search filters"
    )
    public List<Employee> getAllEmployees(
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search) {
        return employeeService.searchEmployees(department, status, search);
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Get own profile",
            description = "Retrieves the authenticated employee's profile"
    )
    public ResponseEntity<Employee> getOwnProfile(Authentication authentication) {
        return employeeService.getEmployeeByEmail(authentication.getName())
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/me/profile")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Update own profile",
            description = "Updates the authenticated employee's profile"
    )
    public ResponseEntity<?> updateOwnProfile(
            @RequestBody Employee updates,
            Authentication authentication) {
        try {
            return ResponseEntity.ok(
                    employeeService.updateSelfProfile(authentication.getName(), updates));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Get employee by ID",
            description = "Retrieves an employee by their ID"
    )
    public ResponseEntity<?> getEmployee(
            @PathVariable Long id,
            Authentication authentication) {

        Optional<Employee> found = employeeService.getEmployeeById(id);

        if (found.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        Employee employee = found.get();

        if (!isPrivilegedViewer(authentication)) {
            String loggedInEmail = authentication.getName();

            if (employee.getEmail() == null
                    || !employee.getEmail().equalsIgnoreCase(loggedInEmail)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("error", "Employees can only view their own profile"));
            }
        }

        return ResponseEntity.ok(employee);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @Operation(
            summary = "Update employee",
            description = "Updates an employee by their ID"
    )
    public ResponseEntity<?> updateEmployee(
            @PathVariable Long id,
            @Valid @RequestBody Employee request) {
        try {
            return ResponseEntity.ok(employeeService.updateEmployee(id, request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/{id}/audit-logs")
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @Operation(
            summary = "Get employee audit logs",
            description = "Retrieves audit logs for an employee"
    )
    public ResponseEntity<List<AuditLog>> getEmployeeAuditLogs(@PathVariable Long id) {
        return ResponseEntity.ok(employeeService.getEmployeeAuditLogs(id));
    }

    @PostMapping("/{id}/assign-shift")
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
    @Operation(
            summary = "Assign shift to employee",
            description = "Assigns a shift to an employee"
    )
    public ResponseEntity<?> assignShift(
            @PathVariable Long id,
            @RequestBody Map<String, Long> payload) {

        Long shiftId = payload.get("shiftId");

        if (shiftId == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "shiftId is required in the body"));
        }

        try {
            shiftService.assignShiftToEmployee(id, shiftId);
            return ResponseEntity.ok(Map.of("message", "Shift assigned successfully"));
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", e.getMessage()));
        }
    }

    private boolean isPrivilegedViewer(Authentication authentication) {
        if (authentication == null) {
            return false;
        }

        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(role -> role.equals("ROLE_HR_ADMIN")
                        || role.equals("ROLE_SUPER_ADMIN")
                        || role.equals("ROLE_FINANCE_ADMIN")
                        || role.equals("ROLE_MANAGER"));
    }
}