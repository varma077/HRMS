package com.hrms.backend.repository;

import com.hrms.backend.entity.PayrollProcessingError;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PayrollProcessingErrorRepository extends JpaRepository<PayrollProcessingError, Long> {
    List<PayrollProcessingError> findByBatchIdOrderByIdAsc(Long batchId);
    List<PayrollProcessingError> findByPayrollMonthOrderByIdAsc(String payrollMonth);
}