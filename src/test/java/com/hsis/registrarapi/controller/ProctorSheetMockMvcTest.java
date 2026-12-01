package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.UpdateExamScheduleRequestDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import com.hsis.registrarapi.service.CourseService;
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
import java.time.LocalTime;
import java.util.Set;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProctorSheetMockMvcTest {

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
    private CourseService courseService;

    @Autowired
    private EnrollmentService enrollmentService;

    private MockMvc mockMvc;
    private Course course;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        Role studentRole = getOrCreateRole("ROLE_STUDENT");
        Role instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");

        AcademicTerm term = new AcademicTerm();
        term.setCode("2026-PRCMVC-TEST");
        term.setName("Proctor MockMvc Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(false);
        term = academicTermRepository.save(term);

        User assignedInstructor = new User();
        assignedInstructor.setFirstName("Dawit");
        assignedInstructor.setLastName("Tadesse");
        assignedInstructor.setEmail("prcmvc.inst@university.edu");
        assignedInstructor.setPasswordHash("hashed");
        assignedInstructor.setActive(true);
        assignedInstructor.setRoles(Set.of(instructorRole));
        assignedInstructor = userRepository.save(assignedInstructor);

        course = new Course();
        course.setCourseCode("PRCM101");
        course.setTitle("Compiler Design");
        course.setCredits(3);
        course.setMaxCapacity(25);
        course.setTerm(term);
        course.setInstructor(assignedInstructor);
        course = courseRepository.save(course);

        courseService.updateExamSchedule(
                course.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 21),
                        LocalTime.of(13, 30),
                        LocalTime.of(15, 30),
                        "Exam Hall D"
                ),
                "registrar@university.edu"
        );

        User student = new User();
        student.setFirstName("Selam");
        student.setLastName("Mekonnen");
        student.setEmail("prcmvc.student@university.edu");
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");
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
    @WithMockUser(username = "prcmvc.inst@university.edu", roles = {"INSTRUCTOR"})
    void assignedInstructorCanViewExamScheduleAndProctorSheet() throws Exception {
        mockMvc.perform(get("/api/exams/instructor/my-exams"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].courseCode").value("PRCM101"))
                .andExpect(jsonPath("$[0].scheduled").value(true));

        mockMvc.perform(get("/api/exams/course/{courseId}/proctor-sheet", course.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseCode").value("PRCM101"))
                .andExpect(jsonPath("$.examRoom").value("Exam Hall D"))
                .andExpect(jsonPath("$.enrolledCount").value(1))
                .andExpect(jsonPath("$.students[0].studentEmail").value("prcmvc.student@university.edu"));
    }

    @Test
    @WithMockUser(username = "prcmvc.other@university.edu", roles = {"INSTRUCTOR"})
    void unassignedInstructorReceives403OnProctorSheet() throws Exception {
        mockMvc.perform(get("/api/exams/course/{courseId}/proctor-sheet", course.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "prcmvc.student@university.edu", roles = {"STUDENT"})
    void studentReceives403OnInstructorExamAndProctorEndpoints() throws Exception {
        mockMvc.perform(get("/api/exams/instructor/my-exams"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/exams/course/{courseId}/proctor-sheet", course.getId()))
                .andExpect(status().isForbidden());
    }
}