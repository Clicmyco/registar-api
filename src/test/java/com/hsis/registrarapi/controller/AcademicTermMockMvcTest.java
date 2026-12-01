package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.repository.AcademicTermRepository;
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

import java.time.LocalDate;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AcademicTermMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    private MockMvc mockMvc;
    private AcademicTerm term;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        term = new AcademicTerm();
        term.setCode("2027-TRMMVC-TEST");
        term.setName("Term MockMvc 2027");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.of(2027, 3, 1));
        term.setActive(false);
        term = academicTermRepository.save(term);
    }

    @Test
    @WithMockUser(username = "trmmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanUpdateTermNameAndAddDropDeadline() throws Exception {
        String updatePayload = """
                {
                  "name": "Revised Term 2027",
                  "addDropDeadline": "2027-03-10",
                  "clearAddDropDeadline": false
                }
                """;

        mockMvc.perform(patch("/api/terms/{termId}", term.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Revised Term 2027"))
                .andExpect(jsonPath("$.addDropDeadline").value("2027-03-10"));

        String clearPayload = """
                {
                  "clearAddDropDeadline": true
                }
                """;

        mockMvc.perform(patch("/api/terms/{termId}", term.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(clearPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addDropDeadline").value(nullValue()));
    }

    @Test
    @WithMockUser(username = "trmmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorReceives403OnTermUpdateEndpoint() throws Exception {
        mockMvc.perform(patch("/api/terms/{termId}", term.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"addDropDeadline\":\"2027-03-15\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "trmmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnTermUpdateEndpoint() throws Exception {
        mockMvc.perform(patch("/api/terms/{termId}", term.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"addDropDeadline\":\"2027-03-15\"}"))
                .andExpect(status().isForbidden());
    }
}