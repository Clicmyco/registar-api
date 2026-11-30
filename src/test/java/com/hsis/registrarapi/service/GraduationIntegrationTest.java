package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.DegreeRequirementRequestDto;
import com.hsis.registrarapi.dto.GraduationPetitionDto;
import com.hsis.registrarapi.dto.ReviewGraduationPetitionDto;
import com.hsis.registrarapi.dto.SubmitGraduationPetitionDto;
import com.hsis.registrarapi.entity.AcademicHold;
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
import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class GraduationIntegrationTest {

    @Autowired
    private GraduationService graduationService;

    @Autowired
    private DegreeAuditService degreeAuditService;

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
        activeTerm.setCode("2026-GRAD-TEST");
        activeTerm.setName("Graduation Test Semester");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }

    private User createStudent(String email, String firstName, String lastName) {
        User student = new User();
        student.setFirstName(firstName);
        student.setLastName(lastName);
        student.setEmail(email);
        student.setPasswordHash("hashed-password");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        return userRepository.save(student);
    }

    private Course createCourse(String code, String title, int credits) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(credits);
        c.setMaxCapacity(30);
        c.setTerm(activeTerm);
        return courseRepository.save(c);
    }

    private void completeCourseWithGrade(User student, Course course, String grade) {
        Enrollment enrollment = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enrollment.getId(), true, "Approved", "advisor@university.edu");
        enrollmentService.assignGrade(enrollment.getId(), grade);
    }

    @Test
    void graduationLifecycle_enforcesEligibilityAndSupportsApproveThenConfer() {
        User student = createStudent("grad.candidate@university.edu", "Mahlet", "Tsegaye");
        Course core1 = createCourse("GRD401", "Senior Capstone I", 4);
        Course core2 = createCourse("GRD402", "Senior Capstone II", 4);

        degreeAuditService.addRequirement(new DegreeRequirementRequestDto(
                "BSC-GRAD", "B.Sc. Software Engineering", "CORE", core1.getId(), 4, "Capstone I"
        ));
        degreeAuditService.addRequirement(new DegreeRequirementRequestDto(
                "BSC-GRAD", "B.Sc. Software Engineering", "CORE", core2.getId(), 4, "Capstone II"
        ));

        // 1. Incomplete credits -> blocked
        completeCourseWithGrade(student, core1, "A");
        RuntimeException incompleteEx = assertThrows(
                RuntimeException.class,
                () -> graduationService.submitPetition(
                        new SubmitGraduationPetitionDto("BSC-GRAD", "Mahlet Tsegaye", activeTerm.getId(), null),
                        student.getEmail()
                )
        );
        assertTrue(incompleteEx.getMessage().contains("Degree requirements incomplete"));

        // 2. Complete remaining requirement -> eligible
        completeCourseWithGrade(student, core2, "A-");

        GraduationPetitionDto submitted = graduationService.submitPetition(
                new SubmitGraduationPetitionDto(
                        "BSC-GRAD",
                        "Mahlet Tsegaye Worku",
                        activeTerm.getId(),
                        "Honors candidate"
                ),
                student.getEmail()
        );
        assertEquals("PENDING", submitted.status());
        assertEquals("Mahlet Tsegaye Worku", submitted.diplomaName());
        assertEquals(8, submitted.completedCreditsSnapshot());
        assertEquals(8, submitted.requiredCreditsSnapshot());

        // 3. Duplicate active application blocked
        assertThrows(
                RuntimeException.class,
                () -> graduationService.submitPetition(
                        new SubmitGraduationPetitionDto("BSC-GRAD", "Mahlet Tsegaye", activeTerm.getId(), null),
                        student.getEmail()
                )
        );

        // 4. Advisor clears application -> APPROVED, but cannot CONFER
        assertThrows(
                RuntimeException.class,
                () -> graduationService.reviewPetition(
                        submitted.id(),
                        new ReviewGraduationPetitionDto("CONFER", "Trying to confer as advisor"),
                        "advisor@university.edu",
                        false
                )
        );

        GraduationPetitionDto cleared = graduationService.reviewPetition(
                submitted.id(),
                new ReviewGraduationPetitionDto("APPROVE", "All departmental requirements verified"),
                "advisor@university.edu",
                false
        );
        assertEquals("APPROVED", cleared.status());
        assertEquals("advisor@university.edu", cleared.reviewedByEmail());

        // 5. Registrar officially confers degree -> CONFERRED
        GraduationPetitionDto conferred = graduationService.reviewPetition(
                submitted.id(),
                new ReviewGraduationPetitionDto("CONFER", "Conferred Fall 2026 Commencement"),
                "registrar@university.edu",
                true
        );
        assertEquals("CONFERRED", conferred.status());
        assertEquals("registrar@university.edu", conferred.conferredByEmail());
        assertNotNull(conferred.conferredAt());
    }

    @Test
    void submitPetition_blocksActiveHoldAndLowGpa() {
        User heldStudent = createStudent("grad.held@university.edu", "Samuel", "Bekele");
        User lowGpaStudent = createStudent("grad.lowgpa@university.edu", "Tigist", "Abebe");
        Course capstone = createCourse("GRD499", "Thesis Project", 4);

        degreeAuditService.addRequirement(new DegreeRequirementRequestDto(
                "BSC-HOLD", "B.Sc. Computer Science", "CORE", capstone.getId(), 4, "Thesis"
        ));

        completeCourseWithGrade(heldStudent, capstone, "A");
        completeCourseWithGrade(lowGpaStudent, capstone, "D");

        // Place active financial hold on heldStudent
        AcademicHold hold = new AcademicHold();
        hold.setStudent(heldStudent);
        hold.setHoldType("FINANCIAL");
        hold.setReason("Graduation gown & library balance");
        hold.setActive(true);
        hold.setPlacedByEmail("bursar@university.edu");
        hold.setPlacedAt(LocalDateTime.now());
        academicHoldRepository.save(hold);

        assertThrows(
                RuntimeException.class,
                () -> graduationService.submitPetition(
                        new SubmitGraduationPetitionDto("BSC-HOLD", "Samuel Bekele", activeTerm.getId(), null),
                        heldStudent.getEmail()
                )
        );

        // Low GPA (1.00 < 2.00) blocked
        RuntimeException gpaEx = assertThrows(
                RuntimeException.class,
                () -> graduationService.submitPetition(
                        new SubmitGraduationPetitionDto("BSC-HOLD", "Tigist Abebe", activeTerm.getId(), null),
                        lowGpaStudent.getEmail()
                )
        );
        assertTrue(gpaEx.getMessage().contains("Minimum cumulative GPA"));
    }
}