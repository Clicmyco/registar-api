package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.ExamConflictMatrixDto;
import com.hsis.registrarapi.dto.ExamRoomOccupancyDto;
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
class ExamMasterTimetableIntegrationTest {

    @Autowired
    private CourseService courseService;

    @Autowired
    private ExamScheduleService examScheduleService;

    @Autowired
    private EnrollmentService enrollmentService;

    @Autowired
    private AuditLogService auditLogService;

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
        term.setCode("2026-OCC-TEST");
        term.setName("Occupancy Matrix Test Term");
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

    private Course createCourse(String code, String title, int capacity, User instructor) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(3);
        c.setMaxCapacity(capacity);
        c.setTerm(term);
        c.setInstructor(instructor);
        return courseRepository.save(c);
    }

    @Test
    void getConflictMatrix_buildsChronologicalRoomOccupancyMatrixAndFlagsHallCollisions() {
        User inst = createUser("occ.inst@university.edu", "Dawit", "Mekonnen", instructorRole);

        Course morningCourse = createCourse("OCC101", "Linear Algebra", 20, inst);
        Course afternoonA = createCourse("OCC102", "Computer Networks", 30, inst);
        Course afternoonB = createCourse("OCC103", "Database Systems", 30, inst);

        courseService.updateExamSchedule(
                morningCourse.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 18),
                        LocalTime.of(9, 0),
                        LocalTime.of(11, 0),
                        "Auditorium A"
                ),
                "registrar@university.edu"
        );
        courseService.updateExamSchedule(
                afternoonA.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 18),
                        LocalTime.of(14, 0),
                        LocalTime.of(16, 0),
                        "Auditorium A"
                ),
                "registrar@university.edu"
        );
        // Overlapping room assignment in Auditorium A on Dec 18 afternoon
        courseService.updateExamSchedule(
                afternoonB.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 18),
                        LocalTime.of(15, 0),
                        LocalTime.of(17, 0),
                        "Auditorium A"
                ),
                "registrar@university.edu"
        );

        User s1 = createUser("occ.s1@university.edu", "Abebe", "Kebede", studentRole);
        User s2 = createUser("occ.s2@university.edu", "Tigist", "Asfaw", studentRole);

        Enrollment e1 = enrollmentService.enrollStudent(s1.getEmail(), morningCourse.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "OK", "advisor@university.edu");

        Enrollment e2 = enrollmentService.enrollStudent(s2.getEmail(), morningCourse.getId());
        enrollmentService.reviewEnrollment(e2.getId(), true, "OK", "advisor@university.edu");

        ExamConflictMatrixDto matrix = examScheduleService.getConflictMatrix(term.getId());
        List<ExamRoomOccupancyDto> occupancies = matrix.roomOccupancies();

        assertEquals(3, occupancies.size());

        ExamRoomOccupancyDto morningSlot = occupancies.get(0);
        assertEquals("Auditorium A", morningSlot.examRoom());
        assertEquals(LocalTime.of(9, 0), morningSlot.examStartTime());
        assertEquals(List.of("OCC101"), morningSlot.courseCodes());
        assertEquals(2, morningSlot.enrolledCandidates());
        assertEquals(20, morningSlot.totalSectionCapacity());
        assertEquals(10, morningSlot.occupancyPercent());
        assertFalse(morningSlot.hasRoomConflict());

        assertTrue(occupancies.get(1).hasRoomConflict());
        assertTrue(occupancies.get(2).hasRoomConflict());
    }

    @Test
    void exportMasterExamTimetableCsv_formatsScheduledAndUnscheduledCoursesAndLogsAuditEvent() {
        User inst = createUser("occ.csvinst@university.edu", "Hanna", "Tadesse", instructorRole);

        Course scheduled = createCourse("OCC201", "Algorithms, Logic & Complexity", 40, inst);
        Course unscheduled = createCourse("OCC202", "Capstone Seminar", 25, inst);

        courseService.updateExamSchedule(
                scheduled.getId(),
                new UpdateExamScheduleRequestDto(
                        LocalDate.of(2026, 12, 21),
                        LocalTime.of(10, 0),
                        LocalTime.of(12, 0),
                        "Main Hall 2"
                ),
                "registrar@university.edu"
        );

        String csv = examScheduleService.exportMasterExamTimetableCsv(term.getId());

        assertTrue(csv.startsWith(
                "courseCode,courseTitle,credits,termCode,termName,instructorName,instructorEmail,examDate,examStartTime,examEndTime,examRoom,enrolledCount,maxCapacity,status\n"
        ));
        assertTrue(csv.contains("\"Algorithms, Logic & Complexity\""));
        assertTrue(csv.contains("OCC201"));
        assertTrue(csv.contains("2026-12-21,10:00,12:00,Main Hall 2,0,40,SCHEDULED"));
        assertTrue(csv.contains("OCC202,Capstone Seminar,3,2026-OCC-TEST"));
        assertTrue(csv.contains(",0,25,UNSCHEDULED"));

        boolean auditLogged = auditLogService.searchLogs("EXAM", "EXAM_TIMETABLE_EXPORTED").stream()
                .anyMatch(log -> "EXAM_TIMETABLE_EXPORTED".equals(log.action()));
        assertTrue(auditLogged);
    }
}