package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.GradebookComponentRequestDto;
import com.hsis.registrarapi.dto.ScoreEntryRequestDto;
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
import com.hsis.registrarapi.service.GradebookService;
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
import java.util.List;
import java.util.Set;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class GradebookMockMvcTest {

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

    @Autowired
    private GradebookService gradebookService;

    private MockMvc mockMvc;
    private AcademicTerm activeTerm;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-GBKMVC-TEST");
        activeTerm.setName("Gradebook MockMvc Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }

    private Role getOrCreateRole(String name) {
        return roleRepository.findAll().stream()
                .filter(r -> name.equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName(name);
                    return roleRepository.save(r);
                });
    }

    private User createUser(String email, String firstName, String lastName, Role role) {
        User u = new User();
        u.setFirstName(firstName);
        u.setLastName(lastName);
        u.setEmail(email);
        u.setPasswordHash("hashed");
        u.setActive(true);
        u.setRoles(Set.of(role));
        return userRepository.save(u);
    }

    private Course createCourse(String code, User instructor) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle("Gradebook Course " + code);
        c.setCredits(3);
        c.setMaxCapacity(30);
        c.setTerm(activeTerm);
        c.setInstructor(instructor);
        return courseRepository.save(c);
    }

    @Test
    @WithMockUser(username = "gbkmvc.prof@university.edu", roles = {"INSTRUCTOR"})
    void assignedInstructorCanConfigureScoresAndPublish_whileUnassignedSectionReturns403() throws Exception {
        Role instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");
        Role studentRole = getOrCreateRole("ROLE_STUDENT");

        User prof = createUser("gbkmvc.prof@university.edu", "Dr. Hanna", "Tadesse", instructorRole);
        User otherProf = createUser("gbkmvc.otherprof@university.edu", "Dr. Abel", "Girma", instructorRole);
        User student = createUser("gbkmvc.enrolled@university.edu", "Saron", "Kassa", studentRole);

        Course ownCourse = createCourse("GBKM101", prof);
        Course otherCourse = createCourse("GBKM102", otherProf);

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), ownCourse.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");

        // 1. Add 100% component on own course -> 200 OK
        mockMvc.perform(post("/api/gradebook/course/{courseId}/components", ownCourse.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Comprehensive Final",
                                  "weightPercentage": 100.0,
                                  "maxScore": 100.0
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Comprehensive Final"));

        var gradebook = gradebookService.getCourseGradebook(ownCourse.getId(), prof.getEmail(), false);
        Long compId = gradebook.components().get(0).id();

        // 2. Save score -> 200 OK
        String scorePayload = """
                [
                  {
                    "enrollmentId": %d,
                    "componentId": %d,
                    "pointsEarned": 94.0
                  }
                ]
                """.formatted(enr.getId(), compId);

        mockMvc.perform(post("/api/gradebook/course/{courseId}/scores", ownCourse.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(scorePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students[0].projectedLetterGrade").value("A"));

        // 3. Publish final grade -> 200 OK
        mockMvc.perform(post("/api/gradebook/course/{courseId}/publish", ownCourse.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students[0].publishedGrade").value("A"));

        // 4. Access unassigned instructor's course -> 403 Forbidden
        mockMvc.perform(get("/api/gradebook/course/{courseId}", otherCourse.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "gbkmvc.student@university.edu", roles = {"STUDENT"})
    void studentCanViewOwnBreakdown_butReceives403OnFacultyGradebookRoutes() throws Exception {
        Role instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");
        Role studentRole = getOrCreateRole("ROLE_STUDENT");

        User prof = createUser("gbkmvc.stprof@university.edu", "Dr. Kebede", "Worku", instructorRole);
        User student = createUser("gbkmvc.student@university.edu", "Liya", "Bekele", studentRole);
        Course course = createCourse("GBKM201", prof);

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");

        var comp = gradebookService.addComponent(
                course.getId(),
                new GradebookComponentRequestDto("Final Exam", 100.0, 100.0, 1),
                prof.getEmail(),
                false
        );
        gradebookService.saveScores(
                course.getId(),
                List.of(new ScoreEntryRequestDto(enr.getId(), comp.id(), 81.0, null)),
                prof.getEmail(),
                false
        );

        // Student views own course assessment breakdown -> 200 OK
        mockMvc.perform(get("/api/gradebook/my-course/{courseId}", course.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalWeightedScore").value(81.0))
                .andExpect(jsonPath("$.projectedLetterGrade").value("B+"));

        // Student cannot open faculty gradebook -> 403 Forbidden
        mockMvc.perform(get("/api/gradebook/course/{courseId}", course.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "gbkmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarHasFullGradebookAccessAcrossSections() throws Exception {
        Role instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");
        User prof = createUser("gbkmvc.regprof@university.edu", "Dr. Solomon", "Desta", instructorRole);
        Course course = createCourse("GBKM301", prof);

        mockMvc.perform(get("/api/gradebook/course/{courseId}", course.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseCode").value("GBKM301"));
    }
}