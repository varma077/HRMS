package com.hrms.backend.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.backend.entity.LeaveBalance;
import com.hrms.backend.entity.Role;
import com.hrms.backend.entity.User;
import com.hrms.backend.repository.LeaveBalanceRepository;
import com.hrms.backend.repository.LeaveRequestRepository;
import com.hrms.backend.repository.RoleRepository;
import com.hrms.backend.repository.UserRepository;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:hrms-v46;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
@Transactional
class LeaveWorkflowIntegrationTest {

    private static final Long EMPLOYEE_ID = 46001L;
    private static final String MANAGER_EMAIL = "v46.manager@example.com";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LeaveRequestRepository leaveRequestRepository;

    @Autowired
    private LeaveBalanceRepository leaveBalanceRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUpManagerAndLeaveBalance() {

        Role managerRole = new Role();
        managerRole.setName("MANAGER");
        managerRole = roleRepository.save(managerRole);

        User manager = new User();
        manager.setEmail(MANAGER_EMAIL);
        manager.setPassword("test-password");
        manager.setFullName("V46 Test Manager");
        manager.setRole(managerRole);

        userRepository.saveAndFlush(manager);

        LeaveBalance balance = new LeaveBalance();
        balance.setEmployeeId(EMPLOYEE_ID);
        balance.setLeaveType("CASUAL");
        balance.setYear(2026);
        balance.setTotalAllocated(10.0);
        balance.setUsedLeaves(0.0);
        balance.setRemainingBalance(10.0);

        leaveBalanceRepository.save(balance);
    }

    @Test
    void shouldApplyApproveAndDeductLeaveBalance() throws Exception {

        // Step 1: Employee applies for two days of casual leave.

        String applyRequest = objectMapper.writeValueAsString(Map.of(
                "employeeId", EMPLOYEE_ID,
                "leaveType", "CASUAL",
                "startDate", "2026-12-14",
                "endDate", "2026-12-15",
                "reason", "V46 integration workflow test"
        ));

        MvcResult applyResult = mockMvc.perform(
                post("/api/v1/leaves")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applyRequest)
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.employeeId").value(EMPLOYEE_ID))
                .andExpect(jsonPath("$.leaveType").value("CASUAL"))
                .andExpect(jsonPath("$.totalDays").value(2.0))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        Long leaveId = objectMapper
                .readTree(applyResult.getResponse().getContentAsString())
                .get("id")
                .asLong();

        // Step 2: Manager approves the submitted leave request.

        String approveRequest = objectMapper.writeValueAsString(
                Map.of("comment", "Approved for V46 integration test")
        );

        mockMvc.perform(
                post("/api/v1/leaves/{id}/approve", leaveId)
                        .with(user(MANAGER_EMAIL).roles("MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveRequest)
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(leaveId))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.actionedBy").value(MANAGER_EMAIL));

        // Step 3: Verify persisted leave state.

        var approvedLeave = leaveRequestRepository
                .findById(leaveId)
                .orElseThrow();

        assertEquals("APPROVED", approvedLeave.getStatus());
        assertEquals(2.0, approvedLeave.getTotalDays());

        // Step 4: Verify leave balance deduction.

        LeaveBalance updatedBalance = leaveBalanceRepository
                .findByEmployeeIdAndLeaveTypeIgnoreCaseAndYear(
                        EMPLOYEE_ID,
                        "CASUAL",
                        2026
                )
                .orElseThrow();

        assertEquals(2.0, updatedBalance.getUsedLeaves());
        assertEquals(8.0, updatedBalance.getRemainingBalance());
    }
}