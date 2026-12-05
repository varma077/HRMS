package com.hrms.backend.repository;

import com.hrms.backend.entity.SalaryRevision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface SalaryRevisionRepository extends JpaRepository<SalaryRevision, Long> {
    List<SalaryRevision> findByEmployeeIdOrderByEffectiveDateDesc(Long employeeId);
    List<SalaryRevision> findByEffectiveDateBetweenOrderByEffectiveDateAsc(LocalDate startDate, LocalDate endDate);
}