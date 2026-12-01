package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.SectionUpdateResponseDto;
import com.hsis.registrarapi.dto.UpdateCourseSectionRequestDto;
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
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SectionCapacityIntegrationTest {

    @Autowired
    private CourseService courseService;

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
    private AcademicTerm activeTerm;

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

        activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-SEC-TEST");
        activeTerm.setName("Section Capacity Test Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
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

    private Course createCourse(String code, int maxCapacity) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle("Course " + code);
        c.setCredits(3);
        c.setMaxCapacity(maxCapacity);
        c.setTerm(activeTerm);
        return courseRepository.save(c);
    }

    @Test
    void expandCapacity_promotesWaitlistedStudentsInStrictFifoOrder() {
        Course course = createCourse("SEC401", 1);

        User s1 = createStudent("sec.s1@university.edu", "Abel", "Tadesse");
        User s2 = createStudent("sec.s2@university.edu", "Bethlehem", "Girma");
        User s3 = createStudent("sec.s3@university.edu", "Caleb", "Mekonnen");
        User s4 = createStudent("sec.s4@university.edu", "Dagmawit", "Alemu");

        // Fill the single available seat with s1
        Enrollment e1 = enrollmentService.enrollStudent(s1.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Approved", "advisor@university.edu");

        // Place s2, s3, s4 onto the waitlist with deterministic FIFO timestamps
        Enrollment e2 = enrollmentService.enrollStudent(s2.getEmail(), course.getId());
        Enrollment e3 = enrollmentService.enrollStudent(s3.getEmail(), course.getId());
        Enrollment e4 = enrollmentService.enrollStudent(s4.getEmail(), course.getId());

        LocalDateTime base = LocalDateTime.now();
        e2.setEnrollmentDate(base.minusMinutes(30));
        e3.setEnrollmentDate(base.minusMinutes(20));
        e4.setEnrollmentDate(base.minusMinutes(10));
        enrollmentRepository.saveAll(List.of(e2, e3, e4));

        assertEquals("WAITLISTED", e2.getStatus());
        assertEquals("WAITLISTED", e3.getStatus());
        assertEquals("WAITLISTED", e4.getStatus());

        // Expand capacity from 1 -> 3 (+2 seats) and update schedule/room
        SectionUpdateResponseDto result = courseService.updateSectionAndPromoteWaitlist(
                course.getId(),
                new UpdateCourseSectionRequestDto(
                        3,
                        "MON,WED",
                        LocalTime.of(10, 0),
                        LocalTime.of(11, 30),
                        "Auditorium 201"
                ),
                "registrar@university.edu"
        );

        assertEquals(1, result.previousCapacity());
        assertEquals(3, result.newCapacity());
        assertEquals(2, result.promotedCount());
        assertEquals(List.of(s2.getEmail(), s3.getEmail()), result.promotedStudentEmails());
        assertEquals("Auditorium 201", result.course().getRoom());
        assertEquals("MON,WED", result.course().getMeetingDays());
        assertEquals(1L, result.course().getWaitlistCount());

        // Verify s2 & s3 moved to PENDING_APPROVAL while s4 remains WAITLISTED
        assertEquals("PENDING_APPROVAL", enrollmentRepository.findById(e2.getId()).orElseThrow().getStatus());
        assertEquals("PENDING_APPROVAL", enrollmentRepository.findById(e3.getId()).orElseThrow().getStatus());
        assertEquals("WAITLISTED", enrollmentRepository.findById(e4.getId()).orElseThrow().getStatus());
    }

    @Test
    void reduceCapacity_blocksShrinkingBelowCommittedSeats() {
        Course course = createCourse("SEC402", 3);

        User s1 = createStudent("sec.floor1@university.edu", "Elias", "Kassa");
        User s2 = createStudent("sec.floor2@university.edu", "Fikirte", "Bekele");

        Enrollment e1 = enrollmentService.enrollStudent(s1.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Approved", "advisor@university.edu");
        // Leave e2 in PENDING_APPROVAL -> 2 committed seats total
        enrollmentService.enrollStudent(s2.getEmail(), course.getId());

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> courseService.updateSectionAndPromoteWaitlist(
                        course.getId(),
                        new UpdateCourseSectionRequestDto(1, null, null, null, null),
                        "registrar@university.edu"
                )
        );
        assertTrue(ex.getMessage().contains("Cannot reduce capacity to 1"));

        // Reducing to 2 (matching committed seats) succeeds with 0 promotions
        SectionUpdateResponseDto okResult = courseService.updateSectionAndPromoteWaitlist(
                course.getId(),
                new UpdateCourseSectionRequestDto(2, "TUE,THU", LocalTime.of(14, 0), LocalTime.of(15, 30), "Lab 4"),
                "registrar@university.edu"
        );
        assertEquals(2, okResult.newCapacity());
        assertEquals(0, okResult.promotedCount());
    }
}