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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ReportExportMockMvcTest {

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

        Role studentRole = getOrCreateRole("ROLE_STUDENT");
        Role instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");

        term = new AcademicTerm();
        term.setCode("2026-RPTMVC-TEST");
        term.setName("Report MockMvc Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(false);
        term = academicTermRepository.save(term);

        User assignedInstructor = new User();
        assignedInstructor.setFirstName("Hanna");
        assignedInstructor.setLastName("Bekele");
        assignedInstructor.setEmail("rptmvc.inst@university.edu");
        assignedInstructor.setPasswordHash("hashed");
        assignedInstructor.setActive(true);
        assignedInstructor.setRoles(Set.of(instructorRole));
        assignedInstructor = userRepository.save(assignedInstructor);

        course = new Course();
        course.setCourseCode("RPTM101");
        course.setTitle("Cloud Engineering");
        course.setCredits(3);
        course.setMaxCapacity(20);
        course.setTerm(term);
        course.setInstructor(assignedInstructor);
        course = courseRepository.save(course);

        User student = new User();
        student.setFirstName("Biniam");
        student.setLastName("Tadesse");
        student.setEmail("rptmvc.student@university.edu");
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.assignGrade(enr.getId(), "B+");
    }

    private Role getOrCreateRole(String roleName) {
        return roleRepository.findAll().stream()
                .filter(r -> roleName.equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName(roleName);
                    return roleRepository.save(r);
                });
    }

    @Test
    @WithMockUser(username = "rptmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanDownloadAllThreeCsvReports() throws Exception {
        mockMvc.perform(get("/api/reports/course/{courseId}/roster.csv", course.getId()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("RPTM101_roster.csv")))
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(containsString("rptmvc.student@university.edu")));

        mockMvc.perform(get("/api/reports/term/{termId}/standing.csv", term.getId()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("2026-RPTMVC-TEST_academic_standing.csv")))
                .andExpect(content().string(containsString("Good Standing")));

        mockMvc.perform(get("/api/reports/courses/utilization.csv").param("termId", String.valueOf(term.getId())))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("course_utilization.csv")))
                .andExpect(content().string(containsString("RPTM101,Cloud Engineering")));
    }

    @Test
    @WithMockUser(username = "rptmvc.inst@university.edu", roles = {"INSTRUCTOR"})
    void assignedInstructorCanExportOwnRosterCsv_butReceives403OnRegistrarReports() throws Exception {
        mockMvc.perform(get("/api/reports/course/{courseId}/roster.csv", course.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("rptmvc.student@university.edu")));

        mockMvc.perform(get("/api/reports/term/{termId}/standing.csv", term.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/reports/courses/utilization.csv"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "rptmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnAllReportCsvEndpoints() throws Exception {
        mockMvc.perform(get("/api/reports/course/{courseId}/roster.csv", course.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/reports/term/{termId}/standing.csv", term.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/reports/courses/utilization.csv"))
                .andExpect(status().isForbidden());
    }
}