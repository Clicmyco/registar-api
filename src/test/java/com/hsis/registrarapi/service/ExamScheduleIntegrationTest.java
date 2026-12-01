
package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.ExamConflictMatrixDto;
import com.hsis.registrarapi.dto.StudentExamAdmissionSlipDto;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ExamScheduleIntegrationTest {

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
        term.setCode("2026-EXM-TEST");
        term.setName("Exam Matrix Test Term");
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

    private Course createCourse(String code, String title) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(3);
        c.setMaxCapacity(40);
        c.setTerm(term);
        return courseRepository.save(c);
    }

    private void enrollAndApprove(User student, Course course) {
        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "Approved", "advisor@university.edu");
    }

    @Test
    void conflictMatrix_detectsStudentExamClashesAndRoomDoubleBookings() {
        User student1 = createStudent("exm.s1@university.edu", "Selam", "Tadesse");
        User student2 = createStudent("exm.s2@university.edu", "Dawit", "Mekonnen");

        Course c1 = createCourse("EXM101", "Operating Systems");
        Course c2 = createCourse("EXM102", "Computer Networks");
        Course c3 = createCourse("EXM103", "Database Systems");

        enrollAndApprove(student1, c1);
        enrollAndApprove(student1, c2);
        enrollAndApprove(student2, c3);

        LocalDate examDay = LocalDate.of(2026, 12, 18);

        // c1 and c2 overlap in time for student1; c1 and c3 double-book Exam Hall A
        courseService.updateExamSchedule(
                c1.getId(),
                new UpdateExamScheduleRequestDto(examDay, LocalTime.of(9, 0), LocalTime.of(11, 0), "Exam Hall A"),
                "registrar@university.edu"
        );
        courseService.updateExamSchedule(
                c2.getId(),
                new UpdateExamScheduleRequestDto(examDay, LocalTime.of(10, 0), LocalTime.of(12, 0), "Exam Hall B"),
                "registrar@university.edu"
        );
        courseService.updateExamSchedule(
                c3.getId(),
                new UpdateExamScheduleRequestDto(examDay, LocalTime.of(10, 30), LocalTime.of(12, 30), "Exam Hall A"),
                "registrar@university.edu"
        );

        ExamConflictMatrixDto matrix = examScheduleService.getConflictMatrix(term.getId());
        assertEquals(3, matrix.scheduledCoursesCount());
        assertEquals(1, matrix.studentConflictCount());
        assertEquals(1, matrix.roomConflictCount());
        assertEquals(student1.getEmail(), matrix.studentConflicts().get(0).studentEmail());
        assertEquals("Exam Hall A", matrix.roomConflicts().get(0).examRoom());

        // Resolve student clash by moving c2 to afternoon, and clear c3 exam slot
        courseService.updateExamSchedule(
                c2.getId(),
                new UpdateExamScheduleRequestDto(examDay, LocalTime.of(14, 0), LocalTime.of(16, 0), "Exam Hall B"),
                "registrar@university.edu"
        );
        courseService.updateExamSchedule(
                c3.getId(),
                new UpdateExamScheduleRequestDto(null, null, null, null),
                "registrar@university.edu"
        );

        ExamConflictMatrixDto resolved = examScheduleService.getConflictMatrix(term.getId());
        assertEquals(2, resolved.scheduledCoursesCount());
        assertEquals(0, resolved.studentConflictCount());
        assertEquals(0, resolved.roomConflictCount());
    }

    @Test
    void studentExamAdmissionSlip_includesOnlyEnrolledCoursesAndReportsCoverage() {
        User student = createStudent("exm.slip@university.edu", "Hanna", "Girma");

        Course scheduledEnrolled = createCourse("EXM201", "Algorithms");
        Course unscheduledEnrolled = createCourse("EXM202", "Software Engineering");
        Course pendingCourse = createCourse("EXM203", "Artificial Intelligence");

        enrollAndApprove(student, scheduledEnrolled);
        enrollAndApprove(student, unscheduledEnrolled);
        // Leave EXM203 in PENDING_APPROVAL — must not appear on admission slip
        enrollmentService.enrollStudent(student.getEmail(), pendingCourse.getId());

        LocalDate examDay = LocalDate.of(2026, 12, 20);
        courseService.updateExamSchedule(
                scheduledEnrolled.getId(),
                new UpdateExamScheduleRequestDto(examDay, LocalTime.of(9, 0), LocalTime.of(11, 0), "Main Auditorium"),
                "registrar@university.edu"
        );
        courseService.updateExamSchedule(
                pendingCourse.getId(),
                new UpdateExamScheduleRequestDto(examDay, LocalTime.of(9, 0), LocalTime.of(11, 0), "Lab 2"),
                "registrar@university.edu"
        );

        StudentExamAdmissionSlipDto slip = examScheduleService.getStudentExamSchedule(
                student.getEmail(),
                term.getId()
        );

        assertEquals(2, slip.enrolledCourseCount());
        assertEquals(1, slip.scheduledExamCount());
        assertEquals(0, slip.conflictCount());
        assertFalse(slip.hasActiveHold());
        assertEquals(2, slip.exams().size());
        assertEquals("EXM201", slip.exams().get(0).courseCode());
        assertTrue(slip.exams().get(0).scheduled());
        assertEquals("Main Auditorium", slip.exams().get(0).examRoom());
        assertEquals("EXM202", slip.exams().get(1).courseCode());
        assertFalse(slip.exams().get(1).scheduled());
    }
}