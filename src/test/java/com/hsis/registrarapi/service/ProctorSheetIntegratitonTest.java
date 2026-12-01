package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.InstructorExamProctorSheetDto;
import com.hsis.registrarapi.dto.UpdateExamScheduleRequestDto;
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
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProctorSheetIntegrationTest {

    @Autowired
    private CourseService courseService;

    @Autowired
    private ExamScheduleService examScheduleService;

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
    private Role instructorRole;
    private AcademicTerm term;

    @BeforeEach
    void setUp() {
        studentRole = getOrCreateRole("ROLE_STUDENT");
        instructorRole = getOrCreateRole("ROLE_INSTRUCTOR");

        term = new AcademicTerm();
        term.setCode("2026-PRC-TEST");
        term.setName("Proctor Sheet Test Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(false);
        term = academicTermRepository.save(term);
    }

    private Role getOrCreateRole(String roleName) {
        return roleRepository.findAll().stream()
                .filter(r -> roleName.equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName(roleName);
                    return roleRepository.save(r);
                });
    }

    private User createUser(String email, String firstName, String lastName, Role role) {
        User u = new User();
        u.setFirstName(firstName);
        u.setLastName(lastName);
        u.setEmail(email);
        u.setPasswordHash("hashed-password");
        u.setActive(true);
        u.setRoles(Set.of(role));
        return userRepository.save(u);
    }

    private Course createCourse(String code, String title, User instructor) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(3);
        c.setMaxCapacity(35);
        c.setTerm(term);
        c.setInstructor(instructor);
        return courseRepository.save(c);
    }

    @Test
    void instructorExamSchedule_sortsScheduledExamsChronologicallyBeforeUnscheduled() {
        User instructor = createUser("prc.inst@university.edu", "Worku", "Taye", instructorRole);

        Course unscheduledCourse = createCourse("PRC101", "Discrete Mathematics", instructor);
        Course laterExamCourse = createCourse("PRC102", "Distributed Systems", instructor);
        Course earlierExamCourse = createCourse("PRC103", "Computer Architecture", instructor);

        courseService.updateExamSchedule(
                laterExamCourse.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 22),
                        LocalTime.of(14, 0),
                        LocalTime.of(16, 0),
                        "Exam Hall B"
                ),
                "registrar@university.edu"
        );
        courseService.updateExamSchedule(
                earlierExamCourse.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 19),
                        LocalTime.of(9, 0),
                        LocalTime.of(11, 0),
                        "Exam Hall A"
                ),
                "registrar@university.edu"
        );

        List<InstructorExamProctorSheetDto> schedule =
                examScheduleService.getInstructorExamSchedule(instructor.getEmail());

        assertEquals(3, schedule.size());
        assertEquals("PRC103", schedule.get(0).courseCode());
        assertTrue(schedule.get(0).scheduled());
        assertEquals("PRC102", schedule.get(1).courseCode());
        assertTrue(schedule.get(1).scheduled());
        assertEquals(unscheduledCourse.getCourseCode(), schedule.get(2).courseCode());
        assertFalse(schedule.get(2).scheduled());
    }

    @Test
    void proctorSignInSheet_returnsAlphabeticalEnrolledRosterAndBlocksUnassignedInstructor() {
        User owner = createUser("prc.owner@university.edu", "Meron", "Alemu", instructorRole);
        Course course = createCourse("PRC201", "Operating Systems", owner);

        courseService.updateExamSchedule(
                course.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 20),
                        LocalTime.of(9, 0),
                        LocalTime.of(11, 30),
                        "Main Auditorium"
                ),
                "registrar@university.edu"
        );

        User studentZ = createUser("prc.z@university.edu", "Zelalem", "Bekele", studentRole);
        User studentA = createUser("prc.a@university.edu", "Abebe", "Kebede", studentRole);
        User studentPending = createUser("prc.p@university.edu", "Hanna", "Girma", studentRole);

        Enrollment eZ = enrollmentService.enrollStudent(studentZ.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(eZ.getId(), true, "Approved", "advisor@university.edu");

        Enrollment eA = enrollmentService.enrollStudent(studentA.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(eA.getId(), true, "Approved", "advisor@university.edu");

        // Leave studentPending in PENDING_APPROVAL — must not appear on exam sign-in sheet
        enrollmentService.enrollStudent(studentPending.getEmail(), course.getId());

        InstructorExamProctorSheetDto sheet = examScheduleService.getProctorSignInSheet(
                course.getId(),
                owner.getEmail(),
                false
        );

        assertEquals("PRC201", sheet.courseCode());
        assertEquals("Main Auditorium", sheet.examRoom());
        assertTrue(sheet.scheduled());
        assertEquals(2, sheet.enrolledCount());
        assertEquals(2, sheet.clearedCount());
        assertEquals(0, sheet.holdFlaggedCount());
        assertEquals(2, sheet.students().size());
        assertEquals("Abebe Kebede", sheet.students().get(0).studentName());
        assertEquals("Zelalem Bekele", sheet.students().get(1).studentName());

        RuntimeException deniedEx = assertThrows(
                RuntimeException.class,
                () -> examScheduleService.getProctorSignInSheet(
                        course.getId(),
                        "prc.stranger@university.edu",
                        false
                )
        );
        assertTrue(deniedEx.getMessage().startsWith("Access denied"));
    }
}