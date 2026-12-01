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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SectionCapacityMockMvcTest {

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
    private Course fullCourseWithWaitlist;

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

        AcademicTerm activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-SECMVC-TEST");
        activeTerm.setName("Section MockMvc Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);

        fullCourseWithWaitlist = new Course();
        fullCourseWithWaitlist.setCourseCode("SECM101");
        fullCourseWithWaitlist.setTitle("Distributed Systems");
        fullCourseWithWaitlist.setCredits(3);
        fullCourseWithWaitlist.setMaxCapacity(1);
        fullCourseWithWaitlist.setTerm(activeTerm);
        fullCourseWithWaitlist = courseRepository.save(fullCourseWithWaitlist);

        User s1 = createStudent("secmvc.enrolled@university.edu", "Saron", "Tadesse", studentRole);
        User s2 = createStudent("secmvc.waitlist@university.edu", "Yohannes", "Girma", studentRole);

        Enrollment enr1 = enrollmentService.enrollStudent(s1.getEmail(), fullCourseWithWaitlist.getId());
        enrollmentService.reviewEnrollment(enr1.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.enrollStudent(s2.getEmail(), fullCourseWithWaitlist.getId());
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
    @WithMockUser(username = "secmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanExpandSectionAndAutoPromoteWaitlist() throws Exception {
        String payload = """
                {
                  "maxCapacity": 2,
                  "meetingDays": "MON,WED,FRI",
                  "startTime": "09:00",
                  "endTime": "10:00",
                  "room": "ICT Hall 3"
                }
                """;

        mockMvc.perform(patch("/api/courses/{courseId}/section", fullCourseWithWaitlist.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previousCapacity").value(1))
                .andExpect(jsonPath("$.newCapacity").value(2))
                .andExpect(jsonPath("$.promotedCount").value(1))
                .andExpect(jsonPath("$.promotedStudentEmails[0]").value("secmvc.waitlist@university.edu"))
                .andExpect(jsonPath("$.course.room").value("ICT Hall 3"));
    }

    @Test
    @WithMockUser(username = "secmvc.instructor@university.edu", roles = {"INSTRUCTOR"})
    void instructorReceives403OnSectionCapacityRoute() throws Exception {
        mockMvc.perform(patch("/api/courses/{courseId}/section", fullCourseWithWaitlist.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxCapacity\": 5}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "secmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnSectionCapacityRoute() throws Exception {
        mockMvc.perform(patch("/api/courses/{courseId}/section", fullCourseWithWaitlist.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxCapacity\": 5}"))
                .andExpect(status().isForbidden());
    }
}