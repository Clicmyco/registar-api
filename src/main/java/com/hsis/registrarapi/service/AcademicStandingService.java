package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.StudentStandingEvaluationDto;
import com.hsis.registrarapi.dto.TermStandingSummaryDto;
import com.hsis.registrarapi.entity.AcademicHold;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicHoldRepository;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class AcademicStandingService {

    private static final double PROBATION_GPA_THRESHOLD = 2.00;
    private static final double DEANS_LIST_GPA_THRESHOLD = 3.50;
    private static final int DEANS_LIST_MIN_CREDITS = 12;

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

    private final AcademicTermRepository academicTermRepository;
    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final AcademicHoldRepository academicHoldRepository;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;

    public AcademicStandingService(
            AcademicTermRepository academicTermRepository,
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            AcademicHoldRepository academicHoldRepository,
            NotificationService notificationService,
            AuditLogService auditLogService) {
        this.academicTermRepository = academicTermRepository;
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.academicHoldRepository = academicHoldRepository;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public TermStandingSummaryDto previewTermStanding(Long termId) {
        AcademicTerm term = academicTermRepository.findById(termId)
                .orElseThrow(() -> new RuntimeException("Academic term not found."));
        return runEvaluation(term, true, false, null);
    }

    @Transactional
    public TermStandingSummaryDto evaluateAndCommitTermStanding(
            Long termId,
            boolean placeProbationHolds,
            String staffEmail) {
        AcademicTerm term = academicTermRepository.findById(termId)
                .orElseThrow(() -> new RuntimeException("Academic term not found."));

        TermStandingSummaryDto summary = runEvaluation(term, false, placeProbationHolds, staffEmail);

        auditLogService.log(
                "ACADEMIC_STANDING_EVALUATED",
                "AcademicTerm",
                "Evaluated end-of-term standing for " + term.getCode()
                        + " (" + summary.totalStudentsEvaluated() + " students; Dean's List: "
                        + summary.deansListCount() + ", Probation: " + summary.probationCount()
                        + ", Holds Placed: " + summary.newProbationHoldsPlaced() + ") by " + staffEmail
        );

        return summary;
    }

    private TermStandingSummaryDto runEvaluation(
            AcademicTerm term,
            boolean previewOnly,
            boolean placeProbationHolds,
            String staffEmail) {
        List<Course> termCourses = courseRepository.findAll().stream()
                .filter(c -> c.getTerm() != null && term.getId().equals(c.getTerm().getId()))
                .toList();

        Map<Long, User> studentsInTerm = new LinkedHashMap<>();
        for (Course course : termCourses) {
            List<Enrollment> courseEnrollments = enrollmentRepository.findByCourseId(course.getId());
            for (Enrollment enr : courseEnrollments) {
                if ("ENROLLED".equalsIgnoreCase(enr.getStatus()) && enr.getUser() != null) {
                    studentsInTerm.putIfAbsent(enr.getUser().getId(), enr.getUser());
                }
            }
        }

        Set<Long> studentsWithActiveProbationHold = academicHoldRepository.findAll().stream()
                .filter(h -> h.isActive()
                        && h.getStudent() != null
                        && "ACADEMIC_PROBATION".equalsIgnoreCase(h.getHoldType()))
                .map(h -> h.getStudent().getId())
                .collect(Collectors.toSet());

        List<User> sortedStudents = studentsInTerm.values().stream()
                .sorted(Comparator.comparing(u -> getDisplayName(u).toLowerCase()))
                .toList();

        List<StudentStandingEvaluationDto> evaluatedRows = new ArrayList<>();
        int deansListCount = 0;
        int goodStandingCount = 0;
        int probationCount = 0;
        int inProgressCount = 0;
        int newHoldsPlaced = 0;
        LocalDateTime now = LocalDateTime.now();

        for (User student : sortedStudents) {
            List<Enrollment> allActiveEnrollments = enrollmentRepository.findByUserId(student.getId()).stream()
                    .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                    .toList();

            int termAttempted = 0;
            int termEarned = 0;
            double termPoints = 0.0;

            int cumAttempted = 0;
            int cumEarned = 0;
            double cumPoints = 0.0;

            for (Enrollment enr : allActiveEnrollments) {
                String grade = enr.getGrade();
                if (grade == null || !GRADE_POINTS.containsKey(grade)) {
                    continue;
                }

                int credits = enr.getCourse().getCredits();
                double gp = GRADE_POINTS.get(grade);
                boolean passed = !"F".equalsIgnoreCase(grade);

                cumAttempted += credits;
                cumPoints += gp * credits;
                if (passed) {
                    cumEarned += credits;
                }

                AcademicTerm courseTerm = enr.getCourse().getTerm();
                if (courseTerm != null && term.getId().equals(courseTerm.getId())) {
                    termAttempted += credits;
                    termPoints += gp * credits;
                    if (passed) {
                        termEarned += credits;
                    }
                }
            }

            double termGpa = termAttempted > 0
                    ? Math.round((termPoints / termAttempted) * 100.0) / 100.0
                    : 0.0;
            double cumGpa = cumAttempted > 0
                    ? Math.round((cumPoints / cumAttempted) * 100.0) / 100.0
                    : 0.0;

            String standing;
            if (cumAttempted == 0) {
                standing = "In Progress (No Graded Credits)";
                inProgressCount++;
            } else if (cumGpa < PROBATION_GPA_THRESHOLD) {
                standing = "Academic Probation";
                probationCount++;
            } else if (termGpa >= DEANS_LIST_GPA_THRESHOLD && termEarned >= DEANS_LIST_MIN_CREDITS) {
                standing = "Dean's List";
                deansListCount++;
            } else {
                standing = "Good Standing";
                goodStandingCount++;
            }

            boolean hasHold = studentsWithActiveProbationHold.contains(student.getId());
            boolean newlyPlaced = false;

            if (!previewOnly && cumAttempted > 0) {
                if ("Academic Probation".equals(standing) && placeProbationHolds && !hasHold) {
                    AcademicHold hold = new AcademicHold();
                    hold.setStudent(student);
                    hold.setHoldType("ACADEMIC_PROBATION");
                    hold.setReason(String.format(
                            "Academic Probation advising hold (%s): Cumulative GPA %.2f is below the 2.00 requirement.",
                            term.getName(),
                            cumGpa
                    ));
                    hold.setActive(true);
                    hold.setPlacedByEmail(staffEmail);
                    hold.setPlacedAt(now);
                    academicHoldRepository.save(hold);

                    studentsWithActiveProbationHold.add(student.getId());
                    hasHold = true;
                    newlyPlaced = true;
                    newHoldsPlaced++;
                }

                String notifTitle = "Academic Standing Posted: " + standing;
                String notifBody = String.format(
                        "Your %s academic standing is %s (Term GPA: %.2f • Cumulative GPA: %.2f).%s",
                        term.getName(),
                        standing,
                        termGpa,
                        cumGpa,
                        newlyPlaced
                                ? " An Academic Probation advising hold has been placed on your account; please meet with your advisor."
                                : ""
                );

                notificationService.createNotification(
                        student,
                        notifTitle,
                        notifBody,
                        "ACADEMIC_STANDING"
                );
            }

            evaluatedRows.add(new StudentStandingEvaluationDto(
                    student.getId(),
                    getDisplayName(student),
                    student.getEmail(),
                    termAttempted,
                    termEarned,
                    termGpa,
                    cumAttempted,
                    cumEarned,
                    cumGpa,
                    standing,
                    hasHold,
                    newlyPlaced
            ));
        }

        return new TermStandingSummaryDto(
                term.getId(),
                term.getCode(),
                term.getName(),
                previewOnly,
                evaluatedRows.size(),
                deansListCount,
                goodStandingCount,
                probationCount,
                inProgressCount,
                newHoldsPlaced,
                now,
                evaluatedRows
        );
    }

    private String getDisplayName(User user) {
        return (user.getFullName() != null && !user.getFullName().isBlank())
                ? user.getFullName()
                : user.getEmail();
    }
}