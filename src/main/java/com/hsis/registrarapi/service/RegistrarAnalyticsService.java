package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CourseDemandDto;
import com.hsis.registrarapi.dto.GpaBucketDto;
import com.hsis.registrarapi.dto.RegistrarAnalyticsDto;
import com.hsis.registrarapi.entity.AcademicHold;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicHoldRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class RegistrarAnalyticsService {

    private static final Map<String, Double> GRADE_POINTS = Map.of(
            "A", 4.0,
            "A-", 3.75,
            "B+", 3.5,
            "B", 3.0,
            "C+", 2.5,
            "C", 2.0,
            "D", 1.0,
            "F", 0.0
    );

    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final AcademicHoldRepository holdRepository;

    public RegistrarAnalyticsService(
            UserRepository userRepository,
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            AcademicHoldRepository holdRepository) {
        this.userRepository = userRepository;
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.holdRepository = holdRepository;
    }

    @Transactional(readOnly = true)
    public RegistrarAnalyticsDto getAnalyticsSummary(Long termId) {
        // 1. Student Population Counts
        List<User> students = userRepository.findAll().stream()
                .filter(u -> u.getRoles().stream()
                        .anyMatch(r -> "ROLE_STUDENT".equalsIgnoreCase(r.getName())))
                .toList();

        long totalStudents = students.size();
        long activeStudents = students.stream().filter(User::isActive).count();

        // 2. Filter Courses & Enrollments (All Semesters or Specific Term)
        List<Course> courses = (termId != null)
                ? courseRepository.findByTermId(termId)
                : courseRepository.findAll();

        List<Enrollment> enrollments = enrollmentRepository.findAll().stream()
                .filter(e -> termId == null || (e.getCourse().getTerm() != null
                        && termId.equals(e.getCourse().getTerm().getId())))
                .toList();

        long activeEnrollments = enrollments.stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                .count();

        long pendingApprovals = enrollments.stream()
                .filter(e -> "PENDING_APPROVAL".equalsIgnoreCase(e.getStatus()))
                .count();

        long totalWaitlisted = enrollments.stream()
                .filter(e -> "WAITLISTED".equalsIgnoreCase(e.getStatus()))
                .count();

        // 3. Active Academic Holds Breakdown
        List<AcademicHold> activeHolds = holdRepository.findByActiveTrueOrderByPlacedAtDesc();
        Map<String, Long> holdsByType = new LinkedHashMap<>();
        holdsByType.put("ADVISING", 0L);
        holdsByType.put("FINANCIAL", 0L);
        holdsByType.put("ACADEMIC", 0L);
        holdsByType.put("ADMINISTRATIVE", 0L);

        for (AcademicHold hold : activeHolds) {
            String type = hold.getHoldType() != null
                    ? hold.getHoldType().toUpperCase()
                    : "ADMINISTRATIVE";
            holdsByType.merge(type, 1L, Long::sum);
        }

        // 4. Student GPA Distribution (based on graded ENROLLED records in scope)
        Map<Long, double[]> studentPointsAndCredits = new HashMap<>();
        for (Enrollment e : enrollments) {
            if (!"ENROLLED".equalsIgnoreCase(e.getStatus()) || e.getGrade() == null) {
                continue;
            }
            Double gp = GRADE_POINTS.get(e.getGrade().trim().toUpperCase());
            if (gp == null) {
                continue;
            }
            int credits = e.getCourse().getCredits();
            if (credits <= 0) {
                continue;
            }
            long studentId = e.getUser().getId();
            double[] acc = studentPointsAndCredits.computeIfAbsent(studentId, k -> new double[2]);
            acc[0] += gp * credits;
            acc[1] += credits;
        }

        long gradedStudentCount = studentPointsAndCredits.size();
        double sumGpas = 0.0;
        long deansListCount = 0;
        long goodStandingCount = 0;
        long satisfactoryCount = 0;
        long probationCount = 0;

        for (double[] acc : studentPointsAndCredits.values()) {
            double gpa = acc[0] / acc[1];
            sumGpas += gpa;
            if (gpa >= 3.5) {
                deansListCount++;
            } else if (gpa >= 2.5) {
                goodStandingCount++;
            } else if (gpa >= 2.0) {
                satisfactoryCount++;
            } else {
                probationCount++;
            }
        }

        Double averageStudentGpa = gradedStudentCount > 0
                ? Math.round((sumGpas / gradedStudentCount) * 100.0) / 100.0
                : null;

        List<GpaBucketDto> gpaDistribution = List.of(
                buildBucket("Dean's List", "3.50 – 4.00", deansListCount, gradedStudentCount),
                buildBucket("Good Standing", "2.50 – 3.49", goodStandingCount, gradedStudentCount),
                buildBucket("Satisfactory", "2.00 – 2.49", satisfactoryCount, gradedStudentCount),
                buildBucket("Probation Risk", "< 2.00", probationCount, gradedStudentCount)
        );

        // 5. Course Capacity & Waitlist Demand Ranking
        Map<Long, int[]> courseCounts = new HashMap<>(); // [enrolled, waitlisted, pending]
        for (Enrollment e : enrollments) {
            long cId = e.getCourse().getId();
            int[] counts = courseCounts.computeIfAbsent(cId, k -> new int[3]);
            String st = e.getStatus() != null ? e.getStatus().toUpperCase() : "";
            if ("ENROLLED".equals(st)) {
                counts[0]++;
            } else if ("WAITLISTED".equals(st)) {
                counts[1]++;
            } else if ("PENDING_APPROVAL".equals(st)) {
                counts[2]++;
            }
        }

        List<CourseDemandDto> highDemandCourses = courses.stream()
                .map(c -> {
                    int[] counts = courseCounts.getOrDefault(c.getId(), new int[3]);
                    int enrolled = counts[0];
                    int waitlisted = counts[1];
                    int pending = counts[2];
                    int capacity = c.getMaxCapacity();
                    double fillRate = capacity > 0
                            ? Math.round((enrolled * 1000.0) / capacity) / 10.0
                            : 0.0;
                    String termCode = c.getTerm() != null ? c.getTerm().getCode() : null;

                    return new CourseDemandDto(
                            c.getId(),
                            c.getCourseCode(),
                            c.getTitle(),
                            termCode,
                            enrolled,
                            capacity,
                            waitlisted,
                            pending,
                            fillRate
                    );
                })
                .sorted(Comparator
                        .comparingInt(CourseDemandDto::waitlistCount).reversed()
                        .thenComparingInt(CourseDemandDto::pendingCount).reversed()
                        .thenComparingDouble(CourseDemandDto::fillRatePercent).reversed()
                        .thenComparing(CourseDemandDto::courseCode, String.CASE_INSENSITIVE_ORDER))
                .limit(8)
                .toList();

        return new RegistrarAnalyticsDto(
                totalStudents,
                activeStudents,
                courses.size(),
                activeEnrollments,
                pendingApprovals,
                totalWaitlisted,
                activeHolds.size(),
                holdsByType,
                averageStudentGpa,
                gradedStudentCount,
                gpaDistribution,
                highDemandCourses
        );
    }

    private GpaBucketDto buildBucket(String label, String range, long count, long total) {
        double pct = total > 0 ? Math.round((count * 1000.0) / total) / 10.0 : 0.0;
        return new GpaBucketDto(label, range, count, pct);
    }
}