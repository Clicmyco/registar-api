package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.HoldClearanceRequestDto;
import com.hsis.registrarapi.dto.ResolveClearanceRequestDto;
import com.hsis.registrarapi.dto.SubmitClearanceRequestDto;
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
class HoldClearanceIntegrationTest {

    @Autowired
    private HoldClearanceService holdClearanceService;

    @Autowired
    private EnrollmentService enrollmentService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AcademicHoldRepository academicHoldRepository;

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
        activeTerm.setCode("2026-CLR-TEST");
        activeTerm.setName("Clearance Test Term");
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

    private AcademicHold createActiveHold(User student, String holdType, String reason) {
        AcademicHold hold = new AcademicHold();
        hold.setStudent(student);
        hold.setHoldType(holdType);
        hold.setReason(reason);
        hold.setActive(true);
        hold.setPlacedByEmail("registrar@university.edu");
        hold.setPlacedAt(LocalDateTime.now());
        return academicHoldRepository.save(hold);
    }

    @Test
    void submitClearanceRequest_enforcesOwnershipAndPreventsDuplicatePending() {
        User owner = createStudent("clr.owner@university.edu", "Kidist", "Tadesse");
        User intruder = createStudent("clr.other@university.edu", "Bereket", "Hailu");
        AcademicHold hold = createActiveHold(owner, "FINANCIAL", "Library & lab fee balance");

        // 1. Another student cannot submit clearance for someone else's hold
        RuntimeException ownershipEx = assertThrows(
                RuntimeException.class,
                () -> holdClearanceService.submitClearanceRequest(
                        new SubmitClearanceRequestDto(hold.getId(), "Trying to clear", null),
                        intruder.getEmail()
                )
        );
        assertTrue(ownershipEx.getMessage().contains("own account"));

        // 2. Owner submits valid clearance request -> PENDING
        HoldClearanceRequestDto created = holdClearanceService.submitClearanceRequest(
                new SubmitClearanceRequestDto(hold.getId(), "Paid full balance at cashier", "RCP-2026-441"),
                owner.getEmail()
        );
        assertEquals("PENDING", created.status());
        assertEquals("RCP-2026-441", created.referenceNumber());

        // 3. Duplicate submission while PENDING is blocked
        RuntimeException duplicateEx = assertThrows(
                RuntimeException.class,
                () -> holdClearanceService.submitClearanceRequest(
                        new SubmitClearanceRequestDto(hold.getId(), "Submitting again", null),
                        owner.getEmail()
                )
        );
        assertTrue(duplicateEx.getMessage().contains("already pending"));
    }

    @Test
    void resolveClearanceRequest_approvalLiftsHoldAndUnlocksRegistration() {
        User student = createStudent("clr.approve@university.edu", "Nahom", "Getachew");
        AcademicHold hold = createActiveHold(student, "ADVISING", "Mandatory degree plan check-in");

        Course course = new Course();
        course.setCourseCode("CLR101");
        course.setTitle("Software Verification");
        course.setCredits(3);
        course.setMaxCapacity(30);
        course.setTerm(activeTerm);
        course = courseRepository.save(course);

        Long courseId = course.getId();

        // Blocked before clearance approval
        assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), courseId)
        );

        HoldClearanceRequestDto submitted = holdClearanceService.submitClearanceRequest(
                new SubmitClearanceRequestDto(hold.getId(), "Completed advising session", "ADV-772"),
                student.getEmail()
        );

        // Staff approves clearance -> automatically lifts hold
        HoldClearanceRequestDto resolved = holdClearanceService.resolveClearanceRequest(
                submitted.id(),
                new ResolveClearanceRequestDto(true, "Advising session verified"),
                "advisor@university.edu"
        );

        assertEquals("APPROVED", resolved.status());
        assertEquals("advisor@university.edu", resolved.reviewedByEmail());

        AcademicHold updatedHold = academicHoldRepository.findById(hold.getId()).orElseThrow();
        assertFalse(updatedHold.isActive());

        // Registration now succeeds
        Enrollment enrollment = enrollmentService.enrollStudent(student.getEmail(), courseId);
        assertEquals("PENDING_APPROVAL", enrollment.getStatus());
    }

    @Test
    void resolveClearanceRequest_rejectionKeepsHoldActiveAndAllowsResubmission() {
        User student = createStudent("clr.reject@university.edu", "Rahel", "Solomon");
        AcademicHold hold = createActiveHold(student, "FINANCIAL", "Spring semester tuition");

        HoldClearanceRequestDto first = holdClearanceService.submitClearanceRequest(
                new SubmitClearanceRequestDto(hold.getId(), "Uploaded partial transfer", "TXN-100"),
                student.getEmail()
        );

        HoldClearanceRequestDto rejected = holdClearanceService.resolveClearanceRequest(
                first.id(),
                new ResolveClearanceRequestDto(false, "Receipt shows partial amount only"),
                "bursar@university.edu"
        );

        assertEquals("REJECTED", rejected.status());
        assertEquals("Receipt shows partial amount only", rejected.reviewerNote());

        // Hold remains active
        assertTrue(academicHoldRepository.findById(hold.getId()).orElseThrow().isActive());

        // Student can submit a new clearance request with full receipt
        HoldClearanceRequestDto resubmitted = holdClearanceService.submitClearanceRequest(
                new SubmitClearanceRequestDto(hold.getId(), "Remaining balance paid in full", "TXN-101"),
                student.getEmail()
        );
        assertEquals("PENDING", resubmitted.status());
    }
}