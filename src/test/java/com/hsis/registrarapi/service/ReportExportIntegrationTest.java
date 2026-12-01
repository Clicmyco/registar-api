package com.hsis.registrarapi.service;

import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import com.hsis.registrarapi.service.ReportExportService.CsvExportPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ReportExportIntegrationTest {

    @Autowired
    private ReportExportService reportExportService;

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
        term.setCode("2026-RPT-TEST");
        term.setName("Reporting Test Term");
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

    @Test
    void exportCourseRosterAndStandingCsv_generatesValidRfc4180Rows() {
        User instructor = createUser("rpt.inst@university.edu", "Worku", "Taye", instructorRole);
        User student1 = createUser("rpt.s1@university.edu", "Selam", "Kebede", studentRole);
        User student2 = createUser("rpt.s2@university.edu", "Dawit", "Girma", studentRole);

        Course course = new Course();
        course.setCourseCode("RPT301");
        course.setTitle("Software Architecture, Design & Testing");
        course.setCredits(4);
        course.setMaxCapacity(1);
        course.setTerm(term);
        course.setInstructor(instructor);
        course.setMeetingDays("MON,WED");
        course.setStartTime(LocalTime.of(9, 0));
        course.setEndTime(LocalTime.of(10, 30));
        course.setRoom("Lab 105");
        course = courseRepository.save(course);

        Enrollment e1 = enrollmentService.enrollStudent(student1.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(e1.getId(), true, "Approved, priority seat", "advisor@university.edu");
        enrollmentService.assignGrade(e1.getId(), "A");

        // Second student joins waitlist because maxCapacity = 1
        enrollmentService.enrollStudent(student2.getEmail(), course.getId());

        // 1. Roster CSV export
        CsvExportPayload rosterCsv = reportExportService.exportCourseRosterCsv(
                course.getId(),
                instructor.getEmail(),
                false
        );
        assertEquals("RPT301_roster.csv", rosterCsv.filename());
        String rosterBody = new String(rosterCsv.content(), StandardCharsets.UTF_8);
        assertTrue(rosterBody.startsWith("Enrollment ID,Student ID,Student Name,Student Email,Status,Enrolled At,Official Grade,Advisor Note\n"));
        assertTrue(rosterBody.contains("rpt.s1@university.edu,ENROLLED"));
        assertTrue(rosterBody.contains("\"Approved, priority seat\""));
        assertTrue(rosterBody.contains("rpt.s2@university.edu,WAITLISTED"));

        // 2. Term Academic Standing CSV export
        CsvExportPayload standingCsv = reportExportService.exportTermAcademicStandingCsv(
                term.getId(),
                "registrar@university.edu"
        );
        assertEquals("2026-RPT-TEST_academic_standing.csv", standingCsv.filename());
        String standingBody = new String(standingCsv.content(), StandardCharsets.UTF_8);
        assertTrue(standingBody.contains("Student ID,Student Name,Student Email,Term Attempted Credits"));
        assertTrue(standingBody.contains("rpt.s1@university.edu,4,4,4.00,4,4,4.00,Good Standing,NO"));

        // 3. Course Utilization CSV export (escapes comma in course title)
        CsvExportPayload utilCsv = reportExportService.exportCourseUtilizationCsv(
                term.getId(),
                "registrar@university.edu"
        );
        assertEquals("term_" + term.getId() + "_course_utilization.csv", utilCsv.filename());
        String utilBody = new String(utilCsv.content(), StandardCharsets.UTF_8);
        assertTrue(utilBody.contains("RPT301,\"Software Architecture, Design & Testing\",4,2026-RPT-TEST"));
        assertTrue(utilBody.contains(",1,1,0,1,100.0\n"));
    }

    @Test
    void exportCourseRosterCsv_blocksUnassignedInstructor() {
        User assignedInstructor = createUser("rpt.owner@university.edu", "Meron", "Alemu", instructorRole);
        Course course = new Course();
        course.setCourseCode("RPT402");
        course.setTitle("Network Security");
        course.setCredits(3);
        course.setMaxCapacity(25);
        course.setTerm(term);
        course.setInstructor(assignedInstructor);
        Course saved = courseRepository.save(course);

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> reportExportService.exportCourseRosterCsv(
                        saved.getId(),
                        "rpt.other@university.edu",
                        false
                )
        );
        assertTrue(ex.getMessage().startsWith("Access denied"));
    }
}