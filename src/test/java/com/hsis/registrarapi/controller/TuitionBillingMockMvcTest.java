package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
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

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TuitionBillingMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    private MockMvc mockMvc;
    private User student;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        Role studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        student = new User();
        student.setFirstName("Abel");
        student.setLastName("Bekele");
        student.setEmail("tuitmvc.student@university.edu");
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);
    }

    @Test
    @WithMockUser(username = "tuitmvc.student@university.edu", roles = {"STUDENT"})
    void studentCanViewOwnStatement_andReceives403OnBursarLedgerAndPayments() throws Exception {
        mockMvc.perform(get("/api/tuition/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentEmail").value("tuitmvc.student@university.edu"))
                .andExpect(jsonPath("$.currentBalance").value(0.0));

        mockMvc.perform(get("/api/tuition/ledger"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/tuition/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":" + student.getId() + ",\"amount\":100.00,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "tuitmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanAssessChargesRecordPaymentsInspectLedgerAndExportCsv() throws Exception {
        mockMvc.perform(post("/api/tuition/charges")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": %d,
                                  "chargeType": "LAB_FEE",
                                  "description": "Networking Lab Fee",
                                  "amount": 250.00
                                }
                                """.formatted(student.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentBalance").value(250.0));

        mockMvc.perform(post("/api/tuition/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": %d,
                                  "amount": 250.00,
                                  "paymentMethod": "CARD",
                                  "referenceNumber": "POS-4412"
                                }
                                """.formatted(student.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentBalance").value(0.0))
                .andExpect(jsonPath("$.payments[0].paymentMethod").value("CARD"));

        mockMvc.perform(get("/api/tuition/ledger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.studentEmail=='tuitmvc.student@university.edu')]").exists());

        mockMvc.perform(get("/api/tuition/ledger/export.csv"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("hsis_bursar_tuition_ledger_")))
                .andExpect(content().string(containsString("tuitmvc.student@university.edu")));
    }

    @Test
    @WithMockUser(username = "tuitmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCanViewStudentStatement_butReceives403OnRecordingPayments() throws Exception {
        mockMvc.perform(get("/api/tuition/students/" + student.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentId").value(student.getId()));

        mockMvc.perform(post("/api/tuition/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":" + student.getId() + ",\"amount\":50.00,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isForbidden());
    }
}