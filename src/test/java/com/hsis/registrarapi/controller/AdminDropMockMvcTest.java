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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AdminDropMockMvcTest {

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
    private Enrollment enrolledRecord;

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

        AcademicTerm term = new AcademicTerm();
        term.setCode("2026-DRPMVC-TEST");
        term.setName("Admin Drop MockMvc Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().minusDays(2));
        term.setActive(false);
        term = academicTermRepository.save(term);

        Course course = new Course();
        course.setCourseCode("DRPM101");
        course.setTitle("Compilers");
        course.setCredits(3);
        course.setMaxCapacity(1);
        course.setTerm(term);
        course = courseRepository.save(course);

        User s1 = createStudent("dropmvc.enrolled@university.edu", "Saron", "Kassa", studentRole);
        User s2 = createStudent("dropmvc.waitlist@university.edu", "Biniam", "Tadesse", studentRole);

        enrolledRecord = enrollmentService.enrollStudent(s1.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enrolledRecord.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.enrollStudent(s2.getEmail(), course.getId());
    }

    private User createStudent(String email, String firstName, String lastName, Role role) {
        User u = new User();
        u.setFirstName(firstName);
        u.setLastName(lastName);
        u.setEmail(email);
        u.setPasswordHash("hashed");
        u.setActive(true);
        u.setRoles(Set.of(role));
        return userRepository.save(u);
    }

    @Test
    @WithMockUser(username = "dropmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCanProcessPostDeadlineAdminDropAndPromoteWaitlist() throws Exception {
        mockMvc.perform(delete("/api/enrollments/{enrollmentId}/admin", enrolledRecord.getId())
                        .param("reason", "Approved late withdrawal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message", containsString("dropmvc.waitlist@university.edu")));
    }

    @Test
    @WithMockUser(username = "dropmvc.instructor@university.edu", roles = {"INSTRUCTOR"})
    void instructorReceives403OnAdminDropRoute() throws Exception {
        mockMvc.perform(delete("/api/enrollments/{enrollmentId}/admin", enrolledRecord.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "dropmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnAdminDropRoute() throws Exception {
        mockMvc.perform(delete("/api/enrollments/{enrollmentId}/admin", enrolledRecord.getId()))
                .andExpect(status().isForbidden());
    }
}