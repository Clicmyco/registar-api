package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.StudentStandingEvaluationDto;
import com.hsis.registrarapi.dto.TermStandingSummaryDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicHoldRepository;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AcademicStandingIntegrationTest {

    @Autowired
    private AcademicStandingService academicStandingService;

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
    private AcademicHoldRepository academicHoldRepository;

    private Role studentRole;
    private AcademicTerm term;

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

        term = new AcademicTerm();
        term.setCode("2026-STAND-TEST");
        term.setName("Standing Evaluation Semester");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(true);
        term = academicTermRepository.save(term);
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

    private Course createCourse(String code, int credits) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle("Course " + code);
        c.setCredits(credits);
        c.setMaxCapacity(50);
        c.setTerm(term);
        return courseRepository.save(c);
    }

    private void enrollAndGrade(User student, Course course, String grade) {
        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "Approved", "advisor@university.edu");
        if (grade != null) {
            enrollmentService.assignGrade(enr.getId(), grade);
        }
    }

    @Test
    void previewAndCommit_classifiesStandingsAndPlacesProbationHoldsIdempotently() {
        User deansListStudent = createStudent("stand.deans@university.edu", "Selam", "Tadesse");
        User goodStudent = createStudent("stand.good@university.edu", "Dawit", "Girma");
        User probationStudent = createStudent("stand.prob@university.edu", "Biniam", "Kassa");
        User inProgressStudent = createStudent("stand.ip@university.edu", "Meron", "Alemu");

        Course c1 = createCourse("STD101", 3);
        Course c2 = createCourse("STD102", 3);
        Course c3 = createCourse("STD103", 3);
        Course c4 = createCourse("STD104", 3);

        // 1. Dean's List: 12 earned credits, 3.94 GPA (>= 3.50 & >= 12 Cr)
        enrollAndGrade(deansListStudent, c1, "A");
        enrollAndGrade(deansListStudent, c2, "A");
        enrollAndGrade(deansListStudent, c3, "A-");
        enrollAndGrade(deansListStudent, c4, "A");

        // 2. Good Standing: 6 earned credits, 3.50 GPA (< 12 Cr threshold for Dean's List)
        enrollAndGrade(goodStudent, c1, "A");
        enrollAndGrade(goodStudent, c2, "B");

        // 3. Academic Probation: 0.50 cumulative GPA (< 2.00)
        enrollAndGrade(probationStudent, c1, "D");
        enrollAndGrade(probationStudent, c2, "F");

        // 4. In Progress: enrolled with no graded credits yet
        enrollAndGrade(inProgressStudent, c1, null);

        // Dry-run preview must not place holds
        TermStandingSummaryDto preview = academicStandingService.previewTermStanding(term.getId());
        assertTrue(preview.previewOnly());
        assertEquals(4, preview.totalStudentsEvaluated());
        assertEquals(1, preview.deansListCount());
        assertEquals(1, preview.goodStandingCount());
        assertEquals(1, preview.probationCount());
        assertEquals(1, preview.inProgressCount());
        assertEquals(0, preview.newProbationHoldsPlaced());

        long holdsBeforeCommit = academicHoldRepository.findAll().stream()
                .filter(h -> h.isActive()
                        && h.getStudent().getId().equals(probationStudent.getId())
                        && "ACADEMIC_PROBATION".equals(h.getHoldType()))
                .count();
        assertEquals(0, holdsBeforeCommit);

        // Official commit places 1 ACADEMIC_PROBATION hold on probationStudent
        TermStandingSummaryDto committed = academicStandingService.evaluateAndCommitTermStanding(
                term.getId(),
                true,
                "registrar@university.edu"
        );
        assertFalse(committed.previewOnly());
        assertEquals(1, committed.newProbationHoldsPlaced());

        StudentStandingEvaluationDto probRow = committed.students().stream()
                .filter(s -> s.studentId().equals(probationStudent.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals("Academic Probation", probRow.academicStanding());
        assertEquals(0.50, probRow.cumulativeGpa(), 0.01);
        assertTrue(probRow.probationHoldActive());
        assertTrue(probRow.probationHoldNewlyPlaced());

        // Re-running evaluation is idempotent and does not duplicate active probation holds
        TermStandingSummaryDto secondRun = academicStandingService.evaluateAndCommitTermStanding(
                term.getId(),
                true,
                "registrar@university.edu"
        );
        assertEquals(0, secondRun.newProbationHoldsPlaced());

        long totalActiveHolds = academicHoldRepository.findAll().stream()
                .filter(h -> h.isActive()
                        && h.getStudent().getId().equals(probationStudent.getId())
                        && "ACADEMIC_PROBATION".equals(h.getHoldType()))
                .count();
        assertEquals(1, totalActiveHolds);
    }

    @Test
    void evaluateWithHoldsDisabled_flagsProbationWithoutPlacingHold() {
        User lowGpaStudent = createStudent("stand.nohold@university.edu", "Kidist", "Bekele");
        Course c1 = createCourse("STD201", 4);
        enrollAndGrade(lowGpaStudent, c1, "D"); // 1.00 GPA

        TermStandingSummaryDto summary = academicStandingService.evaluateAndCommitTermStanding(
                term.getId(),
                false,
                "registrar@university.edu"
        );

        assertEquals(1, summary.probationCount());
        assertEquals(0, summary.newProbationHoldsPlaced());
        assertFalse(summary.students().get(0).probationHoldActive());
    }
}