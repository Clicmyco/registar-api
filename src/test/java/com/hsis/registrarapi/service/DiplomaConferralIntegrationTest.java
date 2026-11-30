package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.DegreeRequirementRequestDto;
import com.hsis.registrarapi.dto.ReviewGraduationPetitionDto;
import com.hsis.registrarapi.dto.SubmitGraduationPetitionDto;
import com.hsis.registrarapi.dto.TranscriptDto;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DiplomaConferralIntegrationTest {

    @Autowired
    private TranscriptPdfService transcriptPdfService;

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
        activeTerm.setCode("2026-DIP-TEST");
        activeTerm.setName("Diploma Conferral Test Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }

    private User createEligibleGraduate(String email, String firstName, String lastName, String programCode) {
        User student = new User();
        student.setFirstName(firstName);
        student.setLastName(lastName);
        student.setEmail(email);
        student.setPasswordHash("hashed-password");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Course capstone = new Course();
        capstone.setCourseCode("DIP490");
        capstone.setTitle("Honors Capstone Thesis");
        capstone.setCredits(4);
        capstone.setMaxCapacity(30);
        capstone.setTerm(activeTerm);
        capstone = courseRepository.save(capstone);

        degreeAuditService.addRequirement(new DegreeRequirementRequestDto(
                programCode, "B.Sc. Computer Science", "CORE", capstone.getId(), 4, "Capstone"
        ));

        Enrollment enrollment = enrollmentService.enrollStudent(student.getEmail(), capstone.getId());
        enrollmentService.reviewEnrollment(enrollment.getId(), true, "Approved", "advisor@university.edu");
        enrollmentService.assignGrade(enrollment.getId(), "A");

        return student;
    }

    @Test
    void conferredDegree_stampsTranscriptVerificationAndGeneratesValidDiplomaPdf() {
        User graduate = createEligibleGraduate("dip.grad@university.edu", "Bethlehem", "Asfaw", "BSC-DIP1");

        // 1. Before conferral: diploma download is blocked and transcript has no conferred degree
        TranscriptDto preConferral = enrollmentService.getStudentTranscript(graduate.getEmail());
        assertNull(preConferral.conferredProgramName());

        RuntimeException blockedEx = assertThrows(
                RuntimeException.class,
                () -> transcriptPdfService.generateDiplomaPdfForEmail(graduate.getEmail())
        );
        assertTrue(blockedEx.getMessage().contains("only available after degree conferral"));

        // 2. Submit and confer graduation petition
        var petition = graduationService.submitPetition(
                new SubmitGraduationPetitionDto(
                        "BSC-DIP1",
                        "Bethlehem Asfaw Tadesse",
                        activeTerm.getId(),
                        null
                ),
                graduate.getEmail()
        );

        graduationService.reviewPetition(
                petition.id(),
                new ReviewGraduationPetitionDto("CONFER", "Conferred with distinction"),
                "registrar@university.edu",
                true
        );

        // 3. Post-conferral transcript reflects conferred degree and rotates verification hash
        TranscriptDto postConferral = enrollmentService.getStudentTranscript(graduate.getEmail());
        assertEquals("BSC-DIP1", postConferral.conferredProgramCode());
        assertEquals("B.Sc. Computer Science", postConferral.conferredProgramName());
        assertEquals("Bethlehem Asfaw Tadesse", postConferral.conferredDiplomaName());
        assertNotNull(postConferral.conferredAt());
        assertNotEquals(preConferral.verificationCode(), postConferral.verificationCode());

        // 4. Public verification lookup includes the conferred degree stamp
        TranscriptVerificationResponseDto verified =
                enrollmentService.verifyTranscriptCode(postConferral.verificationCode());
        assertTrue(verified.valid());
        assertEquals("BSC-DIP1", verified.conferredProgramCode());
        assertEquals("B.Sc. Computer Science", verified.conferredProgramName());
        assertEquals("Bethlehem Asfaw Tadesse", verified.conferredDiplomaName());
        assertNotNull(verified.conferredAt());

        // 5. Both stamped transcript PDF and landscape diploma PDF render valid %PDF- bytes
        byte[] stampedTranscriptPdf = transcriptPdfService.generateTranscriptPdfForEmail(graduate.getEmail());
        assertEquals("%PDF-", new String(stampedTranscriptPdf, 0, 5, StandardCharsets.US_ASCII));

        byte[] diplomaPdf = transcriptPdfService.generateDiplomaPdfForEmail(graduate.getEmail());
        assertTrue(diplomaPdf.length > 500);
        assertEquals("%PDF-", new String(diplomaPdf, 0, 5, StandardCharsets.US_ASCII));
    }
}