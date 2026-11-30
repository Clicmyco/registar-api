package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.TranscriptDto;
import com.hsis.registrarapi.dto.TranscriptVerificationResponseDto;
import com.hsis.registrarapi.entity.AcademicHold;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicHoldRepository;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class EnrollmentServiceIntegrationTest {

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

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private AcademicHoldRepository academicHoldRepository;

    private AcademicTerm activeTerm;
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

        activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-FALL-TEST");
        activeTerm.setName("Fall 2026 Test Term");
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
        u.setPasswordHash("hashed-test-password");
        u.setActive(true);
        u.setRoles(Set.of(studentRole));
        return userRepository.save(u);
    }

    private Course createCourse(
            String code,
            String title,
            int credits,
            int capacity,
            Course prereq,
            String days,
            LocalTime start,
            LocalTime end) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(credits);
        c.setMaxCapacity(capacity);
        c.setPrerequisite(prereq);
        c.setTerm(activeTerm);
        c.setMeetingDays(days);
        c.setStartTime(start);
        c.setEndTime(end);
        c.setRoom("Room 101");
        return courseRepository.save(c);
    }

    @Test
    void enrollStudent_blocksRegistrationWhenActiveHoldExists() {
        User student = createStudent("hold.student@university.edu", "Hana", "Bekele");
        Course tst101 = createCourse("TST101", "Intro to Computing", 3, 30, null, null, null, null);

        AcademicHold hold = new AcademicHold();
        hold.setStudent(student);
        hold.setHoldType("FINANCIAL");
        hold.setReason("Outstanding tuition balance");
        hold.setActive(true);
        hold.setPlacedByEmail("bursar@university.edu");
        hold.setPlacedAt(LocalDateTime.now());
        academicHoldRepository.save(hold);

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), tst101.getId())
        );
        assertTrue(ex.getMessage().toLowerCase().contains("hold"));
    }

    @Test
    void enrollStudent_enforces19CreditSemesterCap() {
        User student = createStudent("credits.student@university.edu", "Dawit", "Tadesse");

        // Enroll and approve 5 courses x 3 credits = 15 ENROLLED credits
        for (int i = 1; i <= 5; i++) {
            Course c = createCourse("TST10" + i, "Course " + i, 3, 30, null, null, null, null);
            Enrollment req = enrollmentService.enrollStudent(student.getEmail(), c.getId());
            enrollmentService.reviewEnrollment(req.getId(), true, "Approved", "advisor@university.edu");
        }

        // Submit 1 more 3-credit course (18 total credits across ENROLLED + PENDING_APPROVAL)
        Course c6 = createCourse("TST106", "Course 6", 3, 30, null, null, null, null);
        enrollmentService.enrollStudent(student.getEmail(), c6.getId());

        // Attempting a 7th 3-credit course (21 credits > 19 max) must fail
        Course c7 = createCourse("TST107", "Course 7", 3, 30, null, null, null, null);
        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), c7.getId())
        );
        assertTrue(ex.getMessage().contains("Credit limit exceeded"));
    }

    @Test
    void enrollStudent_enforcesPassingPrerequisiteGrade() {
        User student = createStudent("prereq.student@university.edu", "Selam", "Girma");
        Course tst101 = createCourse("TST101", "Programming I", 4, 30, null, null, null, null);
        Course tst201 = createCourse("TST201", "Data Structures", 4, 30, tst101, null, null, null);

        // 1. Blocked before taking prerequisite
        RuntimeException beforeTaking = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), tst201.getId())
        );
        assertTrue(beforeTaking.getMessage().contains("Prerequisite required"));

        // 2. Enroll in TST101, approve, and assign failing grade F -> still blocked
        Enrollment prereqEnrollment = enrollmentService.enrollStudent(student.getEmail(), tst101.getId());
        enrollmentService.reviewEnrollment(prereqEnrollment.getId(), true, "Approved", "advisor@university.edu");
        enrollmentService.assignGrade(prereqEnrollment.getId(), "F");

        assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), tst201.getId())
        );

        // 3. Passing grade B+ unlocks TST201
        enrollmentService.assignGrade(prereqEnrollment.getId(), "B+");
        Enrollment unlocked = enrollmentService.enrollStudent(student.getEmail(), tst201.getId());
        assertEquals("PENDING_APPROVAL", unlocked.getStatus());
    }

    @Test
    void enrollStudent_detectsMeetingDayAndTimeOverlap() {
        User student = createStudent("schedule.student@university.edu", "Yonatan", "Alemu");

        Course morningMonWed = createCourse(
                "TST301", "Algorithms", 3, 30, null,
                "MON,WED", LocalTime.of(9, 0), LocalTime.of(10, 30)
        );
        Course overlappingWedFri = createCourse(
                "TSTM201", "Linear Algebra", 3, 30, null,
                "WED,FRI", LocalTime.of(10, 0), LocalTime.of(11, 30)
        );
        Course nonOverlappingTueThu = createCourse(
                "TSTH101", "World History", 3, 30, null,
                "TUE,THU", LocalTime.of(9, 0), LocalTime.of(10, 30)
        );

        enrollmentService.enrollStudent(student.getEmail(), morningMonWed.getId());

        RuntimeException conflict = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), overlappingWedFri.getId())
        );
        assertTrue(conflict.getMessage().contains("Schedule conflict"));

        Enrollment valid = enrollmentService.enrollStudent(student.getEmail(), nonOverlappingTueThu.getId());
        assertEquals("PENDING_APPROVAL", valid.getStatus());
    }

    @Test
    void waitlist_placesOverflowOnWaitlistAndAutoPromotesFirstInLineOnDrop() {
        User s1 = createStudent("s1@university.edu", "Student", "One");
        User s2 = createStudent("s2@university.edu", "Student", "Two");
        User s3 = createStudent("s3@university.edu", "Student", "Three");

        Course seminar = createCourse("TST499", "Senior Seminar", 3, 1, null, null, null, null);

        // S1 takes the sole seat and gets approved
        Enrollment e1 = enrollmentService.enrollStudent(s1.getEmail(), seminar.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Seat confirmed", "advisor@university.edu");

        // S2 and S3 join the waitlist in FIFO order
        Enrollment e2 = enrollmentService.enrollStudent(s2.getEmail(), seminar.getId());
        Enrollment e3 = enrollmentService.enrollStudent(s3.getEmail(), seminar.getId());
        assertEquals("WAITLISTED", e2.getStatus());
        assertEquals("WAITLISTED", e3.getStatus());

        // S1 drops -> S2 auto-promotes to PENDING_APPROVAL while S3 stays WAITLISTED
        enrollmentService.dropCourse(s1.getEmail(), e1.getId());

        Enrollment updatedE2 = enrollmentRepository.findById(e2.getId()).orElseThrow();
        Enrollment updatedE3 = enrollmentRepository.findById(e3.getId()).orElseThrow();

        assertEquals("PENDING_APPROVAL", updatedE2.getStatus());
        assertEquals("WAITLISTED", updatedE3.getStatus());
    }

    @Test
    void transcriptAndVerification_computesGpaReusesHashAndNormalizesPastedCode() {
        User student = createStudent("grad.student@university.edu", "Meron", "Kebede");
        Course tst101 = createCourse("TST101", "Programming I", 4, 30, null, null, null, null);
        Course tst102 = createCourse("TST102", "Discrete Math", 3, 30, null, null, null, null);

        Enrollment e1 = enrollmentService.enrollStudent(student.getEmail(), tst101.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.assignGrade(e1.getId(), "A"); // 4.0 * 4 = 16.0

        Enrollment e2 = enrollmentService.enrollStudent(student.getEmail(), tst102.getId());
        enrollmentService.reviewEnrollment(e2.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.assignGrade(e2.getId(), "B"); // 3.0 * 3 = 9.0

        TranscriptDto first = enrollmentService.getStudentTranscript(student.getEmail());
        TranscriptDto second = enrollmentService.getStudentTranscript(student.getEmail());

        assertEquals(7, first.attemptedCredits());
        assertEquals(7, first.earnedCredits());
        assertEquals(25.0, first.totalQualityPoints());
        assertEquals(3.57, first.cumulativeGpa());
        assertEquals("Good Standing", first.academicStanding());
        assertNotNull(first.verificationCode());
        assertTrue(first.verificationCode().startsWith("HSIS-"));

        // Unchanged transcript snapshot reuses the exact same verification code
        assertEquals(first.verificationCode(), second.verificationCode());

        // Simulate PDF copy-paste replacing hyphens with spaces
        String spacedCode = first.verificationCode().replace("-", " ");
        TranscriptVerificationResponseDto verified = enrollmentService.verifyTranscriptCode(spacedCode);

        assertTrue(verified.valid());
        assertEquals(first.verificationCode(), verified.verificationCode());
        assertEquals("Meron Kebede", verified.studentName());
        assertEquals(3.57, verified.cumulativeGpa());
    }
}