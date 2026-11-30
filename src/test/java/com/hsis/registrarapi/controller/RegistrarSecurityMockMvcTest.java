package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.TranscriptDto;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RegistrarSecurityMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private EnrollmentService enrollmentService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    @Autowired
    private CourseRepository courseRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();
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

    @Test
    void publicTranscriptVerification_allowsAnonymousAccessAndRejectsUnknownCodes() throws Exception {
        Role studentRole = getOrCreateRole("ROLE_STUDENT");
        User student = new User();
        student.setFirstName("Abel");
        student.setLastName("Tesfaye");
        student.setEmail("abel.verify@university.edu");
        student.setPasswordHash("hashed");
        student.setRoles(Set.of(studentRole));
        userRepository.save(student);

        TranscriptDto transcript = enrollmentService.getStudentTranscript(student.getEmail());

        // Anonymous valid lookup -> 200 OK
        mockMvc.perform(get("/api/public/transcripts/verify/{code}", transcript.verificationCode()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.verificationCode").value(transcript.verificationCode()))
                .andExpect(jsonPath("$.studentName").value("Abel Tesfaye"));

        // Anonymous invalid lookup -> 404 Not Found
        mockMvc.perform(get("/api/public/transcripts/verify/HSIS-2026-NONEXIST"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.valid").value(false));
    }

    @Test
    @WithMockUser(username = "instructor@university.edu", roles = {"INSTRUCTOR"})
    void getAllCourses_deniesInstructorRole() throws Exception {
        mockMvc.perform(get("/api/courses"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "student@university.edu", roles = {"STUDENT"})
    void getAllCourses_allowsStudentRole() throws Exception {
        mockMvc.perform(get("/api/courses"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "other.faculty@university.edu", roles = {"INSTRUCTOR"})
    void sendSectionAnnouncement_deniesUnassignedInstructor() throws Exception {
        Role instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");
        User assignedInstructor = new User();
        assignedInstructor.setFirstName("Dr");
        assignedInstructor.setLastName("Owner");
        assignedInstructor.setEmail("owner.faculty@university.edu");
        assignedInstructor.setPasswordHash("hashed");
        assignedInstructor.setRoles(Set.of(instructorRole));
        userRepository.save(assignedInstructor);

        Course course = new Course();
        course.setCourseCode("CS501");
        course.setTitle("Distributed Systems");
        course.setCredits(3);
        course.setMaxCapacity(25);
        course.setInstructor(assignedInstructor);
        course = courseRepository.save(course);

        String payload = """
                {
                  "subject": "Midterm Schedule",
                  "message": "Exam will be held in Hall B."
                }
                """;

        mockMvc.perform(post("/api/courses/{courseId}/announcements", course.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "owner.faculty@university.edu", roles = {"INSTRUCTOR"})
    void sendSectionAnnouncement_allowsAssignedInstructorAndNotifiesEnrolledStudents() throws Exception {
        Role instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");
        Role studentRole = getOrCreateRole("ROLE_STUDENT");

        User assignedInstructor = new User();
        assignedInstructor.setFirstName("Dr");
        assignedInstructor.setLastName("Owner");
        assignedInstructor.setEmail("owner.faculty@university.edu");
        assignedInstructor.setPasswordHash("hashed");
        assignedInstructor.setRoles(Set.of(instructorRole));
        userRepository.save(assignedInstructor);

        User student = new User();
        student.setFirstName("Liya");
        student.setLastName("Mekonnen");
        student.setEmail("liya@university.edu");
        student.setPasswordHash("hashed");
        student.setRoles(Set.of(studentRole));
        userRepository.save(student);

        AcademicTerm term = new AcademicTerm();
        term.setCode("2026-ANN-TEST");
        term.setName("Announcement Test Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(10));
        term.setActive(true);
        term = academicTermRepository.save(term);

        Course course = new Course();
        course.setCourseCode("CS502");
        course.setTitle("Cloud Architecture");
        course.setCredits(3);
        course.setMaxCapacity(25);
        course.setTerm(term);
        course.setInstructor(assignedInstructor);
        course = courseRepository.save(course);

        Enrollment req = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(req.getId(), true, "Approved", "advisor@university.edu");

        String payload = """
                {
                  "subject": "Lab Submission Reminder",
                  "message": "Please push your Docker Compose configs by Friday."
                }
                """;

        mockMvc.perform(post("/api/courses/{courseId}/announcements", course.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientCount").value(1));
    }
}