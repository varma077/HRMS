package com.hrms.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;

import org.springframework.stereotype.Service;

import com.hrms.backend.dto.ReconciliationReportDto;
import com.hrms.backend.dto.ReconciliationReportDto.EmployeeDiscrepancy;
import com.hrms.backend.entity.Employee;
import com.hrms.backend.entity.Payroll;
import com.hrms.backend.entity.PayrollBatch;
import com.hrms.backend.entity.SalaryRevision;
import com.hrms.backend.entity.SalaryStructure;
import com.hrms.backend.repository.EmployeeRepository;
import com.hrms.backend.repository.PayrollBatchRepository;
import com.hrms.backend.repository.PayrollRepository;
import com.hrms.backend.repository.SalaryRevisionRepository;
import com.hrms.backend.repository.SalaryStructureRepository;

@Service
public class PayrollReconciliationService {

    private static final int WORKING_DAYS_IN_MONTH = 26;
    private static final BigDecimal TOLERANCE = new BigDecimal("1.00");

    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollRepository payrollRepository;
    private final EmployeeRepository employeeRepository;
    private final SalaryStructureRepository salaryStructureRepository;
    private final LeaveDataService leaveDataService;
    private final SalaryCalculationService salaryCalculationService;
    private final SalaryRevisionRepository salaryRevisionRepository;
    private final ArrearsCalculationService arrearsCalculationService;

    public PayrollReconciliationService(
            PayrollBatchRepository payrollBatchRepository,
            PayrollRepository payrollRepository,
            EmployeeRepository employeeRepository,
            SalaryStructureRepository salaryStructureRepository,
            LeaveDataService leaveDataService,
            SalaryCalculationService salaryCalculationService,
            SalaryRevisionRepository salaryRevisionRepository,
            ArrearsCalculationService arrearsCalculationService
    ) {
        this.payrollBatchRepository = payrollBatchRepository;
        this.payrollRepository = payrollRepository;
        this.employeeRepository = employeeRepository;
        this.salaryStructureRepository = salaryStructureRepository;
        this.leaveDataService = leaveDataService;
        this.salaryCalculationService = salaryCalculationService;
        this.salaryRevisionRepository = salaryRevisionRepository;
        this.arrearsCalculationService = arrearsCalculationService;
    }

    public ReconciliationReportDto reconcileMonth(String payrollMonth) {
        YearMonth ym;

        try {
            ym = YearMonth.parse(payrollMonth);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid payroll month. Expected YYYY-MM.");
        }

        // N-31 + N-36: Reconcile against the latest batch version.
        Optional<PayrollBatch> latestBatchOpt =
                payrollBatchRepository.findTopByPayrollMonthOrderByVersionDesc(payrollMonth);

        if (latestBatchOpt.isEmpty()) {
            return new ReconciliationReportDto(
                    payrollMonth,
                    0,
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    true,
                    List.of()
            );
        }

        PayrollBatch latestBatch = latestBatchOpt.get();
        int batchVersion = latestBatch.getVersion() != null
                ? latestBatch.getVersion()
                : 1;

        List<Payroll> payrolls =
                payrollRepository.findByBatchId(latestBatch.getId());

        if (payrolls.isEmpty()) {
            return new ReconciliationReportDto(
                    payrollMonth,
                    batchVersion,
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    true,
                    List.of()
            );
        }

        LocalDate startOfMonth = ym.atDay(1);
        LocalDate endOfMonth = ym.atEndOfMonth();

        Set<Long> employeeIds = new HashSet<>();

        for (Payroll p : payrolls) {
            employeeIds.add(p.getEmployeeId());
        }

        Map<Long, Employee> employeeById = new HashMap<>();

        for (Employee emp : employeeRepository.findAllById(employeeIds)) {
            employeeById.put(emp.getId(), emp);
        }

        List<SalaryStructure> allStructures =
                salaryStructureRepository.findAll();

        SalaryStructure fallbackStructure =
                allStructures.isEmpty() ? null : allStructures.get(0);

        Map<String, SalaryStructure> structureByDesignation = new HashMap<>();

        for (SalaryStructure s : allStructures) {
            if (s.getDesignation() != null && !s.getDesignation().isBlank()) {
                structureByDesignation.putIfAbsent(
                        s.getDesignation().trim().toLowerCase(),
                        s
                );
            }
        }

        Map<Long, Double> attendanceLopDaysByEmployee =
                leaveDataService.getLopDaysForAllEmployees(ym);

        Map<Long, List<SalaryRevision>> revisionsByEmployee = new HashMap<>();

        for (SalaryRevision rev : salaryRevisionRepository
                .findByEffectiveDateBetweenOrderByEffectiveDateAsc(
                        startOfMonth,
                        endOfMonth
                )) {

            revisionsByEmployee
                    .computeIfAbsent(rev.getEmployeeId(), k -> new ArrayList<>())
                    .add(rev);
        }

        List<EmployeeDiscrepancy> discrepancies = new ArrayList<>();

        BigDecimal totalPayrollGross = BigDecimal.ZERO;
        BigDecimal totalExpectedGross = BigDecimal.ZERO;

        for (Payroll p : payrolls) {
            Long empId = p.getEmployeeId();
            Employee emp = employeeById.get(empId);

            String empName = (p.getEmployeeName() != null
                    && !p.getEmployeeName().isBlank())
                    ? p.getEmployeeName()
                    : (emp != null ? emp.getFullName() : "Employee #" + empId);

            BigDecimal payrollGross = toMoney(p.getGrossSalary());
            BigDecimal payrollLop = toMoney(p.getLopDeduction());

            BigDecimal effectivePayrollGross = payrollGross
                    .subtract(payrollLop)
                    .max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);

            SalaryStructure matchedStructure =
                    (emp != null && emp.getDesignation() != null)
                            ? structureByDesignation.getOrDefault(
                                    emp.getDesignation().trim().toLowerCase(),
                                    fallbackStructure
                            )
                            : fallbackStructure;

            BigDecimal arrearsAmount = BigDecimal.ZERO;

            for (SalaryRevision rev :
                    revisionsByEmployee.getOrDefault(empId, List.of())) {

                arrearsAmount = arrearsAmount.add(
                        arrearsCalculationService.calculateMidMonthArrears(
                                ym,
                                rev.getEffectiveDate(),
                                rev.getOldMonthlyGross(),
                                rev.getNewMonthlyGross()
                        )
                );
            }

            double arrears =
                    arrearsAmount.setScale(2, RoundingMode.HALF_UP).doubleValue();

            int attendanceLopDays = (int) Math.round(
                    attendanceLopDaysByEmployee.getOrDefault(empId, 0.0)
            );

            String state = (emp != null) ? emp.getState() : null;

            Map<String, Object> expectedCalc;

            if (matchedStructure != null
                    && matchedStructure.getComponents() != null
                    && !matchedStructure.getComponents().isEmpty()) {

                expectedCalc =
                        salaryCalculationService.calculateFromStructureWithArrears(
                                matchedStructure,
                                arrears,
                                attendanceLopDays,
                                WORKING_DAYS_IN_MONTH,
                                0.0,
                                state,
                                endOfMonth
                        );

            } else {

                expectedCalc =
                        salaryCalculationService.calculateSalaryBreakdownWithArrears(
                                15000.0,
                                6000.0,
                                4000.0,
                                arrears,
                                0.0,
                                attendanceLopDays,
                                WORKING_DAYS_IN_MONTH,
                                state
                        );
            }

            BigDecimal expectedBaseGross =
                    toMoney(((Number) expectedCalc.get("grossSalary")).doubleValue());

            BigDecimal expectedLop =
                    toMoney(((Number) expectedCalc.get("lopDeduction")).doubleValue());

            BigDecimal effectiveExpectedGross = expectedBaseGross
                    .subtract(expectedLop)
                    .max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);

            totalPayrollGross = totalPayrollGross.add(effectivePayrollGross);
            totalExpectedGross = totalExpectedGross.add(effectiveExpectedGross);

            BigDecimal diff = effectivePayrollGross
                    .subtract(effectiveExpectedGross)
                    .setScale(2, RoundingMode.HALF_UP);

            if (diff.abs().compareTo(TOLERANCE) > 0) {
                String reason = buildDiscrepancyReason(
                        payrollGross,
                        expectedBaseGross,
                        payrollLop,
                        expectedLop,
                        attendanceLopDays
                );

                discrepancies.add(new EmployeeDiscrepancy(
                        empId,
                        empName,
                        effectivePayrollGross,
                        effectiveExpectedGross,
                        diff,
                        reason
                ));
            }
        }

        BigDecimal totalPayrollRounded =
                totalPayrollGross.setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalExpectedRounded =
                totalExpectedGross.setScale(2, RoundingMode.HALF_UP);

        BigDecimal variance = totalPayrollRounded
                .subtract(totalExpectedRounded)
                .setScale(2, RoundingMode.HALF_UP);

        return new ReconciliationReportDto(
                payrollMonth,
                batchVersion,
                totalPayrollRounded,
                totalExpectedRounded,
                variance,
                discrepancies.isEmpty(),
                discrepancies
        );
    }

    private String buildDiscrepancyReason(
            BigDecimal payrollGross,
            BigDecimal expectedGross,
            BigDecimal payrollLop,
            BigDecimal expectedLop,
            int attendanceLopDays
    ) {
        boolean grossDiffers = payrollGross
                .subtract(expectedGross)
                .abs()
                .compareTo(TOLERANCE) > 0;

        boolean lopDiffers = payrollLop
                .subtract(expectedLop)
                .abs()
                .compareTo(TOLERANCE) > 0;

        if (grossDiffers && lopDiffers) {
            return "Both payroll gross and attendance LOP deduction ("
                    + attendanceLopDays
                    + " day(s)) differ from expected values";
        }

        if (lopDiffers) {
            return "Attendance module shows "
                    + attendanceLopDays
                    + " LOP day(s) (expected LOP="
                    + expectedLop
                    + ", payroll LOP="
                    + payrollLop
                    + ")";
        }

        return "Payroll gross ("
                + payrollGross
                + ") differs from expected structure gross ("
                + expectedGross
                + ")";
    }

    private BigDecimal toMoney(Double value) {
        double safe = (value != null) ? value : 0.0;

        return BigDecimal.valueOf(safe)
                .setScale(2, RoundingMode.HALF_UP);
    }
}