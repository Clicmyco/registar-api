package com.hsis.registrarapi.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class BulkImportMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    @WithMockUser(username = "impmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanDownloadTemplatesAndRunDryRunAndCommitMultipartImports() throws Exception {
        mockMvc.perform(get("/api/import/templates/courses"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("hsis_courses_import_template.csv")))
                .andExpect(content().string(containsString("courseCode,title,credits")));

        String courseCsv = """
                courseCode,title,credits,maxCapacity
                IMPM101,Cloud Native Architecture,3,35
                """;
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "courses.csv",
                "text/csv",
                courseCsv.getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/import/courses")
                        .file(file)
                        .param("dryRun", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true))
                .andExpect(jsonPath("$.validOrImportedCount").value(1))
                .andExpect(jsonPath("$.rows[0].status").value("VALID"));

        mockMvc.perform(multipart("/api/import/courses")
                        .file(file)
                        .param("dryRun", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(false))
                .andExpect(jsonPath("$.validOrImportedCount").value(1))
                .andExpect(jsonPath("$.rows[0].status").value("IMPORTED"));
    }

    @Test
    @WithMockUser(username = "impmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorReceives403OnBulkImportEndpoints() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "students.csv",
                "text/csv",
                "firstName,lastName,email\nAbel,Tadesse,abel.imp@university.edu\n".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/import/students")
                        .file(file)
                        .param("dryRun", "true"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "impmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnBulkImportAndTemplateEndpoints() throws Exception {
        mockMvc.perform(get("/api/import/templates/students"))
                .andExpect(status().isForbidden());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "courses.csv",
                "text/csv",
                "courseCode,title,credits\nIMPM999,Test,3\n".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/import/courses")
                        .file(file)
                        .param("dryRun", "true"))
                .andExpect(status().isForbidden());
    }
}