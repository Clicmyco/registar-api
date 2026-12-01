package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import com.hsis.registrarapi.service.EnrollmentService;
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
import java.util.Set;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ExamScheduleMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private EnrollmentService enrollmentService;

    private MockMvc mockMvc;
    private AcademicTerm term;
    private Course course;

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

        term = new AcademicTerm();
        term.setCode("2026-EXMMVC-TEST");
        term.setName("Exam MockMvc Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(false);
        term = academicTermRepository.save(term);

        course = new Course();
        course.setCourseCode("EXMM101");
        course.setTitle("Parallel Computing");
        course.setCredits(3);
        course.setMaxCapacity(30);
        course.setTerm(term);
        course = courseRepository.save(course);

        User student = new User();
        student.setFirstName("Biniam");
        student.setLastName("Bekele");
        student.setEmail("exmmvc.student@university.edu");
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");
    }

    @Test
    @WithMockUser(username = "exmmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanScheduleExamAndViewConflictMatrix() throws Exception {
        String payload = """
                {
                  "examDate": "2026-12-22",
                  "examStartTime": "09:00",
                  "examEndTime": "11:00",
                  "examRoom": "Exam Hall C"
                }
                """;

        mockMvc.perform(patch("/api/courses/{courseId}/exam-schedule", course.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.examDate").value("2026-12-22"))
                .andExpect(jsonPath("$.examRoom").value("Exam Hall C"));

        mockMvc.perform(get("/api/exams/conflicts").param("termId", String.valueOf(term.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduledCoursesCount").value(1))
                .andExpect(jsonPath("$.studentConflictCount").value(0));
    }

    @Test
    @WithMockUser(username = "exmmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCanViewConflictMatrix_butReceives403OnExamScheduleMutation() throws Exception {
        mockMvc.perform(get("/api/exams/conflicts"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/courses/{courseId}/exam-schedule", course.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"examDate\":\"2026-12-22\",\"examStartTime\":\"09:00\",\"examEndTime\":\"11:00\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "exmmvc.student@university.edu", roles = {"STUDENT"})
    void studentCanViewAdmissionSlip_butReceives403OnStaffExamEndpoints() throws Exception {
        mockMvc.perform(get("/api/exams/my-schedule").param("termId", String.valueOf(term.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentEmail").value("exmmvc.student@university.edu"))
                .andExpect(jsonPath("$.enrolledCourseCount").value(1));

        mockMvc.perform(get("/api/exams/conflicts"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/courses/{courseId}/exam-schedule", course.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"examDate\":\"2026-12-22\",\"examStartTime\":\"09:00\",\"examEndTime\":\"11:00\"}"))
                .andExpect(status().isForbidden());
    }
}