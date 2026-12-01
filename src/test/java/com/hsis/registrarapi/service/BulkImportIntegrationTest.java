package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.BulkImportSummaryDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class BulkImportIntegrationTest {

    @Autowired
    private BulkImportService bulkImportService;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User instructor;

    @BeforeEach
    void setUp() {
        Role instructorRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_INSTRUCTOR".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_INSTRUCTOR");
                    return roleRepository.save(r);
                });

        AcademicTerm term = new AcademicTerm();
        term.setCode("2026-IMP-TEST");
        term.setName("Bulk Import Test Term");
        term.setRegistrationOpen(true);
        term.setAddDropDeadline(LocalDate.now().plusDays(14));
        term.setActive(false);
        academicTermRepository.save(term);

        instructor = new User();
        instructor.setFirstName("Dawit");
        instructor.setLastName("Tadesse");
        instructor.setEmail("imp.inst@university.edu");
        instructor.setPasswordHash("hashed");
        instructor.setActive(true);
        instructor.setRoles(Set.of(instructorRole));
        instructor = userRepository.save(instructor);
    }

    @Test
    void importCoursesCsv_dryRunDoesNotPersist_whileCommitChainsPrerequisitesAndSkipsDuplicates() {
        String csv = """
                courseCode,title,credits,maxCapacity,termCode,prerequisiteCourseCode,instructorEmail,meetingDays,startTime,endTime,room
                IMP101,Foundations of Computing,3,40,2026-IMP-TEST,,imp.inst@university.edu,"MON,WED",09:00,10:30,Lab 101
                IMP201,Systems Programming,4,30,2026-IMP-TEST,IMP101,imp.inst@university.edu,"TUE,THU",11:00,12:30,Lab 102
                IMP101,Duplicate Foundations,3,40,2026-IMP-TEST,,imp.inst@university.edu,"MON,WED",09:00,10:30,Lab 101
                IMP999,Broken Credits Course,9,30,2026-IMP-TEST,,,,,
                """;

        // 1. Dry-run validates all 4 rows without writing to PostgreSQL
        BulkImportSummaryDto drySummary = bulkImportService.importCoursesCsv(
                csv,
                true,
                "registrar@university.edu"
        );
        assertTrue(drySummary.dryRun());
        assertEquals(4, drySummary.totalRows());
        assertEquals(2, drySummary.validOrImportedCount());
        assertEquals(1, drySummary.skippedDuplicateCount());
        assertEquals(1, drySummary.errorCount());
        assertTrue(courseRepository.findByCourseCode("IMP101").isEmpty());
        assertTrue(courseRepository.findByCourseCode("IMP201").isEmpty());

        // 2. Commit persists IMP101 and links IMP201's prerequisite to IMP101
        BulkImportSummaryDto commitSummary = bulkImportService.importCoursesCsv(
                csv,
                false,
                "registrar@university.edu"
        );
        assertFalse(commitSummary.dryRun());
        assertEquals(2, commitSummary.validOrImportedCount());
        assertEquals(1, commitSummary.skippedDuplicateCount());
        assertEquals(1, commitSummary.errorCount());

        Course imp101 = courseRepository.findByCourseCode("IMP101").orElseThrow();
        Course imp201 = courseRepository.findByCourseCode("IMP201").orElseThrow();
        assertEquals(instructor.getId(), imp101.getInstructor().getId());
        assertNotNull(imp201.getPrerequisite());
        assertEquals("IMP101", imp201.getPrerequisite().getCourseCode());
    }

    @Test
    void importStudentsCsv_createsStudentAccountsWithEncodedPasswordsAndSkipsExistingEmails() {
        String csv = """
                firstName,middleName,lastName,email,password
                Selam,Bekele,Girma,imp.sara@university.edu,CustomPass2026!
                Yonatan,,Alemu,imp.yonatan@university.edu,
                Duplicate,,Instructor,imp.inst@university.edu,Pass1234!
                BadEmail,,Student,not-an-email,Pass1234!
                """;

        BulkImportSummaryDto drySummary = bulkImportService.importStudentsCsv(
                csv,
                true,
                "registrar@university.edu"
        );
        assertEquals(4, drySummary.totalRows());
        assertEquals(2, drySummary.validOrImportedCount());
        assertEquals(1, drySummary.skippedDuplicateCount());
        assertEquals(1, drySummary.errorCount());
        assertTrue(userRepository.findByEmail("imp.sara@university.edu").isEmpty());

        BulkImportSummaryDto commitSummary = bulkImportService.importStudentsCsv(
                csv,
                false,
                "registrar@university.edu"
        );
        assertEquals(2, commitSummary.validOrImportedCount());

        User sara = userRepository.findByEmail("imp.sara@university.edu").orElseThrow();
        assertEquals("Selam Bekele Girma", sara.getFullName());
        assertTrue(passwordEncoder.matches("CustomPass2026!", sara.getPasswordHash()));
        assertTrue(sara.getRoles().stream().anyMatch(r -> "ROLE_STUDENT".equals(r.getName())));

        User yonatan = userRepository.findByEmail("imp.yonatan@university.edu").orElseThrow();
        assertTrue(passwordEncoder.matches("ChangeMe123!", yonatan.getPasswordHash()));
    }
}