package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.entity.AuditLog;
import com.hsis.registrarapi.repository.AuditLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AuditLogComplianceMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AuditLogRepository auditLogRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        auditLogRepository.save(new AuditLog(
                "audmvc.reg@university.edu",
                "PROCTOR_SHEET_GENERATED",
                "Course",
                "Generated sheet for CS410, Hall A"
        ));
    }

    @Test
    @WithMockUser(username = "audmvc.reg@university.edu", roles = {"REGISTRAR"})
    void registrarCanFilterAuditLogsAndExportComplianceCsv() throws Exception {
        String today = LocalDate.now().toString();

        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("category", "EXAM")
                        .param("actorEmail", "audmvc.reg@university.edu")
                        .param("fromDate", today)
                        .param("toDate", today))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("PROCTOR_SHEET_GENERATED"))
                .andExpect(jsonPath("$[0].actorEmail").value("audmvc.reg@university.edu"));

        mockMvc.perform(get("/api/admin/audit-logs/export.csv")
                        .param("category", "EXAM")
                        .param("actorEmail", "audmvc.reg@university.edu")
                        .param("fromDate", today)
                        .param("toDate", today))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("hsis_audit_logs_")))
                .andExpect(content().string(containsString("id,timestamp,action,targetEntity,actorEmail,details")))
                .andExpect(content().string(containsString("\"Generated sheet for CS410, Hall A\"")));
    }

    @Test
    @WithMockUser(username = "audmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorReceives403OnAuditLogQueryAndCsvExport() throws Exception {
        mockMvc.perform(get("/api/admin/audit-logs"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/audit-logs/export.csv"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "audmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnAuditLogQueryAndCsvExport() throws Exception {
        mockMvc.perform(get("/api/admin/audit-logs"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/audit-logs/export.csv"))
                .andExpect(status().isForbidden());
    }
}