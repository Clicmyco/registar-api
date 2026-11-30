package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CourseOverridePetitionDto;
import com.hsis.registrarapi.dto.ResolveOverridePetitionDto;
import com.hsis.registrarapi.dto.SubmitOverridePetitionDto;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CourseOverrideIntegrationTest {

    @Autowired
    private CourseOverrideService courseOverrideService;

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
        activeTerm.setCode("2026-OVR-TEST");
        activeTerm.setName("Override Test Semester");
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

    private Course createCourse(String code, String title, int credits, Course prerequisite) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(credits);
        c.setMaxCapacity(30);
        c.setPrerequisite(prerequisite);
        c.setTerm(activeTerm);
        return courseRepository.save(c);
    }

    @Test
    void prerequisiteWaiver_blocksBeforeApprovalAndUnlocksEnrollmentAfterApproval() {
        User student = createStudent("ovr.waiver@university.edu", "Liya", "Mekonnen");
        Course ovr101 = createCourse("OVR101", "Foundations of Systems", 4, null);
        Course ovr201 = createCourse("OVR201", "Distributed Systems", 4, ovr101);
        Long targetCourseId = ovr201.getId();

        // 1. Enrollment blocked without prerequisite
        RuntimeException blocked = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), targetCourseId)
        );
        assertTrue(blocked.getMessage().contains("Prerequisite required"));

        // 2. Submit prerequisite waiver petition -> PENDING
        CourseOverridePetitionDto petition = courseOverrideService.submitPetition(
                new SubmitOverridePetitionDto(
                        "PREREQUISITE_WAIVER",
                        targetCourseId,
                        activeTerm.getId(),
                        null,
                        "Completed equivalent systems coursework during exchange semester."
                ),
                student.getEmail()
        );
        assertEquals("PENDING", petition.status());
        assertEquals("OVR201", petition.courseCode());
        assertEquals("OVR101", petition.prerequisiteCourseCode());

        // 3. Duplicate pending waiver for same course is blocked
        RuntimeException duplicate = assertThrows(
                RuntimeException.class,
                () -> courseOverrideService.submitPetition(
                        new SubmitOverridePetitionDto(
                                "PREREQUISITE_WAIVER",
                                targetCourseId,
                                activeTerm.getId(),
                                null,
                                "Submitting duplicate waiver."
                        ),
                        student.getEmail()
                )
        );
        assertTrue(duplicate.getMessage().contains("already have a pending or approved"));

        // 4. Advisor approves waiver -> unlocks enrollment in OVR201
        CourseOverridePetitionDto approved = courseOverrideService.resolvePetition(
                petition.id(),
                new ResolveOverridePetitionDto(true, null, "Transfer syllabus verified"),
                "advisor@university.edu"
        );
        assertEquals("APPROVED", approved.status());

        Enrollment unlocked = enrollmentService.enrollStudent(student.getEmail(), targetCourseId);
        assertEquals("PENDING_APPROVAL", unlocked.getStatus());
    }

    @Test
    void creditOverload_raises19CreditCapWithStaffAdjustedCeiling() {
        User student = createStudent("ovr.overload@university.edu", "Abel", "Tesfaye");

        // Enroll and approve 6 courses x 3 credits = 18 credits
        for (int i = 1; i <= 6; i++) {
            Course c = createCourse("OVRC10" + i, "Core Module " + i, 3, null);
            Enrollment req = enrollmentService.enrollStudent(student.getEmail(), c.getId());
            enrollmentService.reviewEnrollment(req.getId(), true, "OK", "advisor@university.edu");
        }

        Course seventhCourse = createCourse("OVRC107", "Elective VII", 3, null);
        Course eighthCourse = createCourse("OVRC108", "Elective VIII", 3, null);
        Long seventhId = seventhCourse.getId();
        Long eighthId = eighthCourse.getId();

        // 1. 7th course (21 credits > 19 default cap) is blocked
        RuntimeException capEx = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), seventhId)
        );
        assertTrue(capEx.getMessage().contains("19-credit limit"));

        // 2. Student requests 24-credit overload -> PENDING
        CourseOverridePetitionDto petition = courseOverrideService.submitPetition(
                new SubmitOverridePetitionDto(
                        "CREDIT_OVERLOAD",
                        null,
                        activeTerm.getId(),
                        24,
                        "Final semester senior with 3.85 GPA requesting overload to graduate on time."
                ),
                student.getEmail()
        );
        assertEquals("PENDING", petition.status());
        assertEquals(24, petition.requestedMaxCredits());

        // 3. Duplicate pending overload in same term is blocked
        assertThrows(
                RuntimeException.class,
                () -> courseOverrideService.submitPetition(
                        new SubmitOverridePetitionDto(
                                "CREDIT_OVERLOAD",
                                null,
                                activeTerm.getId(),
                                22,
                                "Second overload request."
                        ),
                        student.getEmail()
                )
        );

        // 4. Registrar approves with an adjusted ceiling of 21 credits
        CourseOverridePetitionDto approved = courseOverrideService.resolvePetition(
                petition.id(),
                new ResolveOverridePetitionDto(true, 21, "Approved up to 21 credits max"),
                "registrar@university.edu"
        );
        assertEquals("APPROVED", approved.status());
        assertEquals(21, approved.requestedMaxCredits());

        // 5. 7th course (total 21 credits) succeeds, while 8th course (total 24 credits) is blocked
        Enrollment seventhEnrolled = enrollmentService.enrollStudent(student.getEmail(), seventhId);
        assertEquals("PENDING_APPROVAL", seventhEnrolled.getStatus());

        RuntimeException adjustedCapEx = assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), eighthId)
        );
        assertTrue(adjustedCapEx.getMessage().contains("21-credit limit"));
    }

    @Test
    void overridePetition_validatesBoundsAndAllowsResubmissionAfterRejection() {
        User student = createStudent("ovr.bounds@university.edu", "Saron", "Kassa");
        Course noPrereq = createCourse("OVRB101", "Intro Seminar", 3, null);
        Course withPrereq = createCourse("OVRB201", "Advanced Seminar", 3, noPrereq);
        Long noPrereqId = noPrereq.getId();
        Long withPrereqId = withPrereq.getId();

        // 1. Waiver for course without prerequisite is rejected
        RuntimeException noPrereqEx = assertThrows(
                RuntimeException.class,
                () -> courseOverrideService.submitPetition(
                        new SubmitOverridePetitionDto(
                                "PREREQUISITE_WAIVER",
                                noPrereqId,
                                activeTerm.getId(),
                                null,
                                "Requesting waiver"
                        ),
                        student.getEmail()
                )
        );
        assertTrue(noPrereqEx.getMessage().contains("does not have a prerequisite"));

        // 2. Credit overload outside 20..27 is rejected
        RuntimeException invalidCreditsEx = assertThrows(
                RuntimeException.class,
                () -> courseOverrideService.submitPetition(
                        new SubmitOverridePetitionDto(
                                "CREDIT_OVERLOAD",
                                null,
                                activeTerm.getId(),
                                30,
                                "Requesting 30 credits"
                        ),
                        student.getEmail()
                )
        );
        assertTrue(invalidCreditsEx.getMessage().contains("between 20 and 27"));

        // 3. Rejected waiver keeps course locked and permits fresh resubmission
        CourseOverridePetitionDto first = courseOverrideService.submitPetition(
                new SubmitOverridePetitionDto(
                        "PREREQUISITE_WAIVER",
                        withPrereqId,
                        activeTerm.getId(),
                        null,
                        "Initial waiver attempt"
                ),
                student.getEmail()
        );

        CourseOverridePetitionDto rejected = courseOverrideService.resolvePetition(
                first.id(),
                new ResolveOverridePetitionDto(false, null, "Attach instructor consent email"),
                "advisor@university.edu"
        );
        assertEquals("REJECTED", rejected.status());

        assertThrows(
                RuntimeException.class,
                () -> enrollmentService.enrollStudent(student.getEmail(), withPrereqId)
        );

        CourseOverridePetitionDto resubmitted = courseOverrideService.submitPetition(
                new SubmitOverridePetitionDto(
                        "PREREQUISITE_WAIVER",
                        withPrereqId,
                        activeTerm.getId(),
                        null,
                        "Resubmitting with instructor written approval"
                ),
                student.getEmail()
        );
        assertEquals("PENDING", resubmitted.status());
    }
}