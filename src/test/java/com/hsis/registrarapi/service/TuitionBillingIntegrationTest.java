package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CreateTuitionChargeRequestDto;
import com.hsis.registrarapi.dto.RecordTuitionPaymentRequestDto;
import com.hsis.registrarapi.dto.StudentTuitionStatementDto;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TuitionBillingIntegrationTest {

    @Autowired
    private TuitionBillingService tuitionBillingService;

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
        term.setCode("2026-TUIT-TEST");
        term.setName("Tuition Billing Test Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(false);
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

    private Course createCourse(String code, String title, int credits) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(credits);
        c.setMaxCapacity(30);
        c.setTerm(term);
        return courseRepository.save(c);
    }

    @Test
    void enrollmentApprovalAndDrop_assessesTuitionFeesAndAppliesDropCredits() {
        User student = createStudent("tuit.s1@university.edu", "Selam", "Tadesse");
        Course course = createCourse("TUIT101", "Software Architecture", 3);

        Enrollment pending = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(pending.getId(), true, "Approved", "advisor@university.edu");

        // 3 credits * $150.00 ($450.00) + $75.00 term fee = $525.00
        StudentTuitionStatementDto afterEnroll = tuitionBillingService.getMyStatement(student.getEmail());
        assertEquals(3, afterEnroll.activeEnrolledCredits());
        assertEquals(new BigDecimal("525.00"), afterEnroll.netAssessed());
        assertEquals(new BigDecimal("525.00"), afterEnroll.currentBalance());
        assertFalse(afterEnroll.hasFinancialHold());

        // Dropping the only course in the term credits back both tuition and term fee
        enrollmentService.dropCourse(student.getEmail(), pending.getId());

        StudentTuitionStatementDto afterDrop = tuitionBillingService.getMyStatement(student.getEmail());
        assertEquals(0, afterDrop.activeEnrolledCredits());
        assertEquals(new BigDecimal("525.00"), afterDrop.totalCreditsAndWaivers());
        assertEquals(new BigDecimal("0.00"), afterDrop.currentBalance());
    }

    @Test
    void balanceAboveThreshold_autoPlacesFinancialHoldAndBlocksRegistration_untilPaymentClearsIt() {
        User student = createStudent("tuit.s2@university.edu", "Dawit", "Girma");
        Course courseA = createCourse("TUIT201", "Distributed Computing", 4);
        Course courseB = createCourse("TUIT202", "Machine Learning", 3);

        Enrollment e1 = enrollmentService.enrollStudent(student.getEmail(), courseA.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Approved", "advisor@university.edu");

        // Assess additional $2,500.00 charge -> total $3,175.00 (> $3,000.00 auto-hold threshold)
        StudentTuitionStatementDto withHold = tuitionBillingService.assessCustomCharge(
                new CreateTuitionChargeRequestDto(
                        student.getId(),
                        term.getId(),
                        "ADJUSTMENT",
                        "Prior Semester Balance Transfer",
                        new BigDecimal("2500.00")
                ),
                "bursar@university.edu"
        );
        assertTrue(withHold.hasFinancialHold());
        assertEquals(new BigDecimal("3175.00"), withHold.currentBalance());

        // Registration must be blocked while the automated FINANCIAL hold is active
        RuntimeException blocked = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), courseB.getId())
        );
        assertTrue(blocked.getMessage().contains("Registration blocked by active FINANCIAL hold"));

        // Recording a $500.00 payment drops balance to $2,675.00 (<= $3,000.00) and auto-lifts the hold
        StudentTuitionStatementDto afterPayment = tuitionBillingService.recordPayment(
                new RecordTuitionPaymentRequestDto(
                        student.getId(),
                        term.getId(),
                        new BigDecimal("500.00"),
                        "BANK_TRANSFER",
                        "TXN-90012",
                        "Partial installment"
                ),
                "bursar@university.edu"
        );
        assertFalse(afterPayment.hasFinancialHold());
        assertEquals(new BigDecimal("2675.00"), afterPayment.currentBalance());
        assertEquals(1, afterPayment.payments().size());
        assertTrue(afterPayment.payments().get(0).receiptNumber().startsWith("RCP-"));

        // Registration is now unlocked
        Enrollment e2 = enrollmentService.enrollStudent(student.getEmail(), courseB.getId());
        assertEquals("PENDING_APPROVAL", e2.getStatus());
    }

    @Test
    void exportBursarLedgerCsv_includesStudentBalancesAndHoldStatuses() {
        User student = createStudent("tuit.s3@university.edu", "Hanna", "Alemu");
        Course course = createCourse("TUIT301", "Compiler Design", 3);

        Enrollment e1 = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Approved", "advisor@university.edu");

        String csv = tuitionBillingService.exportBursarLedgerCsv();
        assertTrue(csv.startsWith(
                "studentId,studentName,studentEmail,activeCredits,netAssessed,totalPaid,currentBalance,financialHold\n"
        ));
        assertTrue(csv.contains("tuit.s3@university.edu,3,525.00,0.00,525.00,CLEARED"));
    }
}