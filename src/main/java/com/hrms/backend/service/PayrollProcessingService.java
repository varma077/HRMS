package com.hrms.backend.service;

import com.hrms.backend.entity.*;
import com.hrms.backend.exception.PayrollValidationException;
import com.hrms.backend.repository.*;
import com.hrms.backend.service.PayrollBulkInsertService.PayrollItemRow;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

@Service
public class PayrollProcessingService {

    private record BreakdownEntry(Map<String, Object> values) {}

    public record PayrollRecordItem(
            Long id,
            Long employeeId,
            String employeeName,
            Double grossSalary,
            Double totalDeductions,
            Double netSalary
    ) {}

    public record PayrollErrorItem(
            Long employeeId,
            String employeeName,
            String errorCode,
            String reason
    ) {}

    private final EmployeeRepository employeeRepository;
    private final LeaveDataService leaveDataService;
    private final SalaryStructureRepository structureRepository;
    private final PayrollRepository payrollRepository;
    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollBatchService payrollBatchService;
    private final SalaryCalculationService salaryCalculationService;
    private final PayrollValidationService payrollValidationService;
    private final PayrollBulkInsertService payrollBulkInsertService;
    private final SalaryRevisionRepository salaryRevisionRepository;
    private final ArrearsCalculationService arrearsCalculationService;
    private final PayrollProcessingErrorRepository payrollProcessingErrorRepository;

    public PayrollProcessingService(
            EmployeeRepository employeeRepository,
            LeaveDataService leaveDataService,
            SalaryStructureRepository structureRepository,
            PayrollRepository payrollRepository,
            PayrollBatchRepository payrollBatchRepository,
            PayrollBatchService payrollBatchService,
            SalaryCalculationService salaryCalculationService,
            PayrollValidationService payrollValidationService,
            PayrollBulkInsertService payrollBulkInsertService,
            SalaryRevisionRepository salaryRevisionRepository,
            ArrearsCalculationService arrearsCalculationService,
            PayrollProcessingErrorRepository payrollProcessingErrorRepository
    ) {
        this.employeeRepository = employeeRepository;
        this.leaveDataService = leaveDataService;
        this.structureRepository = structureRepository;
        this.payrollRepository = payrollRepository;
        this.payrollBatchRepository = payrollBatchRepository;
        this.payrollBatchService = payrollBatchService;
        this.salaryCalculationService = salaryCalculationService;
        this.payrollValidationService = payrollValidationService;
        this.payrollBulkInsertService = payrollBulkInsertService;
        this.salaryRevisionRepository = salaryRevisionRepository;
        this.arrearsCalculationService = arrearsCalculationService;
        this.payrollProcessingErrorRepository = payrollProcessingErrorRepository;
    }

    @Transactional
    public List<Payroll> processMonthlyPayroll(String monthStr) {
        Map<String, Object> summary = processMonthlyPayrollWithSummary(monthStr);
        Long batchId = (Long) summary.get("batchId");
        return payrollRepository.findByBatchId(batchId);
    }

    @Transactional
    public Map<String, Object> processMonthlyPayrollWithSummary(String monthStr) {
        YearMonth ym;

        try {
            ym = YearMonth.parse(monthStr);
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid payroll month. Expected YYYY-MM.");
        }

        // N-31: Create a new immutable versioned payroll batch.
        PayrollBatch batch =
                payrollBatchService.createNextVersionBatch(monthStr, "SYSTEM");

        LocalDate startOfMonth = ym.atDay(1);
        LocalDate endOfMonth = ym.atEndOfMonth();

        int workingDaysInMonth = 26;

        // Fetch LOP days using the local LeaveDataService.
        Map<Long, Double> lopDaysByEmployee =
                leaveDataService.getLopDaysForAllEmployees(ym);

        List<Employee> employees = employeeRepository.findAll();

        List<SalaryStructure> allStructures = structureRepository.findAll();
        SalaryStructure fallbackStructure =
                allStructures.isEmpty() ? null : allStructures.get(0);

        Map<String, SalaryStructure> structureByDesignation = new HashMap<>();

        for (SalaryStructure structure : allStructures) {
            if (structure.getDesignation() != null
                    && !structure.getDesignation().isBlank()) {

                structureByDesignation.putIfAbsent(
                        structure.getDesignation().trim().toLowerCase(),
                        structure
                );
            }
        }

        // Group salary revisions by employee for arrears calculation.
        Map<Long, List<SalaryRevision>> revisionsByEmployee = new HashMap<>();

        for (SalaryRevision revision : salaryRevisionRepository
                .findByEffectiveDateBetweenOrderByEffectiveDateAsc(
                        startOfMonth,
                        endOfMonth
                )) {

            revisionsByEmployee
                    .computeIfAbsent(revision.getEmployeeId(), key -> new ArrayList<>())
                    .add(revision);
        }

        List<Payroll> payrollHeaders = new ArrayList<>(employees.size());
        List<BreakdownEntry> breakdowns = new ArrayList<>(employees.size());
        List<PayrollErrorItem> errors = new ArrayList<>();

        // V-36: Accumulate totals using BigDecimal.
        BigDecimal batchTotalGross = BigDecimal.ZERO;
        BigDecimal batchTotalDeductions = BigDecimal.ZERO;
        BigDecimal batchTotalNet = BigDecimal.ZERO;

        for (Employee emp : employees) {

            if (emp.getStatus() != null
                    && !"ACTIVE".equalsIgnoreCase(emp.getStatus())) {
                continue;
            }

            int lopDays = (int) Math.round(
                    lopDaysByEmployee.getOrDefault(emp.getId(), 0.0)
            );

            // Validate employee payroll details.
            try {
                payrollValidationService.validateEmployeeForPayroll(
                        emp.getId(),
                        emp.getBankAccountNumber(),
                        emp.getPanNumber(),
                        lopDays,
                        workingDaysInMonth
                );

            } catch (PayrollValidationException ex) {

                errors.add(new PayrollErrorItem(
                        emp.getId(),
                        emp.getFullName(),
                        ex.getErrorCode(),
                        ex.getMessage()
                ));

                continue;
            }

            // Match employee designation to salary structure.
            SalaryStructure matchedStructure =
                    emp.getDesignation() != null
                            ? structureByDesignation.getOrDefault(
                                    emp.getDesignation().trim().toLowerCase(),
                                    fallbackStructure
                            )
                            : fallbackStructure;

            // Calculate arrears from salary revisions effective in this month.
            BigDecimal arrearsAmount = BigDecimal.ZERO;

            for (SalaryRevision revision :
                    revisionsByEmployee.getOrDefault(emp.getId(), List.of())) {

                arrearsAmount = arrearsAmount.add(
                        arrearsCalculationService.calculateMidMonthArrears(
                                ym,
                                revision.getEffectiveDate(),
                                revision.getOldMonthlyGross(),
                                revision.getNewMonthlyGross()
                        )
                );
            }

            double arrears =
                    arrearsAmount.setScale(2, RoundingMode.HALF_UP).doubleValue();

            // Calculate salary including arrears.
            Map<String, Object> calc;

            if (matchedStructure != null
                    && matchedStructure.getComponents() != null
                    && !matchedStructure.getComponents().isEmpty()) {

                calc = salaryCalculationService.calculateFromStructureWithArrears(
                        matchedStructure,
                        arrears,
                        lopDays,
                        workingDaysInMonth,
                        0.0,
                        emp.getState(),
                        endOfMonth
                );

            } else {

                calc = salaryCalculationService.calculateSalaryBreakdownWithArrears(
                        15000.0,
                        6000.0,
                        4000.0,
                        arrears,
                        0.0,
                        lopDays,
                        workingDaysInMonth,
                        emp.getState()
                );
            }

            // Round calculated amounts.
            double gross =
                    round2(((Number) calc.get("grossSalary")).doubleValue());

            double totalDeductions =
                    round2(((Number) calc.get("totalDeductions")).doubleValue());

            double lopDeduction =
                    round2(((Number) calc.get("lopDeduction")).doubleValue());

            double net =
                    round2(((Number) calc.get("netSalary")).doubleValue());

            // Create payroll header.
            Payroll payroll = new Payroll();

            payroll.setBatchId(batch.getId());
            payroll.setEmployeeId(emp.getId());
            payroll.setEmployeeName(emp.getFullName());
            payroll.setPayrollMonth(monthStr);
            payroll.setStatus("Draft");
            payroll.setGrossSalary(gross);
            payroll.setLopDeduction(lopDeduction);
            payroll.setTotalDeductions(totalDeductions);
            payroll.setNetSalary(net);

            payrollHeaders.add(payroll);
            breakdowns.add(new BreakdownEntry(calc));

            // V-36: Accumulate batch totals using BigDecimal.
            batchTotalGross =
                    batchTotalGross.add(BigDecimal.valueOf(gross));

            batchTotalDeductions =
                    batchTotalDeductions.add(BigDecimal.valueOf(totalDeductions));

            batchTotalNet =
                    batchTotalNet.add(BigDecimal.valueOf(net));
        }

        // Save payroll headers first to generate payroll IDs.
        List<Payroll> savedPayrolls =
                payrollRepository.saveAllAndFlush(payrollHeaders);

        // Collect payroll items for JDBC batch insertion.
        List<PayrollItemRow> itemRows =
                new ArrayList<>(savedPayrolls.size() * 8);

        for (int i = 0; i < savedPayrolls.size(); i++) {

            Long payrollId = savedPayrolls.get(i).getId();
            Map<String, Object> calc = breakdowns.get(i).values();

            addRowIfPositive(
                    itemRows, payrollId,
                    "Basic", "EARNING", calc.get("basic")
            );

            addRowIfPositive(
                    itemRows, payrollId,
                    "HRA", "EARNING", calc.get("hra")
            );

            addRowIfPositive(
                    itemRows, payrollId,
                    "Allowances", "EARNING", calc.get("allowances")
            );

            addRowIfPositive(
                    itemRows, payrollId,
                    "Arrears", "EARNING", calc.get("arrears")
            );

            addRowIfPositive(
                    itemRows, payrollId,
                    "PF", "DEDUCTION", calc.get("pf")
            );

            addRowIfPositive(
                    itemRows, payrollId,
                    "ESI", "DEDUCTION", calc.get("esi")
            );

            addRowIfPositive(
                    itemRows, payrollId,
                    "Professional Tax", "DEDUCTION", calc.get("professionalTax")
            );

            addRowIfPositive(
                    itemRows, payrollId,
                    "Loss of Pay (LOP)", "DEDUCTION", calc.get("lopDeduction")
            );
        }

        payrollBulkInsertService.batchInsertPayrollItems(itemRows);

        // V-36: Round batch totals using HALF_UP.
        double finalGross =
                batchTotalGross.setScale(2, RoundingMode.HALF_UP).doubleValue();

        double finalDeductions =
                batchTotalDeductions.setScale(2, RoundingMode.HALF_UP).doubleValue();

        double finalNet =
                batchTotalNet.setScale(2, RoundingMode.HALF_UP).doubleValue();

        // Update payroll batch summary totals.
        batch.setTotalEmployees(savedPayrolls.size());
        batch.setTotalGross(finalGross);
        batch.setTotalDeductions(finalDeductions);
        batch.setTotalNet(finalNet);

        payrollBatchRepository.save(batch);

        // Persist payroll processing validation errors.
        if (!errors.isEmpty()) {

            List<PayrollProcessingError> errorEntities =
                    new ArrayList<>(errors.size());

            for (PayrollErrorItem err : errors) {

                errorEntities.add(new PayrollProcessingError(
                        batch.getId(),
                        monthStr,
                        err.employeeId(),
                        err.employeeName(),
                        err.errorCode(),
                        err.reason()
                ));
            }

            payrollProcessingErrorRepository.saveAll(errorEntities);
        }

        // Prepare payroll record summaries.
        List<PayrollRecordItem> recordSummaries =
                new ArrayList<>(savedPayrolls.size());

        for (Payroll payroll : savedPayrolls) {

            recordSummaries.add(new PayrollRecordItem(
                    payroll.getId(),
                    payroll.getEmployeeId(),
                    payroll.getEmployeeName(),
                    payroll.getGrossSalary(),
                    payroll.getTotalDeductions(),
                    payroll.getNetSalary()
            ));
        }

        // Prepare response.
        Map<String, Object> response = new LinkedHashMap<>();

        response.put("message", "Payroll processed");
        response.put("batchId", batch.getId());
        response.put("batchVersion", batch.getVersion());
        response.put("totalEmployeesProcessed", savedPayrolls.size());
        response.put("totalGross", finalGross);
        response.put("totalDeductions", finalDeductions);
        response.put("totalNet", finalNet);
        response.put("records", recordSummaries);
        response.put("errors", errors);

        return response;
    }

    @Transactional(readOnly = true)
    public List<PayrollErrorItem> getProcessingErrorsForMonth(String monthStr) {

        return payrollBatchRepository
                .findTopByPayrollMonthOrderByVersionDesc(monthStr)
                .map(latestBatch ->
                        payrollProcessingErrorRepository
                                .findByBatchIdOrderByIdAsc(latestBatch.getId())
                                .stream()
                                .map(e -> new PayrollErrorItem(
                                        e.getEmployeeId(),
                                        e.getEmployeeName(),
                                        e.getErrorCode(),
                                        e.getReason()
                                ))
                                .toList()
                )
                .orElseGet(List::of);
    }

    private void addRowIfPositive(
            List<PayrollItemRow> rows,
            Long payrollId,
            String name,
            String type,
            Object rawAmount
    ) {

        if (rawAmount instanceof Number num && num.doubleValue() > 0.0) {

            BigDecimal amount = BigDecimal.valueOf(num.doubleValue())
                    .setScale(2, RoundingMode.HALF_UP);

            rows.add(new PayrollItemRow(
                    payrollId,
                    name,
                    type,
                    amount
            ));
        }
    }

    private double round2(double value) {
        return BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}