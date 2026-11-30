package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.SubmitClearanceRequestDto;
import com.hsis.registrarapi.entity.AcademicHold;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicHoldRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import com.hsis.registrarapi.service.HoldClearanceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.Set;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class HoldClearanceMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AcademicHoldRepository academicHoldRepository;

    @Autowired
    private HoldClearanceService holdClearanceService;

    private MockMvc mockMvc;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    private User createStudentWithHold(String email) {
        Role studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        User student = new User();
        student.setFirstName("Mekdes");
        student.setLastName("Assefa");
        student.setEmail(email);
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        return userRepository.save(student);
    }

    private AcademicHold createHold(User student) {
        AcademicHold hold = new AcademicHold();
        hold.setStudent(student);
        hold.setHoldType("FINANCIAL");
        hold.setReason("Lab deposit pending");
        hold.setActive(true);
        hold.setPlacedByEmail("admin@university.edu");
        hold.setPlacedAt(LocalDateTime.now());
        return academicHoldRepository.save(hold);
    }

    @Test
    @WithMockUser(username = "mvc.student@university.edu", roles = {"STUDENT"})
    void studentCanSubmitAndViewOwnClearanceRequests_butCannotAccessStaffQueue() throws Exception {
        User student = createStudentWithHold("mvc.student@university.edu");
        AcademicHold hold = createHold(student);

        String payload = """
                {
                  "holdId": %d,
                  "studentStatement": "Deposit receipt attached for verification.",
                  "referenceNumber": "DEP-2026-55"
                }
                """.formatted(hold.getId());

        // Student submits clearance -> 200 OK
        mockMvc.perform(post("/api/holds/clearance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.referenceNumber").value("DEP-2026-55"));

        // Student views own clearance history -> 200 OK
        mockMvc.perform(get("/api/holds/clearance/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].holdId").value(hold.getId()));

        // Student cannot access staff clearance queue -> 403 Forbidden
        mockMvc.perform(get("/api/holds/clearance"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "mvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCanReviewAndApprovePendingClearanceRequests() throws Exception {
        User student = createStudentWithHold("mvc.target@university.edu");
        AcademicHold hold = createHold(student);

        var submitted = holdClearanceService.submitClearanceRequest(
                new SubmitClearanceRequestDto(hold.getId(), "Cleared with bursar", "CLR-900"),
                student.getEmail()
        );

        // Advisor lists pending requests -> 200 OK
        mockMvc.perform(get("/api/holds/clearance").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(submitted.id()));

        String decisionPayload = """
                {
                  "approved": true,
                  "reviewerNote": "Verified and lifted"
                }
                """;

        // Advisor approves request -> 200 OK and holdActive becomes false
        mockMvc.perform(patch("/api/holds/clearance/{requestId}/resolve", submitted.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decisionPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.holdActive").value(false));
    }
}