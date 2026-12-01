package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.UpdateExamScheduleRequestDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.service.CourseService;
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
import java.time.LocalTime;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ExamMasterTimetableMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private CourseService courseService;

    private MockMvc mockMvc;
    private AcademicTerm term;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        term = new AcademicTerm();
        term.setCode("2026-OCCMVC-TEST");
        term.setName("Occupancy MockMvc Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(false);
        term = academicTermRepository.save(term);

        Course course = new Course();
        course.setCourseCode("OCCM101");
        course.setTitle("Software Engineering II");
        course.setCredits(3);
        course.setMaxCapacity(35);
        course.setTerm(term);
        course = courseRepository.save(course);

        courseService.updateExamSchedule(
                course.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 23),
                        LocalTime.of(9, 0),
                        LocalTime.of(11, 0),
                        "Science Hall 1"
                ),
                "registrar@university.edu"
        );
    }

    @Test
    @WithMockUser(username = "occmvc.reg@university.edu", roles = {"REGISTRAR"})
    void registrarCanViewRoomOccupanciesAndExportMasterExamCsv() throws Exception {
        mockMvc.perform(get("/api/exams/conflicts")
                        .param("termId", term.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomOccupancies[0].examRoom").value("Science Hall 1"))
                .andExpect(jsonPath("$.roomOccupancies[0].courseCodes[0]").value("OCCM101"))
                .andExpect(jsonPath("$.roomOccupancies[0].totalSectionCapacity").value(35));

        mockMvc.perform(get("/api/exams/export.csv")
                        .param("termId", term.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("hsis_final_exam_timetable_")))
                .andExpect(content().string(containsString("OCCM101,Software Engineering II,3,2026-OCCMVC-TEST")));
    }

    @Test
    @WithMockUser(username = "occmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCanExportMasterExamCsv() throws Exception {
        mockMvc.perform(get("/api/exams/export.csv")
                        .param("termId", term.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("OCCM101")));
    }

    @Test
    @WithMockUser(username = "occmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnMasterExamCsvExport() throws Exception {
        mockMvc.perform(get("/api/exams/export.csv"))
                .andExpect(status().isForbidden());
    }
}