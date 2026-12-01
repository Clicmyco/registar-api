package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CourseGradebookDto;
import com.hsis.registrarapi.dto.GradebookComponentDto;
import com.hsis.registrarapi.dto.GradebookComponentRequestDto;
import com.hsis.registrarapi.dto.ScoreEntryRequestDto;
import com.hsis.registrarapi.dto.StudentGradebookRowDto;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class GradebookIntegrationTest {

    @Autowired
    private GradebookService gradebookService;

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

    private Role studentRole;
    private Role instructorRole;
    private AcademicTerm activeTerm;

    @BeforeEach
    void setUp() {
        studentRole = getOrCreateRole("ROLE_STUDENT");
        instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");

        activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-GBK-TEST");
        activeTerm.setName("Gradebook Test Semester");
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
        u.setPasswordHash("hashed-password");
        u.setActive(true);
        u.setRoles(Set.of(role));
        return userRepository.save(u);
    }

    private Course createAssignedCourse(String code, String title, int credits, User instructor) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(credits);
        c.setMaxCapacity(30);
        c.setTerm(activeTerm);
        c.setInstructor(instructor);
        return courseRepository.save(c);
    }

    @Test
    void weightedGradebook_calculatesScoresAndPublishesToOfficialTranscript() {
        User instructor = createUser("gbk.prof@university.edu", "Dr. Tewodros", "Kassa", instructorRole);
        User student = createUser("gbk.student@university.edu", "Rahel", "Mekonnen", studentRole);
        Course course = createAssignedCourse("GBK301", "Software Engineering Studio", 4, instructor);

        Enrollment enrollment = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enrollment.getId(), true, "Approved", "advisor@university.edu");

        // 1. Add syllabus components totaling 100%
        GradebookComponentDto labs = gradebookService.addComponent(
                course.getId(),
                new GradebookComponentRequestDto("Lab Assignments", 30.0, 50.0, 1),
                instructor.getEmail(),
                false
        );
        GradebookComponentDto midterm = gradebookService.addComponent(
                course.getId(),
                new GradebookComponentRequestDto("Midterm Exam", 30.0, 100.0, 2),
                instructor.getEmail(),
                false
        );
        GradebookComponentDto finalExam = gradebookService.addComponent(
                course.getId(),
                new GradebookComponentRequestDto("Final Project & Exam", 40.0, 100.0, 3),
                instructor.getEmail(),
                false
        );

        // 2. Save student scores:
        // Labs: 45/50 * 30% = 27.0%
        // Midterm: 85/100 * 30% = 25.5%
        // Final: 90/100 * 40% = 36.0%
        // Total = 88.5% -> A-
        CourseGradebookDto saved = gradebookService.saveScores(
                course.getId(),
                List.of(
                        new ScoreEntryRequestDto(enrollment.getId(), labs.id(), 45.0, "Strong lab architecture"),
                        new ScoreEntryRequestDto(enrollment.getId(), midterm.id(), 85.0, null),
                        new ScoreEntryRequestDto(enrollment.getId(), finalExam.id(), 90.0, "Excellent capstone")
                ),
                instructor.getEmail(),
                false
        );

        assertTrue(saved.readyToPublish());
        assertEquals(100.0, saved.totalConfiguredWeight(), 0.01);
        assertEquals(1, saved.students().size());

        StudentGradebookRowDto row = saved.students().get(0);
        assertEquals(88.5, row.totalWeightedScore(), 0.01);
        assertEquals("A-", row.projectedLetterGrade());
        assertNull(row.publishedGrade());

        // 3. Publish calculated final grades to official transcript
        CourseGradebookDto published = gradebookService.publishFinalGrades(
                course.getId(),
                instructor.getEmail(),
                false
        );
        assertEquals("A-", published.students().get(0).publishedGrade());

        TranscriptDto transcript = enrollmentService.getStudentTranscript(student.getEmail());
        assertEquals(3.75, transcript.cumulativeGpa(), 0.001);
        assertEquals(4, transcript.earnedCredits());

        // 4. Student can inspect own itemized assessment breakdown
        StudentGradebookRowDto studentView =
                gradebookService.getStudentCourseBreakdown(course.getId(), student.getEmail());
        assertEquals(3, studentView.scores().size());
        assertEquals(88.5, studentView.totalWeightedScore(), 0.01);
        assertEquals("A-", studentView.publishedGrade());
    }

    @Test
    void gradebook_enforces100PercentWeightCapAndBlocksPartialPublish() {
        User instructor = createUser("gbk.weights@university.edu", "Dr. Marta", "Haile", instructorRole);
        User student = createUser("gbk.weights.st@university.edu", "Natnael", "Girma", studentRole);
        Course course = createAssignedCourse("GBK302", "Operating Systems", 3, instructor);

        Enrollment enrollment = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enrollment.getId(), true, "OK", "advisor@university.edu");

        GradebookComponentDto comp = gradebookService.addComponent(
                course.getId(),
                new GradebookComponentRequestDto("Midterm", 60.0, 100.0, 1),
                instructor.getEmail(),
                false
        );

        // Adding 50% on top of 60% exceeds 100%
        RuntimeException overflowEx = assertThrows(
                RuntimeException.class,
                () -> gradebookService.addComponent(
                        course.getId(),
                        new GradebookComponentRequestDto("Final", 50.0, 100.0, 2),
                        instructor.getEmail(),
                        false
                )
        );
        assertTrue(overflowEx.getMessage().contains("cannot exceed 100%"));

        // Publishing while total weight is 60% != 100% is blocked
        gradebookService.saveScores(
                course.getId(),
                List.of(new ScoreEntryRequestDto(enrollment.getId(), comp.id(), 92.0, null)),
                instructor.getEmail(),
                false
        );

        RuntimeException partialPublishEx = assertThrows(
                RuntimeException.class,
                () -> gradebookService.publishFinalGrades(course.getId(), instructor.getEmail(), false)
        );
        assertTrue(partialPublishEx.getMessage().contains("must total exactly 100%"));
    }

    @Test
    void gradebook_blocksUnassignedInstructorAndOutOfRangeScore() {
        User assignedProf = createUser("gbk.owner@university.edu", "Dr. Dawit", "Alemu", instructorRole);
        User otherProf = createUser("gbk.other@university.edu", "Dr. Hiwot", "Tesfaye", instructorRole);
        User student = createUser("gbk.range.st@university.edu", "Yonas", "Bekele", studentRole);
        Course course = createAssignedCourse("GBK303", "Database Internals", 3, assignedProf);

        Enrollment enrollment = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enrollment.getId(), true, "OK", "advisor@university.edu");

        // Unassigned instructor cannot configure components
        RuntimeException accessEx = assertThrows(
                RuntimeException.class,
                () -> gradebookService.addComponent(
                        course.getId(),
                        new GradebookComponentRequestDto("Quiz", 20.0, 50.0, 1),
                        otherProf.getEmail(),
                        false
                )
        );
        assertTrue(accessEx.getMessage().startsWith("Access denied"));

        GradebookComponentDto quiz = gradebookService.addComponent(
                course.getId(),
                new GradebookComponentRequestDto("Quiz", 100.0, 50.0, 1),
                assignedProf.getEmail(),
                false
        );

        // Score above maxScore (55 > 50) is rejected
        RuntimeException maxEx = assertThrows(
                RuntimeException.class,
                () -> gradebookService.saveScores(
                        course.getId(),
                        List.of(new ScoreEntryRequestDto(enrollment.getId(), quiz.id(), 55.0, null)),
                        assignedProf.getEmail(),
                        false
                )
        );
        assertTrue(maxEx.getMessage().contains("cannot exceed maximum score"));
    }
}