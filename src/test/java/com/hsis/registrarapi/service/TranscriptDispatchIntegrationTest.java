package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.TranscriptDispatchRequestDto;
import com.hsis.registrarapi.dto.TranscriptDispatchResponseDto;
import com.hsis.registrarapi.dto.TranscriptVerificationResponseDto;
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
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Set;


import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;


@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TranscriptDispatchIntegrationTest {

    @Autowired
    private TranscriptPdfService transcriptPdfService;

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
    private AcademicTerm activeTerm;


      @MockitoBean
      private JavaMailSender mailSender;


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
        activeTerm.setCode("2026-TRN-TEST");
        activeTerm.setName("Transcript Dispatch Test Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }
    @BeforeEach
void stubMailSender() {
    // without this, createMimeMessage() returns null on a mock
    when(mailSender.createMimeMessage())
            .thenAnswer(invocation -> new MimeMessage((Session) null));
}

    private User createGradedStudent(String email, String firstName, String lastName) {
        User student = new User();
        student.setFirstName(firstName);
        student.setLastName(lastName);
        student.setEmail(email);
        student.setPasswordHash("hashed-password");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Course course = new Course();
        course.setCourseCode("TRN401");
        course.setTitle("Distributed Cloud Architecture");
        course.setCredits(4);
        course.setMaxCapacity(30);
        course.setTerm(activeTerm);
        course = courseRepository.save(course);

        Enrollment enrollment = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enrollment.getId(), true, "Approved", "advisor@university.edu");
        enrollmentService.assignGrade(enrollment.getId(), "A");

        return student;
    }

    @Test
    void dispatchTranscriptForEmail_generatesValidPdfAndVerifiableCode() {
        User student = createGradedStudent("trn.student@university.edu", "Selamawit", "Bekele");

        byte[] pdfBytes = transcriptPdfService.generateTranscriptPdfForEmail(student.getEmail());
        assertNotNull(pdfBytes);
        assertTrue(pdfBytes.length > 500);
        String pdfHeader = new String(pdfBytes, 0, 5, StandardCharsets.US_ASCII);
        assertEquals("%PDF-", pdfHeader);

        TranscriptDispatchResponseDto response = transcriptPdfService.dispatchTranscriptForEmail(
                student.getEmail(),
                new TranscriptDispatchRequestDto(
                        "Graduate Admissions Office",
                        "admissions@ethiopia-tech.edu",
                        "Ethiopia Institute of Technology",
                        "M.Sc. Computer Science Application #2026-991"
                )
        );

        assertEquals("Selamawit Bekele", response.studentName());
        assertEquals(student.getEmail(), response.studentEmail());
        assertEquals("Graduate Admissions Office", response.recipientName());
        assertEquals("admissions@ethiopia-tech.edu", response.recipientEmail());
        assertEquals("Ethiopia Institute of Technology", response.organizationName());
        assertEquals(student.getEmail(), response.dispatchedBy());
        assertNotNull(response.verificationCode());
        assertTrue(response.verificationCode().startsWith("HSIS-"));
        assertNotNull(response.dispatchedAt());

        // Verify the stamped code resolves cleanly on the public transcript verifier
        TranscriptVerificationResponseDto verified =
                enrollmentService.verifyTranscriptCode(response.verificationCode());
        assertTrue(verified.valid());
        assertEquals("Selamawit Bekele", verified.studentName());
        assertEquals(4.0, verified.cumulativeGpa(), 0.001);
        assertEquals(4, verified.earnedCredits());
    }

    @Test
    void dispatchTranscriptForStudentId_recordsStaffDispatcherAndHandlesBlankOrganization() {
        User student = createGradedStudent("trn.stafftarget@university.edu", "Yohannes", "Girma");

        TranscriptDispatchResponseDto response = transcriptPdfService.dispatchTranscriptForStudentId(
                student.getId(),
                new TranscriptDispatchRequestDto(
                        "HR Verification Desk",
                        "hr@commercialbank.et",
                        "   ",
                        null
                ),
                "registrar@university.edu"
        );

        assertEquals(student.getEmail(), response.studentEmail());
        assertEquals("registrar@university.edu", response.dispatchedBy());
        assertNull(response.organizationName());
        assertNotNull(response.verificationCode());
    }

    @Test
    void dispatchTranscript_throwsWhenStudentNotFound() {
        TranscriptDispatchRequestDto request = new TranscriptDispatchRequestDto(
                "Admissions",
                "admissions@example.edu",
                "Example University",
                null
        );

        RuntimeException byEmailEx = assertThrows(
                RuntimeException.class,
                () -> transcriptPdfService.dispatchTranscriptForEmail("missing.student@university.edu", request)
        );
        assertTrue(byEmailEx.getMessage().contains("Student account not found"));

        RuntimeException byIdEx = assertThrows(
                RuntimeException.class,
                () -> transcriptPdfService.dispatchTranscriptForStudentId(999999L, request, "registrar@university.edu")
        );
        assertTrue(byIdEx.getMessage().contains("Student account not found"));
    }
}