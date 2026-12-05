package com.hrms.backend.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.hrms.backend.entity.Employee;
import com.hrms.backend.entity.Organization;
import com.hrms.backend.entity.Payroll;
import com.hrms.backend.entity.PayrollBatch;
import com.hrms.backend.entity.SalaryStructure;
import com.hrms.backend.repository.EmployeeRepository;
import com.hrms.backend.repository.OrganizationRepository;
import com.hrms.backend.repository.PayrollBatchRepository;
import com.hrms.backend.repository.PayrollRepository;
import com.hrms.backend.repository.SalaryStructureRepository;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:hrms-v25;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc(addFilters = false)
@Transactional
class PayrollIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private SalaryStructureRepository salaryStructureRepository;

    @Autowired
    private PayrollRepository payrollRepository;

    @Autowired
    private PayrollBatchRepository payrollBatchRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void testPayrollProcessingWithFiveEmployees() throws Exception {

        // 1. Create an organization
        Organization organization = new Organization();
        organization.setName("V25 Test Organization");
        organization = organizationRepository.save(organization);

        // 2. Create a salary structure
        SalaryStructure structure = new SalaryStructure();
        structure.setDesignation("V25 Test Engineer");
        structure.setTotalEarnings(30000.0);

        Map<String, Double> components = new HashMap<>();
        components.put("Basic", 15000.0);
        components.put("HRA", 7500.0);
        components.put("Allowances", 7500.0);

        structure.setComponents(components);
        salaryStructureRepository.save(structure);

        // 3. Create five active dummy employees with valid bank and PAN details
        for (int i = 1; i <= 5; i++) {

            Employee employee = new Employee();
            employee.setEmployeeCode("V25-EMP-" + i);
            employee.setFirstName("Test");
            employee.setLastName("Employee" + i);
            employee.setStatus("ACTIVE");
            employee.setDesignation("V25 Test Engineer");
            employee.setState("Telangana");

            // Mandatory payroll details for test employees
            employee.setBankAccountNumber("1234567890" + i);
            employee.setPanNumber("ABCDE123" + i + "F");

            employee.setOrganization(organization);

            employeeRepository.save(employee);
        }

        // 4. Call the payroll processing API
        mockMvc.perform(post("/api/v1/payroll/process/2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEmployeesProcessed").value(5));

        // Clear L1 cache so JPA loads JDBC batch-inserted payroll_items from H2
        entityManager.flush();
        entityManager.clear();

        // 5. Verify five payroll records were created
        List<Payroll> payrolls =
                payrollRepository.findByPayrollMonth("2026-11");

        assertEquals(5, payrolls.size());

        // 6. Verify payroll records were created for the correct month
        for (Payroll payroll : payrolls) {
            assertEquals("2026-11", payroll.getPayrollMonth());
        }

        // 7. Verify the payroll batch
        PayrollBatch batch = payrollBatchRepository
                .findByPayrollMonth("2026-11")
                .orElseThrow();

        assertEquals(5, batch.getTotalEmployees());
    }
}