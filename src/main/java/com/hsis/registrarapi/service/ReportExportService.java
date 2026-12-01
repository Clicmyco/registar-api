package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.StudentStandingEvaluationDto;
import com.hsis.registrarapi.dto.TermStandingSummaryDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

@Service
public class ReportExportService {

    private static final DateTimeFormatter TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final AcademicStandingService academicStandingService;
    private final AuditLogService auditLogService;

    public ReportExportService(
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            AcademicStandingService academicStandingService,
            AuditLogService auditLogService) {
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.academicStandingService = academicStandingService;
        this.auditLogService = auditLogService;
    }

    public record CsvExportPayload(String filename, byte[] content) {}

    @Transactional
    public CsvExportPayload exportCourseRosterCsv(
            Long courseId,
            String callerEmail,
            boolean hasFullRosterAccess) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found."));

        if (!hasFullRosterAccess) {
            boolean isAssignedInstructor = course.getInstructor() != null
                    && course.getInstructor().getEmail() != null
                    && course.getInstructor().getEmail().equalsIgnoreCase(callerEmail);
            if (!isAssignedInstructor) {
                throw new RuntimeException(
                        "Access denied: You are not the assigned instructor for " + course.getCourseCode() + "."
                );
            }
        }

        List<Enrollment> enrollments = enrollmentRepository.findByCourseId(courseId).stream()
                .sorted(Comparator
                        .comparing(Enrollment::getStatus, Comparator.nullsLast(String::compareTo))
                        .thenComparing(e -> e.getEnrollmentDate(), Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        StringBuilder csv = new StringBuilder();
        csv.append("Enrollment ID,Student ID,Student Name,Student Email,Status,Enrolled At,Official Grade,Advisor Note\n");

        for (Enrollment e : enrollments) {
            User student = e.getUser();
            String studentName = (student.getFullName() != null && !student.getFullName().isBlank())
                    ? student.getFullName()
                    : student.getEmail();

            csv.append(escapeCsv(e.getId())).append(',')
               .append(escapeCsv(student.getId())).append(',')
               .append(escapeCsv(studentName)).append(',')
               .append(escapeCsv(student.getEmail())).append(',')
               .append(escapeCsv(e.getStatus())).append(',')
               .append(escapeCsv(e.getEnrollmentDate() != null ? e.getEnrollmentDate().format(TS_FORMAT) : "")).append(',')
               .append(escapeCsv(e.getGrade() != null ? e.getGrade() : "In Progress")).append(',')
               .append(escapeCsv(e.getAdvisorNote() != null ? e.getAdvisorNote() : ""))
               .append('\n');
        }

        String safeCode = sanitizeFilename(course.getCourseCode(), "course_" + courseId);
        auditLogService.log(
                "REPORT_EXPORTED",
                "Course",
                "Exported roster CSV for " + course.getCourseCode()
                        + " (" + enrollments.size() + " row(s)) by " + callerEmail
        );

        return new CsvExportPayload(
                safeCode + "_roster.csv",
                csv.toString().getBytes(StandardCharsets.UTF_8)
        );
    }

    @Transactional
    public CsvExportPayload exportTermAcademicStandingCsv(Long termId, String staffEmail) {
        TermStandingSummaryDto summary = academicStandingService.previewTermStanding(termId);

        StringBuilder csv = new StringBuilder();
        csv.append("Student ID,Student Name,Student Email,Term Attempted Credits,Term Earned Credits,Term GPA,")
           .append("Cumulative Attempted Credits,Cumulative Earned Credits,Cumulative GPA,Academic Standing,Probation Hold Active\n");

        for (StudentStandingEvaluationDto row : summary.students()) {
            csv.append(escapeCsv(row.studentId())).append(',')
               .append(escapeCsv(row.studentName())).append(',')
               .append(escapeCsv(row.studentEmail())).append(',')
               .append(escapeCsv(row.termAttemptedCredits())).append(',')
               .append(escapeCsv(row.termEarnedCredits())).append(',')
               .append(escapeCsv(String.format("%.2f", row.termGpa()))).append(',')
               .append(escapeCsv(row.cumulativeAttemptedCredits())).append(',')
               .append(escapeCsv(row.cumulativeEarnedCredits())).append(',')
               .append(escapeCsv(String.format("%.2f", row.cumulativeGpa()))).append(',')
               .append(escapeCsv(row.academicStanding())).append(',')
               .append(escapeCsv(row.probationHoldActive() ? "YES" : "NO"))
               .append('\n');
        }

        String safeTerm = sanitizeFilename(summary.termCode(), "term_" + termId);
        auditLogService.log(
                "REPORT_EXPORTED",
                "AcademicTerm",
                "Exported academic standing CSV for " + summary.termCode()
                        + " (" + summary.totalStudentsEvaluated() + " student(s)) by " + staffEmail
        );

        return new CsvExportPayload(
                safeTerm + "_academic_standing.csv",
                csv.toString().getBytes(StandardCharsets.UTF_8)
        );
    }

    @Transactional
    public CsvExportPayload exportCourseUtilizationCsv(Long termId, String staffEmail) {
        List<Course> courses = (termId != null)
                ? courseRepository.findByTermId(termId)
                : courseRepository.findAll();

        courses = courses.stream()
                .sorted(Comparator.comparing(Course::getCourseCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();

        StringBuilder csv = new StringBuilder();
        csv.append("Course Code,Course Title,Credits,Term Code,Instructor,Schedule,Room,")
           .append("Max Capacity,Enrolled,Pending Approval,Waitlisted,Fill Rate %\n");

        for (Course c : courses) {
            long enrolled = enrollmentRepository.countByCourseIdAndStatus(c.getId(), "ENROLLED");
            long pending = enrollmentRepository.countByCourseIdAndStatus(c.getId(), "PENDING_APPROVAL");
            long waitlisted = enrollmentRepository.countByCourseIdAndStatus(c.getId(), "WAITLISTED");
            int capacity = Math.max(1, c.getMaxCapacity());
            double fillRate = Math.round(((double) enrolled / capacity) * 1000.0) / 10.0;

            AcademicTerm term = c.getTerm();
            User instructor = c.getInstructor();
            String instructorLabel = instructor != null
                    ? ((instructor.getFullName() != null && !instructor.getFullName().isBlank())
                            ? instructor.getFullName()
                            : instructor.getEmail())
                    : "TBA";

            String schedule = (c.getMeetingDays() != null && c.getStartTime() != null && c.getEndTime() != null)
                    ? c.getMeetingDays() + " " + c.getStartTime() + "-" + c.getEndTime()
                    : "TBA";

            csv.append(escapeCsv(c.getCourseCode())).append(',')
               .append(escapeCsv(c.getTitle())).append(',')
               .append(escapeCsv(c.getCredits())).append(',')
               .append(escapeCsv(term != null ? term.getCode() : "")).append(',')
               .append(escapeCsv(instructorLabel)).append(',')
               .append(escapeCsv(schedule)).append(',')
               .append(escapeCsv(c.getRoom() != null ? c.getRoom() : "")).append(',')
               .append(escapeCsv(c.getMaxCapacity())).append(',')
               .append(escapeCsv(enrolled)).append(',')
               .append(escapeCsv(pending)).append(',')
               .append(escapeCsv(waitlisted)).append(',')
               .append(escapeCsv(String.format("%.1f", fillRate)))
               .append('\n');
        }

        String filename = (termId != null)
                ? "term_" + termId + "_course_utilization.csv"
                : "all_courses_utilization.csv";

        auditLogService.log(
                "REPORT_EXPORTED",
                "Course",
                "Exported course seat utilization CSV (" + courses.size() + " course(s)) by " + staffEmail
        );

        return new CsvExportPayload(filename, csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private String escapeCsv(Object value) {
        if (value == null) return "";
        String str = String.valueOf(value);
        if (str.contains(",") || str.contains("\"") || str.contains("\n") || str.contains("\r")) {
            return "\"" + str.replace("\"", "\"\"") + "\"";
        }
        return str;
    }

    private String sanitizeFilename(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9_-]", "_");
        return cleaned.isEmpty() ? fallback : cleaned;
    }
}