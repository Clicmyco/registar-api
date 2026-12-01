package com.hsis.registrarapi.service;

import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DropWaitlistIntegrationTest {

    @Autowired
    private EnrollmentService enrollmentService;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    @Autowired
    private CourseRepository courseRepository;

    private Role studentRole;

    @BeforeEach
    void setUp() {
        studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });
    }

    private User createStudent(String email, String firstName, String lastName) {
        User u = new User();
        u.setFirstName(firstName);
        u.setLastName(lastName);
        u.setEmail(email);
        u.setPasswordHash("hashed-password");
        u.setActive(true);
        u.setRoles(Set.of(studentRole));
        return userRepository.save(u);
    }

    private AcademicTerm createTerm(String code, LocalDate addDropDeadline) {
        AcademicTerm term = new AcademicTerm();
        term.setCode(code);
        term.setName("Term " + code);
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(addDropDeadline);
        term.setActive(false);
        return academicTermRepository.save(term);
    }

    private Course createCourse(String code, AcademicTerm term, int maxCapacity) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle("Course " + code);
        c.setCredits(3);
        c.setMaxCapacity(maxCapacity);
        c.setTerm(term);
        return courseRepository.save(c);
    }

    @Test
    void studentDrop_beforeDeadline_autoPromotesNextWaitlistedStudentInFifoOrder() {
        AcademicTerm openWindowTerm = createTerm("2026-DROP-OPEN", LocalDate.now().plusDays(7));
        Course course = createCourse("DRP101", openWindowTerm, 1);

        User s1 = createStudent("drop.s1@university.edu", "Abel", "Tadesse");
        User s2 = createStudent("drop.s2@university.edu", "Selam", "Girma");
        User s3 = createStudent("drop.s3@university.edu", "Dawit", "Mekonnen");

        Enrollment e1 = enrollmentService.enrollStudent(s1.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Approved", "advisor@university.edu");

        Enrollment e2 = enrollmentService.enrollStudent(s2.getEmail(), course.getId());
        Enrollment e3 = enrollmentService.enrollStudent(s3.getEmail(), course.getId());

        LocalDateTime now = LocalDateTime.now();
        e2.setEnrollmentDate(now.minusMinutes(20));
        e3.setEnrollmentDate(now.minusMinutes(10));
        enrollmentRepository.saveAll(List.of(e2, e3));

        assertEquals("WAITLISTED", e2.getStatus());
        assertEquals("WAITLISTED", e3.getStatus());

        // s1 drops before add/drop deadline -> e2 promoted to PENDING_APPROVAL, e3 remains WAITLISTED
        enrollmentService.dropCourse(s1.getEmail(), e1.getId());

        assertEquals("DROPPED", enrollmentRepository.findById(e1.getId()).orElseThrow().getStatus());
        assertEquals("PENDING_APPROVAL", enrollmentRepository.findById(e2.getId()).orElseThrow().getStatus());
        assertEquals("WAITLISTED", enrollmentRepository.findById(e3.getId()).orElseThrow().getStatus());
    }

    @Test
    void studentDrop_afterDeadline_isBlocked_whileAdminDropSucceedsAndPromotesWaitlist() {
        AcademicTerm closedWindowTerm = createTerm("2026-DROP-CLOSED", LocalDate.now().minusDays(1));
        Course course = createCourse("DRP102", closedWindowTerm, 1);

        User s1 = createStudent("drop.late1@university.edu", "Hanna", "Bekele");
        User s2 = createStudent("drop.late2@university.edu", "Yonas", "Alemu");

        Enrollment e1 = enrollmentService.enrollStudent(s1.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Approved", "advisor@university.edu");

        Enrollment e2 = enrollmentService.enrollStudent(s2.getEmail(), course.getId());
        assertEquals("WAITLISTED", e2.getStatus());

        // Student self-drop after addDropDeadline is rejected
        RuntimeException deadlineEx = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.dropCourse(s1.getEmail(), e1.getId())
        );
        assertTrue(deadlineEx.getMessage().contains("add/drop deadline"));
        assertEquals("ENROLLED", enrollmentRepository.findById(e1.getId()).orElseThrow().getStatus());

        // Staff administrative drop bypasses student cutoff and promotes e2
        String resultMessage = enrollmentService.adminDropEnrollment(
                e1.getId(),
                "Approved late withdrawal",
                "advisor@university.edu"
        );
        assertTrue(resultMessage.contains(s2.getEmail()));
        assertEquals("DROPPED", enrollmentRepository.findById(e1.getId()).orElseThrow().getStatus());
        assertEquals("PENDING_APPROVAL", enrollmentRepository.findById(e2.getId()).orElseThrow().getStatus());
    }
}