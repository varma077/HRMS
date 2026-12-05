package com.hrms.backend.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "salary_revisions")
public class SalaryRevision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "old_monthly_gross", nullable = false, precision = 12, scale = 2)
    private BigDecimal oldMonthlyGross;

    @Column(name = "new_monthly_gross", nullable = false, precision = 12, scale = 2)
    private BigDecimal newMonthlyGross;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(length = 255)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public SalaryRevision() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public BigDecimal getOldMonthlyGross() { return oldMonthlyGross; }
    public void setOldMonthlyGross(BigDecimal oldMonthlyGross) { this.oldMonthlyGross = oldMonthlyGross; }
    public BigDecimal getNewMonthlyGross() { return newMonthlyGross; }
    public void setNewMonthlyGross(BigDecimal newMonthlyGross) { this.newMonthlyGross = newMonthlyGross; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public void setEffectiveDate(LocalDate effectiveDate) { this.effectiveDate = effectiveDate; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}