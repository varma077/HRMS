package com.hrms.backend.integration;

import com.hrms.backend.entity.*;
import com.hrms.backend.entity.PayrollBatch.BatchStatus;
import com.hrms.backend.exception.PayrollValidationException;
import com.hrms.backend.repository.*;
import com.hrms.backend.service.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:hrms-n29-n36;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "spring.data.redis.repositories.enabled=false"
})
@AutoConfigureMockMvc(addFilters = false)
@Transactional
class PayrollEngineN29ToN36Test {

    @Autowired private MockMvc mockMvc;
    @Autowired private OrganizationRepository organizationRepository;
    @Autowired private SalaryComponentRepository salaryComponentRepository;
    @Autowired private SalaryStructureRepository salaryStructureRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private SalaryRevisionRepository salaryRevisionRepository;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private PayrollRepository payrollRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private PayrollAuditLogRepository payrollAuditLogRepository;
    @Autowired private PayrollBatchService payrollBatchService;
    @Autowired private PayrollValidationService payrollValidationService;
    @Autowired private StatutoryConfigService statutoryConfigService;
    @Autowired private ArrearsCalculationService arrearsCalculationService;

    @PersistenceContext
    private EntityManager entityManager;

    private Organization createOrg(String name) {
        Organization org = new Organization();
        org.setName(name);
        return organizationRepository.save(org);
    }

    private SalaryStructure createStructure(String designation, double basic, double hra, double allowances) {
        SalaryStructure structure = new SalaryStructure();
        structure.setDesignation(designation);
        structure.setTotalEarnings(basic + hra + allowances);
        Map<String, Double> components = new LinkedHashMap<>();
        components.put("Basic", basic);
        components.put("HRA", hra);
        components.put("Allowances", allowances);
        structure.setComponents(components);
        return salaryStructureRepository.save(structure);
    }

    private Employee createEmployee(Organization org, String code, String designation, String bank, String pan) {
        Employee emp = new Employee();
        emp.setEmployeeCode(code);
        emp.setFirstName("Naresh");
        emp.setLastName(code);
        emp.setStatus("ACTIVE");
        emp.setDesignation(designation);
        emp.setDepartment("Engineering");
        emp.setState("Telangana");
        emp.setBankAccountNumber(bank);
        emp.setPanNumber(pan);
        emp.setOrganization(org);
        return employeeRepository.save(emp);
    }

    @Test
    void testN29DynamicFormulaAndN30AutomaticMidMonthArrears() throws Exception {
        Organization org = createOrg("Formula Arrears Org");

        // N-29: DB formula overrides fixed HRA amount (Basic * 0.40 => 20000 * 0.40 = 8000)
        SalaryComponent hraFormula = new SalaryComponent();
        hraFormula.setName("HRA");
        hraFormula.setType("EARNING");
        hraFormula.setCalculationType("FORMULA");
        hraFormula.setDefaultValue(0.0);
        hraFormula.setFormulaString("Basic * 0.40");
        hraFormula.setEffectiveFrom(LocalDate.of(2026, 1, 1));
        salaryComponentRepository.save(hraFormula);

        createStructure("Formula Dev", 20000.0, 1000.0, 4000.0);
        Employee emp = createEmployee(org, "N29-001", "Formula Dev", "123456789012", "ABCDE1234F");

        // N-30: Mid-month salary revision in 2026-08
        LocalDate revDate = LocalDate.of(2026, 8, 16);
        SalaryRevision revision = new SalaryRevision();
        revision.setEmployeeId(emp.getId());
        revision.setOldMonthlyGross(new BigDecimal("30000.00"));
        revision.setNewMonthlyGross(new BigDecimal("36000.00"));
        revision.setEffectiveDate(revDate);
        revision.setReason("Mid-month appraisal");
        salaryRevisionRepository.save(revision);

        double expectedArrears = arrearsCalculationService.calculateMidMonthArrears(
                YearMonth.of(2026, 8), revDate, new BigDecimal("30000.00"), new BigDecimal("36000.00")
        ).doubleValue();
        assertTrue(expectedArrears > 0.0);

        mockMvc.perform(post("/api/v1/payroll/process/2026-08"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEmployeesProcessed").value(1));

        entityManager.flush();
        entityManager.clear();

        PayrollBatch batch = payrollBatchRepository.findTopByPayrollMonthOrderByVersionDesc("2026-08").orElseThrow();
        List<Payroll> payrolls = payrollRepository.findByBatchId(batch.getId());
        assertEquals(1, payrolls.size());

        Payroll saved = payrolls.get(0);
        // Basic (20000) + Formula HRA (8000) + Allowances (4000) + Arrears
        assertEquals(32000.0 + expectedArrears, saved.getGrossSalary(), 0.01);

        boolean foundFormulaHra = saved.getItems().stream()
                .anyMatch(i -> "HRA".equals(i.getComponentName()) && Math.abs(i.getAmount() - 8000.0) < 0.01);
        boolean foundArrears = saved.getItems().stream()
                .anyMatch(i -> "Arrears".equals(i.getComponentName()) && Math.abs(i.getAmount() - expectedArrears) < 0.01);

        assertTrue(foundFormulaHra, "Expected HRA item evaluated via DB formula (Basic * 0.40 = 8000)");
        assertTrue(foundArrears, "Expected automatic Arrears earning item from mid-month revision");
    }

    @Test
    void testN31ImmutablePayrollVersioningPreservesHistory() throws Exception {
        Organization org = createOrg("Versioning Org");
        createStructure("Version Dev", 15000.0, 6000.0, 4000.0);
        createEmployee(org, "N31-001", "Version Dev", "123456789012", "ABCDE1111F");
        createEmployee(org, "N31-002", "Version Dev", "123456789013", "ABCDE2222F");

        // Run v1
        mockMvc.perform(post("/api/v1/payroll/process/2026-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchVersion").value(1))
                .andExpect(jsonPath("$.totalEmployeesProcessed").value(2));

        // Re-run v2
        mockMvc.perform(post("/api/v1/payroll/process/2026-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchVersion").value(2))
                .andExpect(jsonPath("$.totalEmployeesProcessed").value(2));

        List<PayrollBatch> versions = payrollBatchRepository.findByPayrollMonthOrderByVersionDesc("2026-07");
        assertEquals(2, versions.size());
        assertEquals(2, versions.get(0).getVersion());
        assertEquals(1, versions.get(1).getVersion());

        // Both v1 and v2 payroll rows remain preserved immutably in DB
        assertEquals(2, payrollRepository.findByBatchId(versions.get(0).getId()).size());
        assertEquals(2, payrollRepository.findByBatchId(versions.get(1).getId()).size());
        assertEquals(4, payrollRepository.findByPayrollMonth("2026-07").size());

        // Latest draft endpoint returns only v2 (2 records), not duplicates
        mockMvc.perform(get("/api/v1/payroll/draft/2026-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Versions endpoint returns both batches
        mockMvc.perform(get("/api/v1/payroll/batches/2026-07/versions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void testN32ComplexValidationRules() {
        assertDoesNotThrow(() ->
                payrollValidationService.validateEmployeeForPayroll(1L, "123456789012", "ABCDE1234F", 2, 26));

        PayrollValidationException missingBank = assertThrows(PayrollValidationException.class, () ->
                payrollValidationService.validateEmployeeForPayroll(1L, "", "ABCDE1234F", 0, 26));
        assertEquals("MISSING_BANK_ACCOUNT", missingBank.getErrorCode());

        PayrollValidationException shortBank = assertThrows(PayrollValidationException.class, () ->
                payrollValidationService.validateEmployeeForPayroll(1L, "12345", "ABCDE1234F", 0, 26));
        assertEquals("INVALID_BANK_ACCOUNT", shortBank.getErrorCode());

        PayrollValidationException invalidPan = assertThrows(PayrollValidationException.class, () ->
                payrollValidationService.validateEmployeeForPayroll(1L, "123456789012", "BADPAN123", 0, 26));
        assertEquals("INVALID_PAN_FORMAT", invalidPan.getErrorCode());

        PayrollValidationException invalidLop = assertThrows(PayrollValidationException.class, () ->
                payrollValidationService.validateEmployeeForPayroll(1L, "123456789012", "ABCDE1234F", 28, 26));
        assertEquals("INVALID_LOP_DAYS", invalidLop.getErrorCode());
    }

    @Test
    void testN33BulkProcessing1000EmployeesWithJdbcBatch() throws Exception {
        Organization org = createOrg("Bulk 1000 Org");
        createStructure("Bulk Engineer", 15000.0, 7500.0, 7500.0);

        List<Employee> batchEmployees = new ArrayList<>(1000);
        for (int i = 1; i <= 1000; i++) {
            Employee emp = new Employee();
            emp.setEmployeeCode("N33-EMP-" + i);
            emp.setFirstName("Bulk");
            emp.setLastName("User" + i);
            emp.setStatus("ACTIVE");
            emp.setDesignation("Bulk Engineer");
            emp.setDepartment("Engineering");
            emp.setState("Telangana");
            emp.setBankAccountNumber(String.format("90000000%04d", i));
            emp.setPanNumber("ABCDE" + String.format("%04d", i) + "F");
            emp.setOrganization(org);
            batchEmployees.add(emp);
        }
        employeeRepository.saveAllAndFlush(batchEmployees);

        mockMvc.perform(post("/api/v1/payroll/process/2026-06"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEmployeesProcessed").value(1000));

        entityManager.flush();
        entityManager.clear();

        PayrollBatch batch = payrollBatchRepository.findTopByPayrollMonthOrderByVersionDesc("2026-06").orElseThrow();
        List<Payroll> payrolls = payrollRepository.findByBatchId(batch.getId());
        assertEquals(1000, payrolls.size());
        assertFalse(payrolls.get(0).getItems().isEmpty());
        assertFalse(payrolls.get(999).getItems().isEmpty());
    }

    @Test
    void testN34AuditLoggingAndLockedMonthGuard() throws Exception {
        Organization org = createOrg("Audit Org");
        createStructure("Audit Dev", 18000.0, 7000.0, 5000.0);
        createEmployee(org, "N34-001", "Audit Dev", "123456789012", "ABCDE3434F");

        mockMvc.perform(post("/api/v1/payroll/process/2026-10"))
                .andExpect(status().isOk());

        PayrollBatch batch = payrollBatchRepository.findTopByPayrollMonthOrderByVersionDesc("2026-10").orElseThrow();
        Payroll payroll = payrollRepository.findByBatchId(batch.getId()).get(0);

        mockMvc.perform(put("/api/v1/payroll/" + payroll.getId() + "/adjust")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "grossSalary": 32500.0,
                                  "totalDeductions": 2200.0,
                                  "reason": "Spot bonus adjustment"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grossSalary").value(32500.0))
                .andExpect(jsonPath("$.netSalary").value(30300.0));

        // Verify audit_logs captured previous_value and new_value
        AuditLog generalAudit = auditLogRepository.findAll().stream()
                .filter(a -> "PAYROLL_MANUAL_ADJUSTMENT".equals(a.getAction()) && payroll.getId().equals(a.getEntityId()))
                .findFirst()
                .orElseThrow();
        assertNotNull(generalAudit.getPreviousValue());
        assertNotNull(generalAudit.getNewValue());
        assertTrue(generalAudit.getNewValue().contains("32500.00"));

        // Verify field-level payroll_audit_logs captured old/new values
        List<PayrollAuditLog> fieldLogs = payrollAuditLogRepository.findByPayrollMonthOrderByChangedAtDesc("2026-10");
        assertTrue(fieldLogs.stream().anyMatch(l -> "grossSalary".equals(l.getFieldName()) && "32500.0".equals(l.getNewValue())));

        // Lock batch (DRAFT -> PROCESSING -> APPROVED -> LOCKED) and verify override is blocked
        payrollBatchService.transitionStatus(batch.getId(), BatchStatus.PROCESSING, "FINANCE_ADMIN");
        payrollBatchService.transitionStatus(batch.getId(), BatchStatus.APPROVED, "FINANCE_ADMIN");
        payrollBatchService.transitionStatus(batch.getId(), BatchStatus.LOCKED, "FINANCE_ADMIN");

        mockMvc.perform(put("/api/v1/payroll/" + payroll.getId() + "/adjust")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "grossSalary": 40000.0 }
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void testN35StatutoryPtSlabDateAwareOverlapValidation() {
        // 2026 slab for a clean test state
        ProfessionalTaxSlab slab2026 = new ProfessionalTaxSlab();
        slab2026.setState("Kerala");
        slab2026.setMinSalary(new BigDecimal("0.00"));
        slab2026.setMaxSalary(new BigDecimal("20000.00"));
        slab2026.setMonthlyTax(new BigDecimal("150.00"));
        slab2026.setEffectiveFrom(LocalDate.of(2026, 1, 1));
        slab2026.setEffectiveTo(LocalDate.of(2026, 12, 31));
        assertNotNull(statutoryConfigService.saveSlab(slab2026).getId());

        // Future-dated 2027 slab for the same salary bracket must SUCCEED
        ProfessionalTaxSlab slab2027 = new ProfessionalTaxSlab();
        slab2027.setState("Kerala");
        slab2027.setMinSalary(new BigDecimal("0.00"));
        slab2027.setMaxSalary(new BigDecimal("20000.00"));
        slab2027.setMonthlyTax(new BigDecimal("200.00"));
        slab2027.setEffectiveFrom(LocalDate.of(2027, 1, 1));
        assertNotNull(statutoryConfigService.saveSlab(slab2027).getId());

        // Overlapping 2026 date + salary range must FAIL
        ProfessionalTaxSlab overlapping2026 = new ProfessionalTaxSlab();
        overlapping2026.setState("Kerala");
        overlapping2026.setMinSalary(new BigDecimal("10000.00"));
        overlapping2026.setMaxSalary(new BigDecimal("25000.00"));
        overlapping2026.setMonthlyTax(new BigDecimal("175.00"));
        overlapping2026.setEffectiveFrom(LocalDate.of(2026, 6, 1));
        overlapping2026.setEffectiveTo(LocalDate.of(2026, 12, 31));
        assertThrows(IllegalArgumentException.class, () -> statutoryConfigService.saveSlab(overlapping2026));
    }

    @Test
    void testN36ReconciliationUsesLatestVersionAndDetectsDiscrepancies() throws Exception {
        Organization org = createOrg("Reconcile Org");
        createStructure("Reconcile Dev", 15000.0, 6000.0, 4000.0);
        createEmployee(org, "N36-001", "Reconcile Dev", "123456789012", "ABCDE3636F");

        // Process v1 then v2
        mockMvc.perform(post("/api/v1/payroll/process/2026-09")).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/payroll/process/2026-09")).andExpect(status().isOk());

        // Reconcile must scope strictly to v2 (25000, not 50000) and report balanced=true
        mockMvc.perform(get("/api/v1/payroll/reconcile/2026-09"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchVersion").value(2))
                .andExpect(jsonPath("$.payrollTotalGross").value(25000.0))
                .andExpect(jsonPath("$.attendanceExpectedGross").value(25000.0))
                .andExpect(jsonPath("$.totalVariance").value(0.0))
                .andExpect(jsonPath("$.balanced").value(true))
                .andExpect(jsonPath("$.discrepancies.length()").value(0));

        // Manually override gross on v2 by +1500 and verify reconciliation detects discrepancy
        PayrollBatch v2 = payrollBatchRepository.findTopByPayrollMonthOrderByVersionDesc("2026-09").orElseThrow();
        Payroll v2Payroll = payrollRepository.findByBatchId(v2.getId()).get(0);

        mockMvc.perform(put("/api/v1/payroll/" + v2Payroll.getId() + "/adjust")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "grossSalary": 26500.0, "reason": "Manual variance test" }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/payroll/reconcile/2026-09"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchVersion").value(2))
                .andExpect(jsonPath("$.totalVariance").value(1500.0))
                .andExpect(jsonPath("$.balanced").value(false))
                .andExpect(jsonPath("$.discrepancies.length()").value(1));
    }
}