package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CourseGradebookDto;
import com.hsis.registrarapi.dto.GradebookComponentDto;
import com.hsis.registrarapi.dto.GradebookComponentRequestDto;
import com.hsis.registrarapi.dto.ScoreEntryRequestDto;
import com.hsis.registrarapi.dto.StudentComponentScoreDto;
import com.hsis.registrarapi.dto.StudentGradebookRowDto;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.GradebookComponent;
import com.hsis.registrarapi.entity.StudentAssessmentScore;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import com.hsis.registrarapi.repository.GradebookComponentRepository;
import com.hsis.registrarapi.repository.StudentAssessmentScoreRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class GradebookService {

    private static final double WEIGHT_TOLERANCE = 0.01;

    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final GradebookComponentRepository componentRepository;
    private final StudentAssessmentScoreRepository scoreRepository;
    private final EnrollmentService enrollmentService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;

    public GradebookService(
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            UserRepository userRepository,
            GradebookComponentRepository componentRepository,
            StudentAssessmentScoreRepository scoreRepository,
            EnrollmentService enrollmentService,
            AuditLogService auditLogService,
            NotificationService notificationService) {
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.componentRepository = componentRepository;
        this.scoreRepository = scoreRepository;
        this.enrollmentService = enrollmentService;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public CourseGradebookDto getCourseGradebook(
            Long courseId,
            String callerEmail,
            boolean hasFullAccess) {
        Course course = authorizeCourseAccess(courseId, callerEmail, hasFullAccess);
        return buildCourseGradebook(course);
    }

    @Transactional
    public GradebookComponentDto addComponent(
            Long courseId,
            GradebookComponentRequestDto dto,
            String callerEmail,
            boolean hasFullAccess) {
        Course course = authorizeCourseAccess(courseId, callerEmail, hasFullAccess);

        List<GradebookComponent> existing =
                componentRepository.findByCourseIdOrderByDisplayOrderAscIdAsc(courseId);

        double currentTotal = existing.stream()
                .mapToDouble(GradebookComponent::getWeightPercentage)
                .sum();

        double incomingWeight = roundTwo(dto.weightPercentage());
        if (currentTotal + incomingWeight > 100.0 + WEIGHT_TOLERANCE) {
            throw new RuntimeException(
                    String.format(
                            "Total grading weight cannot exceed 100%% (currently %.1f%% configured; %.1f%% remaining).",
                            currentTotal,
                            Math.max(0.0, 100.0 - currentTotal)
                    )
            );
        }

        GradebookComponent component = new GradebookComponent();
        component.setCourse(course);
        component.setName(dto.name().trim());
        component.setWeightPercentage(incomingWeight);
        component.setMaxScore(dto.maxScore() != null ? roundTwo(dto.maxScore()) : 100.0);
        component.setDisplayOrder(dto.displayOrder() != null ? dto.displayOrder() : existing.size() + 1);

        GradebookComponent saved = componentRepository.save(component);

        auditLogService.log(
                "GRADEBOOK_COMPONENT_ADDED",
                "GradebookComponent",
                "Added '" + saved.getName() + "' (" + saved.getWeightPercentage() + "%) to "
                        + course.getCourseCode() + " by " + callerEmail
        );

        return toComponentDto(saved);
    }

    @Transactional
    public void deleteComponent(
            Long componentId,
            String callerEmail,
            boolean hasFullAccess) {
        GradebookComponent component = componentRepository.findById(componentId)
                .orElseThrow(() -> new RuntimeException("Gradebook component not found."));

        Course course = authorizeCourseAccess(
                component.getCourse().getId(),
                callerEmail,
                hasFullAccess
        );

        scoreRepository.deleteByComponentId(component.getId());
        componentRepository.delete(component);

        auditLogService.log(
                "GRADEBOOK_COMPONENT_REMOVED",
                "GradebookComponent",
                "Removed '" + component.getName() + "' from " + course.getCourseCode() + " by " + callerEmail
        );
    }

    @Transactional
    public CourseGradebookDto saveScores(
            Long courseId,
            List<ScoreEntryRequestDto> entries,
            String callerEmail,
            boolean hasFullAccess) {
        Course course = authorizeCourseAccess(courseId, callerEmail, hasFullAccess);

        if (entries == null || entries.isEmpty()) {
            return buildCourseGradebook(course);
        }

        LocalDateTime now = LocalDateTime.now();

        for (ScoreEntryRequestDto entry : entries) {
            GradebookComponent component = componentRepository.findById(entry.componentId())
                    .orElseThrow(() -> new RuntimeException("Gradebook component not found."));

            if (!course.getId().equals(component.getCourse().getId())) {
                throw new RuntimeException("Component does not belong to course " + course.getCourseCode() + ".");
            }

            Enrollment enrollment = enrollmentRepository.findById(entry.enrollmentId())
                    .orElseThrow(() -> new RuntimeException("Enrollment record not found."));

            if (!course.getId().equals(enrollment.getCourse().getId())
                    || !"ENROLLED".equalsIgnoreCase(enrollment.getStatus())) {
                throw new RuntimeException("Student is not actively enrolled in " + course.getCourseCode() + ".");
            }

            if (entry.pointsEarned() != null && entry.pointsEarned() > component.getMaxScore()) {
                throw new RuntimeException(
                        "Score for '" + component.getName() + "' cannot exceed maximum score of "
                                + component.getMaxScore() + "."
                );
            }

            StudentAssessmentScore score = scoreRepository
                    .findByComponentIdAndEnrollmentId(component.getId(), enrollment.getId())
                    .orElseGet(StudentAssessmentScore::new);

            score.setComponent(component);
            score.setEnrollment(enrollment);
            score.setPointsEarned(entry.pointsEarned() != null ? roundTwo(entry.pointsEarned()) : null);
            score.setFeedback(
                    entry.feedback() != null && !entry.feedback().isBlank()
                            ? entry.feedback().trim()
                            : null
            );
            score.setUpdatedByEmail(callerEmail);
            score.setUpdatedAt(now);

            scoreRepository.save(score);
        }

        return buildCourseGradebook(course);
    }

    @Transactional
    public CourseGradebookDto publishFinalGrades(
            Long courseId,
            String callerEmail,
            boolean hasFullAccess) {
        Course course = authorizeCourseAccess(courseId, callerEmail, hasFullAccess);
        CourseGradebookDto gradebook = buildCourseGradebook(course);

        if (!gradebook.readyToPublish()) {
            throw new RuntimeException(
                    String.format(
                            "Cannot publish final grades: Component weights must total exactly 100%% (currently %.1f%%).",
                            gradebook.totalConfiguredWeight()
                    )
            );
        }

        int publishedCount = 0;
        for (StudentGradebookRowDto row : gradebook.students()) {
            if (row.gradedWeightCoverage() <= 0.0) {
                continue;
            }

            enrollmentService.assignGradeForStaff(
                    row.enrollmentId(),
                    row.projectedLetterGrade(),
                    callerEmail,
                    hasFullAccess
            );
            publishedCount++;

            enrollmentRepository.findById(row.enrollmentId()).ifPresent(enr ->
                    notificationService.createNotification(
                            enr.getUser(),
                            "Final Grade Published: " + course.getCourseCode(),
                            "Your final grade for " + course.getCourseCode() + " (" + course.getTitle()
                                    + ") has been posted: " + row.projectedLetterGrade()
                                    + " (" + String.format("%.1f%%", row.totalWeightedScore()) + ").",
                            "GRADE_PUBLISHED"
                    )
            );
        }

        if (publishedCount == 0) {
            throw new RuntimeException("No graded student assessments found to publish.");
        }

        auditLogService.log(
                "GRADEBOOK_PUBLISHED",
                "Course",
                "Published " + publishedCount + " calculated final grade(s) for "
                        + course.getCourseCode() + " by " + callerEmail
        );

        return buildCourseGradebook(course);
    }

    @Transactional(readOnly = true)
    public StudentGradebookRowDto getStudentCourseBreakdown(Long courseId, String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        Enrollment enrollment = enrollmentRepository.findByUserIdAndCourseId(student.getId(), courseId)
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                .orElseThrow(() -> new RuntimeException("You are not enrolled in this course."));

        List<GradebookComponent> components =
                componentRepository.findByCourseIdOrderByDisplayOrderAscIdAsc(courseId);

        Map<Long, StudentAssessmentScore> scoreByComponent = new HashMap<>();
        for (StudentAssessmentScore s : scoreRepository.findByEnrollmentId(enrollment.getId())) {
            scoreByComponent.put(s.getComponent().getId(), s);
        }

        return evaluateStudentRow(enrollment, components, scoreByComponent);
    }

    public static String mapPercentageToLetterGrade(double percentage) {
        if (percentage >= 90.0) return "A";
        if (percentage >= 85.0) return "A-";
        if (percentage >= 80.0) return "B+";
        if (percentage >= 75.0) return "B";
        if (percentage >= 70.0) return "C+";
        if (percentage >= 65.0) return "C";
        if (percentage >= 50.0) return "D";
        return "F";
    }

    private Course authorizeCourseAccess(Long courseId, String callerEmail, boolean hasFullAccess) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found."));

        if (!hasFullAccess) {
            boolean isAssigned = course.getInstructor() != null
                    && course.getInstructor().getEmail().equalsIgnoreCase(callerEmail);
            if (!isAssigned) {
                throw new RuntimeException(
                        "Access denied: You are not the assigned instructor for " + course.getCourseCode() + "."
                );
            }
        }
        return course;
    }

    private CourseGradebookDto buildCourseGradebook(Course course) {
        List<GradebookComponent> components =
                componentRepository.findByCourseIdOrderByDisplayOrderAscIdAsc(course.getId());

        double totalWeight = roundTwo(
                components.stream().mapToDouble(GradebookComponent::getWeightPercentage).sum()
        );
        boolean readyToPublish = !components.isEmpty() && Math.abs(totalWeight - 100.0) <= WEIGHT_TOLERANCE;

        List<Enrollment> enrolledStudents = enrollmentRepository.findByCourseId(course.getId()).stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                .toList();

        List<StudentAssessmentScore> allScores = scoreRepository.findByComponentCourseId(course.getId());
        Map<Long, Map<Long, StudentAssessmentScore>> scoresByEnrollment = new HashMap<>();
        for (StudentAssessmentScore s : allScores) {
            scoresByEnrollment
                    .computeIfAbsent(s.getEnrollment().getId(), k -> new HashMap<>())
                    .put(s.getComponent().getId(), s);
        }

        List<StudentGradebookRowDto> studentRows = enrolledStudents.stream()
                .map(enr -> evaluateStudentRow(
                        enr,
                        components,
                        scoresByEnrollment.getOrDefault(enr.getId(), Map.of())
                ))
                .toList();

        List<GradebookComponentDto> componentDtos = components.stream()
                .map(this::toComponentDto)
                .toList();

        return new CourseGradebookDto(
                course.getId(),
                course.getCourseCode(),
                course.getTitle(),
                totalWeight,
                readyToPublish,
                componentDtos,
                studentRows
        );
    }

    private StudentGradebookRowDto evaluateStudentRow(
            Enrollment enrollment,
            List<GradebookComponent> components,
            Map<Long, StudentAssessmentScore> scoreMap) {
        User student = enrollment.getUser();
        String displayName = (student.getFullName() != null && !student.getFullName().isBlank())
                ? student.getFullName()
                : student.getEmail();

        double totalWeighted = 0.0;
        double gradedWeightCoverage = 0.0;
        List<StudentComponentScoreDto> breakdown = new ArrayList<>();

        for (GradebookComponent comp : components) {
            StudentAssessmentScore scoreEntity = scoreMap.get(comp.getId());
            Double points = scoreEntity != null ? scoreEntity.getPointsEarned() : null;
            String feedback = scoreEntity != null ? scoreEntity.getFeedback() : null;

            double contribution = 0.0;
            if (points != null && comp.getMaxScore() > 0) {
                contribution = roundTwo((points / comp.getMaxScore()) * comp.getWeightPercentage());
                totalWeighted += contribution;
                gradedWeightCoverage += comp.getWeightPercentage();
            }

            breakdown.add(new StudentComponentScoreDto(
                    comp.getId(),
                    comp.getName(),
                    comp.getWeightPercentage(),
                    comp.getMaxScore(),
                    points,
                    contribution,
                    feedback
            ));
        }

        double roundedTotal = roundTwo(totalWeighted);
        double roundedCoverage = roundTwo(gradedWeightCoverage);
        String projectedLetter = roundedCoverage > 0.0
                ? mapPercentageToLetterGrade(roundedTotal)
                : "—";

        return new StudentGradebookRowDto(
                enrollment.getId(),
                student.getId(),
                displayName,
                student.getEmail(),
                roundedTotal,
                roundedCoverage,
                projectedLetter,
                enrollment.getGrade(),
                breakdown
        );
    }

    private GradebookComponentDto toComponentDto(GradebookComponent c) {
        return new GradebookComponentDto(
                c.getId(),
                c.getName(),
                c.getWeightPercentage(),
                c.getMaxScore(),
                c.getDisplayOrder()
        );
    }

    private double roundTwo(double val) {
        return Math.round(val * 100.0) / 100.0;
    }
}