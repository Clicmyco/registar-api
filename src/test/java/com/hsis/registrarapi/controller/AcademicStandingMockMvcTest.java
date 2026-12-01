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

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AcademicStandingMockMvcTest {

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
    private AcademicTerm activeTerm;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-STDMVC-TEST");
        activeTerm.setName("Standing MockMvc Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }

    private void seedProbationStudent(String email) {
        Role studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        User student = new User();
        student.setFirstName("Hanna");
        student.setLastName("Solomon");
        student.setEmail(email);
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Course course = new Course();
        course.setCourseCode("STDM101");
        course.setTitle("Discrete Mathematics");
        course.setCredits(3);
        course.setMaxCapacity(30);
        course.setTerm(activeTerm);
        course = courseRepository.save(course);

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.assignGrade(enr.getId(), "D");
    }

    @Test
    @WithMockUser(username = "standmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanPreviewAndCommitTermAcademicStanding() throws Exception {
        seedProbationStudent("standmvc.target@university.edu");

        mockMvc.perform(get("/api/academic-standing/term/{termId}", activeTerm.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previewOnly").value(true))
                .andExpect(jsonPath("$.probationCount").value(1));

        mockMvc.perform(post("/api/academic-standing/evaluate/{termId}", activeTerm.getId())
                        .param("placeProbationHolds", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previewOnly").value(false))
                .andExpect(jsonPath("$.newProbationHoldsPlaced").value(1));
    }

    @Test
    @WithMockUser(username = "standmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorReceives403OnAcademicStandingRoutes() throws Exception {
        mockMvc.perform(get("/api/academic-standing/term/{termId}", activeTerm.getId()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/academic-standing/evaluate/{termId}", activeTerm.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "standmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnAcademicStandingRoutes() throws Exception {
        mockMvc.perform(get("/api/academic-standing/term/{termId}", activeTerm.getId()))
                .andExpect(status().isForbidden());
    }
}