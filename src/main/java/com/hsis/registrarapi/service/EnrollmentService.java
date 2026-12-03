package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.BatchEnrollmentResultDto;
import com.hsis.registrarapi.dto.CourseRosterDto;
import com.hsis.registrarapi.dto.EnrollmentResponseDto;
import com.hsis.registrarapi.dto.PendingEnrollmentDto;
import com.hsis.registrarapi.dto.TranscriptDto;
import com.hsis.registrarapi.dto.TranscriptVerificationResponseDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.GraduationPetition;
import com.hsis.registrarapi.entity.TranscriptVerification;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseOverridePetitionRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import com.hsis.registrarapi.repository.GraduationPetitionRepository;
import com.hsis.registrarapi.repository.TranscriptVerificationRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class EnrollmentService {

    private static final Set<String> VALID_GRADES = Set.of(
            "A", "A-", "B+", "B", "C+", "C", "D", "F"
    );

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

    private static final int MAX_SEMESTER_CREDITS = 19;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AcademicTermRepository academicTermRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final AuditLogService auditLogService;
    private final AcademicHoldService academicHoldService;
    private final NotificationService notificationService;
    private final TranscriptVerificationRepository transcriptVerificationRepository;
    private final CourseOverridePetitionRepository courseOverridePetitionRepository;
    private final GraduationPetitionRepository graduationPetitionRepository;

    @Autowired(required = false)
    private TuitionBillingService tuitionBillingService;

    public EnrollmentService(
            EnrollmentRepository enrollmentRepository,
            UserRepository userRepository,
            CourseRepository courseRepository,
            AuditLogService auditLogService,
            AcademicTermRepository academicTermRepository,
            AcademicHoldService academicHoldService,
            NotificationService notificationService,
            TranscriptVerificationRepository transcriptVerificationRepository,
            CourseOverridePetitionRepository courseOverridePetitionRepository) {
        this(
                enrollmentRepository,
                userRepository,
                courseRepository,
                auditLogService,
                academicTermRepository,
                academicHoldService,
                notificationService,
                transcriptVerificationRepository,
                courseOverridePetitionRepository,
                null
        );
    }

    @Autowired
    public EnrollmentService(
            EnrollmentRepository enrollmentRepository,
            UserRepository userRepository,
            CourseRepository courseRepository,
            AuditLogService auditLogService,
            AcademicTermRepository academicTermRepository,
            AcademicHoldService academicHoldService,
            NotificationService notificationService,
            TranscriptVerificationRepository transcriptVerificationRepository,
            CourseOverridePetitionRepository courseOverridePetitionRepository,
            GraduationPetitionRepository graduationPetitionRepository) {
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.courseRepository = courseRepository;
        this.auditLogService = auditLogService;
        this.academicTermRepository = academicTermRepository;
        this.academicHoldService = academicHoldService;
        this.notificationService = notificationService;
        this.transcriptVerificationRepository = transcriptVerificationRepository;
        this.courseOverridePetitionRepository = courseOverridePetitionRepository;
        this.graduationPetitionRepository = graduationPetitionRepository;
    }

    @Transactional
    public Enrollment enrollStudent(String email, Long courseId) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        // 0a. Enforce active holds
        academicHoldService.assertNoActiveHolds(user.getId());

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found"));

        // 0b. Enforce UG strict cohort isolation vs. PG cohort + modular elective rules
        String studentBatch = user.getBatch();
        String requiredBatch = course.getTargetBatch();
        if (studentBatch != null && !studentBatch.isBlank()) {
            assertNoAcademicFaults(user);
            String normStudentBatch = studentBatch.trim().toUpperCase();
            String normRequiredBatch = requiredBatch != null ? requiredBatch.trim().toUpperCase() : "";

            boolean exactCohortMatch = !normRequiredBatch.isEmpty()
                    && normRequiredBatch.equals(normStudentBatch);
            boolean pgModularElectiveMatch = false;
            if (isPostgraduate(user) && !normRequiredBatch.isEmpty()) {
                String deptPrefix = resolvePgDepartmentPrefix(user);
                pgModularElectiveMatch = normRequiredBatch.equals("PG-ALL")
                        || (!deptPrefix.isEmpty() && normRequiredBatch.equals(deptPrefix + "-ELECTIVE"));
            }

            String studentDept = resolveDepartmentCode(user);
            String courseDept = course.getDepartmentCode() != null
                    ? course.getDepartmentCode().trim().toUpperCase()
                    : "";
            boolean departmentAddDropMatch = normRequiredBatch.isEmpty()
                    && !studentDept.isEmpty()
                    && studentDept.equals(courseDept);

            if (!exactCohortMatch && !pgModularElectiveMatch && !departmentAddDropMatch) {
                throw new RuntimeException(
                        isPostgraduate(user)
                                ? "Program restriction: Your postgraduate account (" + normStudentBatch
                                  + ") may only register for courses published to your cohort or "
                                  + resolvePgDepartmentPrefix(user) + " department courses."
                                : "Batch restriction: Your undergraduate account belongs to Batch " + normStudentBatch
                                  + ", and you may only register for your batch or Software/CS department courses."
                );
            }
          
        }
        Optional<Enrollment> existingEnrollment =
                enrollmentRepository.findByUserIdAndCourseId(user.getId(), course.getId());

        // 0c. Check registration window and cycle eligibility for the course's term
        AcademicTerm targetTerm = course.getTerm() != null
                ? course.getTerm()
                : academicTermRepository.findByActiveTrue().orElse(null);

        if (targetTerm != null && !targetTerm.isRegistrationOpen()) {
            throw new RuntimeException(
                    "Registration is currently closed for " + targetTerm.getName() + "."
            );
        }

        assertStudentEligibleForTermCycle(user, targetTerm);

        // 1. Block if already ENROLLED, PENDING_APPROVAL, or WAITLISTED
        if (existingEnrollment.isPresent()) {
            String currentStatus = existingEnrollment.get().getStatus();
            if ("ENROLLED".equalsIgnoreCase(currentStatus)) {
                throw new RuntimeException("You are already enrolled in this course!");
            }
            if ("PENDING_APPROVAL".equalsIgnoreCase(currentStatus)) {
                throw new RuntimeException("You already have a pending approval request for this course.");
            }
            if ("WAITLISTED".equalsIgnoreCase(currentStatus)) {
                throw new RuntimeException("You are already on the waitlist for this course.");
            }
        }

        // 2a. Enforce semester credit limit (19 UG / 12 PG default, or higher if CREDIT_OVERLOAD approved)
        Long targetTermId = targetTerm != null ? targetTerm.getId() : null;
        int effectiveMaxCredits = getEffectiveSemesterCreditLimit(user, targetTermId);

        int currentCredits = enrollmentRepository.findByUserId(user.getId()).stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus())
                          || "PENDING_APPROVAL".equalsIgnoreCase(e.getStatus())
                          || "WAITLISTED".equalsIgnoreCase(e.getStatus()))
                .filter(e -> {
                    if (targetTermId == null) return true;
                    AcademicTerm eTerm = e.getCourse().getTerm();
                    return eTerm == null || targetTermId.equals(eTerm.getId());
                })
                .mapToInt(e -> e.getCourse().getCredits())
                .sum();

        if (currentCredits + course.getCredits() > effectiveMaxCredits) {
            throw new RuntimeException(
                    "Credit limit exceeded: You currently have " + currentCredits
                    + " enrolled/pending/waitlisted credits"
                    + (targetTerm != null ? " in " + targetTerm.getName() : "")
                    + ". Adding " + course.getCourseCode() + " (" + course.getCredits()
                    + " Cr) would exceed your " + effectiveMaxCredits + "-credit limit."
            );
        }

        // 2b. Enforce course prerequisite unless an approved PREREQUISITE_WAIVER exists
        Course prerequisite = course.getPrerequisite();
        if (prerequisite != null) {
            boolean passedPrerequisite = enrollmentRepository
                    .findByUserIdAndCourseId(user.getId(), prerequisite.getId())
                    .map(e -> "ENROLLED".equalsIgnoreCase(e.getStatus())
                            && e.getGrade() != null
                            && !"F".equalsIgnoreCase(e.getGrade()))
                    .orElse(false);

            boolean hasApprovedWaiver = courseOverridePetitionRepository != null
                    && courseOverridePetitionRepository.existsByStudentIdAndCourseIdAndPetitionTypeAndStatus(
                            user.getId(), course.getId(), "PREREQUISITE_WAIVER", "APPROVED"
                    );

            if (!passedPrerequisite && !hasApprovedWaiver) {
                throw new RuntimeException(
                        "Prerequisite required: You must complete and pass "
                        + prerequisite.getCourseCode() + " (" + prerequisite.getTitle()
                        + ") before requesting " + course.getCourseCode() + "."
                );
            }
        }

        // 2c. Enforce schedule overlap check across enrolled, pending, and waitlisted courses
        validateNoTimeConflict(user, course, targetTerm);

        // 3. Place on WAITLISTED if full, otherwise submit for PENDING_APPROVAL
        long activeCount = enrollmentRepository.countByCourseIdAndStatus(course.getId(), "ENROLLED");
        boolean isFull = activeCount >= course.getMaxCapacity();

        Enrollment enrollment = existingEnrollment.orElseGet(Enrollment::new);
        enrollment.setUser(user);
        enrollment.setCourse(course);
        enrollment.setEnrollmentDate(LocalDateTime.now());
        enrollment.setStatus(isFull ? "WAITLISTED" : "PENDING_APPROVAL");
        enrollment.setAdvisorNote(null);
        enrollment.setReviewedBy(null);
        enrollment.setReviewedAt(null);

        Enrollment saved = enrollmentRepository.save(enrollment);

        auditLogService.log(
                isFull ? "ENROLLMENT_WAITLISTED" : "ENROLLMENT_REQUESTED",
                "Enrollment",
                user.getEmail() + (isFull ? " joined waitlist for " : " requested enrollment in ")
                        + course.getCourseCode()
        );

        return saved;
    }

    @Transactional
    public BatchEnrollmentResultDto enrollStudentBatch(String email, Long termId) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        String rawBatch = user.getBatch();
        if (rawBatch == null || rawBatch.isBlank()) {
            throw new RuntimeException(
                    "Your student account is not assigned to a batch yet. Contact the Registrar to assign your cohort batch."
            );
        }
        String studentBatch = rawBatch.trim().toUpperCase();

        academicHoldService.assertNoActiveHolds(user.getId());
        assertNoAcademicFaults(user);

        AcademicTerm targetTerm = termId != null
                ? academicTermRepository.findById(termId)
                        .orElseThrow(() -> new RuntimeException("Academic term not found."))
                : academicTermRepository.findByActiveTrue().orElse(null);

        if (targetTerm != null && !targetTerm.isRegistrationOpen()) {
            throw new RuntimeException(
                    "Registration is currently closed for " + targetTerm.getName() + "."
            );
        }

        assertStudentEligibleForTermCycle(user, targetTerm);

        Long resolvedTermId = targetTerm != null ? targetTerm.getId() : null;
        List<Course> batchCourses = courseRepository.findAll().stream()
                .filter(c -> c.getTargetBatch() != null
                        && studentBatch.equalsIgnoreCase(c.getTargetBatch().trim()))
                .filter(c -> resolvedTermId == null
                        || (c.getTerm() != null && resolvedTermId.equals(c.getTerm().getId())))
                .sorted(Comparator.comparing(Course::getCourseCode, String.CASE_INSENSITIVE_ORDER))
                .toList();

        if (batchCourses.isEmpty()) {
            throw new RuntimeException(
                    "No courses are assigned to Batch " + studentBatch
                    + (targetTerm != null ? " in " + targetTerm.getName() : "") + "."
            );
        }

        int submittedCount = 0;
        int waitlistedCount = 0;
        int skippedCount = 0;
        List<BatchEnrollmentResultDto.BatchCourseOutcomeDto> outcomes = new ArrayList<>();

        for (Course course : batchCourses) {
            Optional<Enrollment> existing =
                    enrollmentRepository.findByUserIdAndCourseId(user.getId(), course.getId());
            if (existing.isPresent()) {
                String status = existing.get().getStatus();
                if ("ENROLLED".equalsIgnoreCase(status)
                        || "PENDING_APPROVAL".equalsIgnoreCase(status)
                        || "WAITLISTED".equalsIgnoreCase(status)) {
                    skippedCount++;
                    outcomes.add(new BatchEnrollmentResultDto.BatchCourseOutcomeDto(
                            course.getId(),
                            course.getCourseCode(),
                            course.getTitle(),
                            course.getCredits(),
                            "ALREADY_ACTIVE",
                            "Already " + status.toLowerCase().replace('_', ' ')
                    ));
                    continue;
                }
            }

            try {
                Enrollment saved = enrollStudent(email, course.getId());
                if ("WAITLISTED".equalsIgnoreCase(saved.getStatus())) {
                    waitlistedCount++;
                    outcomes.add(new BatchEnrollmentResultDto.BatchCourseOutcomeDto(
                            course.getId(),
                            course.getCourseCode(),
                            course.getTitle(),
                            course.getCredits(),
                            "WAITLISTED",
                            "Section full — added to waitlist"
                    ));
                } else {
                    submittedCount++;
                    outcomes.add(new BatchEnrollmentResultDto.BatchCourseOutcomeDto(
                            course.getId(),
                            course.getCourseCode(),
                            course.getTitle(),
                            course.getCredits(),
                            "PENDING_APPROVAL",
                            "Submitted for advisor approval"
                    ));
                }
            } catch (RuntimeException ex) {
                skippedCount++;
                outcomes.add(new BatchEnrollmentResultDto.BatchCourseOutcomeDto(
                        course.getId(),
                        course.getCourseCode(),
                        course.getTitle(),
                        course.getCredits(),
                        "SKIPPED",
                        ex.getMessage()
                ));
            }
        }

        auditLogService.log(
                "BATCH_ENROLLMENT_SUBMITTED",
                "Enrollment",
                user.getEmail() + " ran batch registration for Batch " + studentBatch
                        + " (" + submittedCount + " submitted, " + waitlistedCount + " waitlisted, "
                        + skippedCount + " skipped)"
        );

        return new BatchEnrollmentResultDto(
                studentBatch,
                targetTerm != null ? targetTerm.getCode() : null,
                targetTerm != null ? targetTerm.getName() : "All Terms",
                batchCourses.size(),
                submittedCount,
                waitlistedCount,
                skippedCount,
                outcomes
        );
    }

    @Transactional(readOnly = true)
    public List<PendingEnrollmentDto> getPendingEnrollments() {
        return enrollmentRepository.findByStatusOrderByEnrollmentDateAsc("PENDING_APPROVAL")
                .stream()
                .map(enrollment -> {
                    Course course = enrollment.getCourse();
                    User student = enrollment.getUser();
                    long activeCount = enrollmentRepository.countByCourseIdAndStatus(course.getId(), "ENROLLED");

                    return new PendingEnrollmentDto(
                            enrollment.getId(),
                            student.getId(),
                            student.getFullName(),
                            student.getEmail(),
                            course.getId(),
                            course.getCourseCode(),
                            course.getTitle(),
                            course.getCredits(),
                            activeCount,
                            course.getMaxCapacity(),
                            enrollment.getEnrollmentDate()
                    );
                })
                .toList();
    }

    @Transactional
    public Enrollment reviewEnrollment(Long enrollmentId, boolean approve, String rawNote, String reviewerEmail) {
        Enrollment enrollment = enrollmentRepository.findById(enrollmentId)
                .orElseThrow(() -> new RuntimeException("Enrollment request not found."));

        if (!"PENDING_APPROVAL".equalsIgnoreCase(enrollment.getStatus())) {
            throw new RuntimeException("Only PENDING_APPROVAL requests can be reviewed.");
        }

        String cleanedNote = (rawNote == null || rawNote.isBlank()) ? null : rawNote.trim();

        if (approve) {
            Course course = enrollment.getCourse();
            long activeCount = enrollmentRepository.countByCourseIdAndStatus(course.getId(), "ENROLLED");
            if (activeCount >= course.getMaxCapacity()) {
                throw new RuntimeException(
                        "Cannot approve: " + course.getCourseCode() + " is now full ("
                                + activeCount + "/" + course.getMaxCapacity() + ")."
                );
            }

            enrollment.setStatus("ENROLLED");
            enrollment.setAdvisorNote(cleanedNote);
            enrollment.setReviewedBy(reviewerEmail);
            enrollment.setReviewedAt(LocalDateTime.now());
            Enrollment saved = enrollmentRepository.save(enrollment);

            if (tuitionBillingService != null) {
                tuitionBillingService.assessEnrollmentApproval(saved, reviewerEmail);
            }

            auditLogService.log(
                    "ENROLLMENT_APPROVED",
                    "Enrollment",
                    "Approved " + enrollment.getUser().getEmail() + " for " + course.getCourseCode()
            );

            notificationService.createNotification(
                    enrollment.getUser(),
                    "Enrollment Approved: " + course.getCourseCode(),
                    "You are now officially enrolled in " + course.getCourseCode() + " (" + course.getTitle() + ")"
                            + (cleanedNote != null ? " — Advisor note: " + cleanedNote : "."),
                    "ENROLLMENT_UPDATE"
            );
            return saved;
        } else {
            if (cleanedNote == null) {
                throw new RuntimeException("Please provide a brief reason when rejecting an enrollment request.");
            }

            enrollment.setStatus("REJECTED");
            enrollment.setAdvisorNote(cleanedNote);
            enrollment.setReviewedBy(reviewerEmail);
            enrollment.setReviewedAt(LocalDateTime.now());
            Enrollment saved = enrollmentRepository.save(enrollment);

            auditLogService.log(
                    "ENROLLMENT_REJECTED",
                    "Enrollment",
                    "Rejected " + enrollment.getUser().getEmail() + " for "
                            + enrollment.getCourse().getCourseCode() + " (" + cleanedNote + ")"
            );

            notificationService.createNotification(
                    enrollment.getUser(),
                    "Enrollment Declined: " + enrollment.getCourse().getCourseCode(),
                    "Your enrollment request for " + enrollment.getCourse().getCourseCode()
                            + " was declined. Reason: " + cleanedNote,
                    "ENROLLMENT_UPDATE"
            );

            promoteNextFromWaitlist(enrollment.getCourse());
            return saved;
        }
    }

    @Transactional(readOnly = true)
    public List<EnrollmentResponseDto> getStudentEnrollments(String email) {
        User student = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("Student not found"));

        return enrollmentRepository.findByUserId(student.getId()).stream()
                .map(this::mapToResponseDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public void dropCourse(String email, Long enrollmentId) {
        Enrollment enrollment = enrollmentRepository.findById(enrollmentId)
                .orElseThrow(() -> new RuntimeException("Enrollment not found"));

        if (!enrollment.getUser().getEmail().equals(email)) {
            throw new RuntimeException("You are not authorized to drop this enrollment!");
        }

        String previousStatus = enrollment.getStatus();
        if ("DROPPED".equalsIgnoreCase(previousStatus)
                || "REJECTED".equalsIgnoreCase(previousStatus)) {
            throw new RuntimeException("This course cannot be dropped in its current state.");
        }

        boolean wasSeatHolder = "ENROLLED".equalsIgnoreCase(previousStatus)
                || "PENDING_APPROVAL".equalsIgnoreCase(previousStatus);

        if (wasSeatHolder) {
            AcademicTerm courseTerm = enrollment.getCourse().getTerm() != null
                    ? enrollment.getCourse().getTerm()
                    : academicTermRepository.findByActiveTrue().orElse(null);

            if (courseTerm != null
                    && courseTerm.getAddDropDeadline() != null
                    && LocalDate.now().isAfter(courseTerm.getAddDropDeadline())) {
                throw new RuntimeException(
                        "The add/drop deadline (" + courseTerm.getAddDropDeadline()
                        + ") for " + courseTerm.getName()
                        + " has passed. Contact your advisor or the registrar for a late drop."
                );
            }
        }

        enrollment.setStatus("DROPPED");
        enrollmentRepository.save(enrollment);

        if ("ENROLLED".equalsIgnoreCase(previousStatus) && tuitionBillingService != null) {
            tuitionBillingService.assessEnrollmentDropCredit(enrollment, email);
        }

        auditLogService.log(
                "COURSE_DROPPED",
                "Enrollment",
                email + " dropped " + enrollment.getCourse().getCourseCode()
                        + " (was " + previousStatus + ")"
        );

        if (wasSeatHolder) {
            promoteNextFromWaitlist(enrollment.getCourse());
        }
    }

    @Transactional
    public String adminDropEnrollment(Long enrollmentId, String rawReason, String staffEmail) {
        Enrollment enrollment = enrollmentRepository.findById(enrollmentId)
                .orElseThrow(() -> new RuntimeException("Enrollment record not found."));

        String previousStatus = enrollment.getStatus();
        if (!"ENROLLED".equalsIgnoreCase(previousStatus)
                && !"PENDING_APPROVAL".equalsIgnoreCase(previousStatus)
                && !"WAITLISTED".equalsIgnoreCase(previousStatus)) {
            throw new RuntimeException("Only active, pending, or waitlisted enrollments can be dropped.");
        }

        boolean wasSeatHolder = "ENROLLED".equalsIgnoreCase(previousStatus)
                || "PENDING_APPROVAL".equalsIgnoreCase(previousStatus);

        String cleanedReason = (rawReason == null || rawReason.isBlank()) ? null : rawReason.trim();
        Course course = enrollment.getCourse();
        User student = enrollment.getUser();

        enrollment.setStatus("DROPPED");
        enrollment.setReviewedBy(staffEmail);
        enrollment.setReviewedAt(LocalDateTime.now());
        enrollment.setAdvisorNote(
                cleanedReason != null
                        ? "Administrative drop (" + staffEmail + "): " + cleanedReason
                        : "Administrative drop processed by " + staffEmail
        );
        enrollmentRepository.save(enrollment);

        if ("ENROLLED".equalsIgnoreCase(previousStatus) && tuitionBillingService != null) {
            tuitionBillingService.assessEnrollmentDropCredit(enrollment, staffEmail);
        }

        auditLogService.log(
                "ADMIN_COURSE_DROPPED",
                "Enrollment",
                "Staff " + staffEmail + " dropped " + student.getEmail()
                        + " from " + course.getCourseCode() + " (was " + previousStatus + ")"
        );

        notificationService.createNotification(
                student,
                "Enrollment Dropped: " + course.getCourseCode(),
                "Your enrollment in " + course.getCourseCode() + " (" + course.getTitle()
                        + ") was dropped by Registrar/Advising staff"
                        + (cleanedReason != null ? ". Reason: " + cleanedReason : "."),
                "ENROLLMENT_UPDATE"
        );

        Optional<String> promotedEmail = wasSeatHolder
                ? promoteNextFromWaitlist(course)
                : Optional.empty();

        return promotedEmail
                .map(promoted -> "Dropped " + student.getEmail() + " from " + course.getCourseCode()
                        + " and auto-promoted " + promoted + " from waitlist to Pending Advisor Approval.")
                .orElse("Dropped " + student.getEmail() + " from " + course.getCourseCode() + ".");
    }

    @Transactional(readOnly = true)
    public List<CourseRosterDto> getCourseRoster(Long courseId) {
        if (!courseRepository.existsById(courseId)) {
            throw new RuntimeException("Course not found");
        }

        return enrollmentRepository.findByCourseId(courseId).stream()
                .map(enrollment -> new CourseRosterDto(
                        enrollment.getId(),
                        enrollment.getUser().getId(),
                        enrollment.getUser().getEmail(),
                        enrollment.getStatus(),
                        enrollment.getEnrollmentDate(),
                        enrollment.getGrade()
                ))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<CourseRosterDto> getCourseRosterForStaff(
            Long courseId,
            String callerEmail,
            boolean hasFullRosterAccess) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found"));

        if (!hasFullRosterAccess) {
            boolean isAssignedInstructor = course.getInstructor() != null
                    && course.getInstructor().getEmail().equalsIgnoreCase(callerEmail);
            if (!isAssignedInstructor) {
                throw new RuntimeException(
                        "Access denied: You are not the assigned instructor for " + course.getCourseCode() + "."
                );
            }
        }

        return getCourseRoster(courseId);
    }

    @Transactional
    public void assignGrade(Long enrollmentId, String rawGrade) {
        Enrollment enrollment = enrollmentRepository.findById(enrollmentId)
                .orElseThrow(() -> new RuntimeException("Enrollment record not found."));

        if (!"ENROLLED".equalsIgnoreCase(enrollment.getStatus())) {
            throw new RuntimeException("Cannot assign a grade unless the student is actively ENROLLED.");
        }

        if (rawGrade == null || rawGrade.isBlank()) {
            enrollment.setGrade(null);
            enrollmentRepository.save(enrollment);
            return;
        }

        String normalized = rawGrade.trim().toUpperCase();
        if (!VALID_GRADES.contains(normalized)) {
            throw new RuntimeException("Invalid grade. Allowed values: A, A-, B+, B, C+, C, D, F.");
        }

        enrollment.setGrade(normalized);
        enrollmentRepository.save(enrollment);

        auditLogService.log(
                "GRADE_ASSIGNED",
                "Enrollment",
                "Assigned grade " + normalized + " to " + enrollment.getUser().getEmail()
                        + " in " + enrollment.getCourse().getCourseCode()
        );
    }

    @Transactional
    public void assignGradeForStaff(
            Long enrollmentId,
            String rawGrade,
            String callerEmail,
            boolean isAdminOrRegistrar) {
        Enrollment enrollment = enrollmentRepository.findById(enrollmentId)
                .orElseThrow(() -> new RuntimeException("Enrollment record not found."));

        Course course = enrollment.getCourse();
        if (!isAdminOrRegistrar) {
            boolean isAssignedInstructor = course.getInstructor() != null
                    && course.getInstructor().getEmail().equalsIgnoreCase(callerEmail);
            if (!isAssignedInstructor) {
                throw new RuntimeException(
                        "Access denied: You can only submit grades for your assigned courses."
                );
            }
        }

        assignGrade(enrollmentId, rawGrade);
    }

    @Transactional
    public TranscriptDto getStudentTranscript(String email) {
        User student = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("Student not found"));
        return buildTranscript(student);
    }

    @Transactional
    public TranscriptDto getStudentTranscriptByUserId(Long userId) {
        User student = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("Student not found"));
        return buildTranscript(student);
    }

    @Transactional(readOnly = true)
    public TranscriptVerificationResponseDto verifyTranscriptCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new RuntimeException("Please enter a transcript verification code.");
        }

        String compact = rawCode.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        String cleaned = compact.matches("^HSIS\\d{4}[A-Z0-9]{8}$")
                ? compact.substring(0, 4) + "-" + compact.substring(4, 8) + "-" + compact.substring(8)
                : rawCode.trim().toUpperCase();

        TranscriptVerification record = transcriptVerificationRepository
                .findByVerificationCodeIgnoreCase(cleaned)
                .orElseThrow(() -> new RuntimeException(
                        "Verification failed: No official transcript matches code \"" + cleaned + "\"."
                ));

        return new TranscriptVerificationResponseDto(
                true,
                record.getVerificationCode(),
                "HSIS University Office of the Registrar",
                record.getStudentName(),
                record.getStudentId(),
                record.getAttemptedCredits(),
                record.getEarnedCredits(),
                record.getCumulativeGpa(),
                record.getAcademicStanding(),
                record.getCourseCount(),
                record.getIssuedAt(),
                record.getConferredProgramCode(),
                record.getConferredProgramName(),
                record.getConferredDiplomaName(),
                record.getConferredAt()
        );
    }

    private TranscriptDto buildTranscript(User student) {
        List<EnrollmentResponseDto> records = enrollmentRepository.findByUserId(student.getId()).stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                .map(this::mapToResponseDto)
                .toList();

        int attemptedCredits = 0;
        int earnedCredits = 0;
        double totalQualityPoints = 0.0;

        for (EnrollmentResponseDto item : records) {
            String grade = item.getGrade();
            if (grade != null && GRADE_POINTS.containsKey(grade)) {
                int credits = item.getCredits();
                double gp = GRADE_POINTS.get(grade);
                attemptedCredits += credits;
                totalQualityPoints += gp * credits;
                if (!"F".equalsIgnoreCase(grade)) {
                    earnedCredits += credits;
                }
            }
        }

        double cumulativeGpa = attemptedCredits > 0
                ? Math.round((totalQualityPoints / attemptedCredits) * 100.0) / 100.0
                : 0.0;

        String standing;
        if (attemptedCredits == 0) {
            standing = "In Progress (No Graded Credits)";
        } else if (cumulativeGpa >= 3.50 && earnedCredits >= 12) {
            standing = "Dean's List";
        } else if (cumulativeGpa >= 2.00) {
            standing = "Good Standing";
        } else {
            standing = "Academic Probation";
        }

        GraduationPetition conferred = graduationPetitionRepository != null
                ? graduationPetitionRepository
                        .findTopByStudentIdAndStatusOrderByConferredAtDesc(student.getId(), "CONFERRED")
                        .orElse(null)
                : null;

        String conferredProgramCode = conferred != null ? conferred.getProgramCode() : null;
        String conferredProgramName = conferred != null ? conferred.getProgramName() : null;
        String conferredDiplomaName = conferred != null ? conferred.getDiplomaName() : null;
        LocalDateTime conferredAt = conferred != null ? conferred.getConferredAt() : null;

        String displayName = (student.getFullName() != null && !student.getFullName().isBlank())
                ? student.getFullName()
                : student.getEmail();

        String snapshotHash = computeTranscriptHash(
                student.getId(),
                displayName,
                attemptedCredits,
                earnedCredits,
                cumulativeGpa,
                standing,
                records,
                conferredProgramCode,
                conferredDiplomaName,
                conferredAt
        );
        final int finalAttemptedCredits = attemptedCredits;
        final int finalEarnedCredits = earnedCredits;

        TranscriptVerification verification = transcriptVerificationRepository
                .findTopByStudentIdAndSnapshotHashOrderByIssuedAtDesc(student.getId(), snapshotHash)
                .orElseGet(() -> {
                    TranscriptVerification tv = new TranscriptVerification(
                            generateUniqueVerificationCode(),
                            student.getId(),
                            displayName,
                            student.getEmail(),
                            finalAttemptedCredits,
                            finalEarnedCredits,
                            cumulativeGpa,
                            standing,
                            records.size(),
                            snapshotHash
                    );
                    tv.setConferredProgramCode(conferredProgramCode);
                    tv.setConferredProgramName(conferredProgramName);
                    tv.setConferredDiplomaName(conferredDiplomaName);
                    tv.setConferredAt(conferredAt);
                    return transcriptVerificationRepository.save(tv);
                });

        return new TranscriptDto(
                student.getId(),
                student.getFullName(),
                student.getEmail(),
                attemptedCredits,
                earnedCredits,
                Math.round(totalQualityPoints * 100.0) / 100.0,
                cumulativeGpa,
                standing,
                verification.getIssuedAt(),
                verification.getVerificationCode(),
                records,
                conferredProgramCode,
                conferredProgramName,
                conferredDiplomaName,
                conferredAt
        );
    }

    private String computeTranscriptHash(
            Long studentId,
            String studentName,
            int attemptedCredits,
            int earnedCredits,
            double cumulativeGpa,
            String standing,
            List<EnrollmentResponseDto> records,
            String conferredProgramCode,
            String conferredDiplomaName,
            LocalDateTime conferredAt) {
        StringBuilder raw = new StringBuilder()
                .append(studentId).append('|')
                .append(studentName).append('|')
                .append(attemptedCredits).append('|')
                .append(earnedCredits).append('|')
                .append(cumulativeGpa).append('|')
                .append(standing);

        for (EnrollmentResponseDto r : records) {
            raw.append('|')
               .append(r.getCourseCode()).append(':')
               .append(r.getCredits()).append(':')
               .append(r.getGrade() != null ? r.getGrade() : "IP");
        }

        if (conferredProgramCode != null) {
            raw.append("|CONFERRED:")
               .append(conferredProgramCode).append(':')
               .append(conferredDiplomaName != null ? conferredDiplomaName : "").append(':')
               .append(conferredAt != null ? conferredAt.toString() : "");
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String generateUniqueVerificationCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        int year = LocalDate.now().getYear();
        String code;
        do {
            StringBuilder suffix = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                suffix.append(chars.charAt(SECURE_RANDOM.nextInt(chars.length())));
            }
            code = "HSIS-" + year + "-" + suffix;
        } while (transcriptVerificationRepository.findByVerificationCodeIgnoreCase(code).isPresent());
        return code;
    }

    private Optional<String> promoteNextFromWaitlist(Course course) {
        long activeCount = enrollmentRepository.countByCourseIdAndStatus(course.getId(), "ENROLLED");
        long pendingCount = enrollmentRepository.countByCourseIdAndStatus(course.getId(), "PENDING_APPROVAL");
        if (activeCount + pendingCount >= course.getMaxCapacity()) {
            return Optional.empty();
        }

        List<Enrollment> queue = enrollmentRepository
                .findByCourseIdAndStatusOrderByEnrollmentDateAsc(course.getId(), "WAITLISTED");

        if (!queue.isEmpty()) {
            Enrollment nextInLine = queue.get(0);
            nextInLine.setStatus("PENDING_APPROVAL");
            nextInLine.setEnrollmentDate(LocalDateTime.now());
            nextInLine.setAdvisorNote("Auto-promoted from waitlist");
            enrollmentRepository.save(nextInLine);

            String promotedEmail = nextInLine.getUser().getEmail();

            auditLogService.log(
                    "WAITLIST_PROMOTED",
                    "Enrollment",
                    "Auto-promoted " + promotedEmail
                            + " from waitlist to PENDING_APPROVAL for " + course.getCourseCode()
            );

            notificationService.createNotification(
                    nextInLine.getUser(),
                    "Waitlist Seat Opened: " + course.getCourseCode(),
                    "A seat became available in " + course.getCourseCode() + " (" + course.getTitle()
                            + "). Your enrollment has been promoted from the waitlist to Pending Advisor Approval.",
                    "WAITLIST_PROMOTED"
            );

            return Optional.of(promotedEmail);
        }

        return Optional.empty();
    }

    private EnrollmentResponseDto mapToResponseDto(Enrollment enrollment) {
        Course c = enrollment.getCourse();
        AcademicTerm term = c.getTerm();

        Integer waitlistPosition = null;
        if ("WAITLISTED".equalsIgnoreCase(enrollment.getStatus())) {
            List<Enrollment> queue = enrollmentRepository
                    .findByCourseIdAndStatusOrderByEnrollmentDateAsc(c.getId(), "WAITLISTED");
            for (int i = 0; i < queue.size(); i++) {
                if (queue.get(i).getId().equals(enrollment.getId())) {
                    waitlistPosition = i + 1;
                    break;
                }
            }
        }

        return new EnrollmentResponseDto(
                enrollment.getId(),
                c.getId(),
                c.getCourseCode(),
                c.getTitle(),
                c.getCredits(),
                enrollment.getStatus(),
                enrollment.getEnrollmentDate(),
                enrollment.getGrade(),
                enrollment.getAdvisorNote(),
                term != null ? term.getCode() : null,
                term != null ? term.getName() : null,
                c.getMeetingDays(),
                c.getStartTime(),
                c.getEndTime(),
                c.getRoom(),
                waitlistPosition
        );
    }

    private void validateNoTimeConflict(User user, Course candidate, AcademicTerm targetTerm) {
        if (candidate.getMeetingDays() == null || candidate.getMeetingDays().isBlank()
                || candidate.getStartTime() == null || candidate.getEndTime() == null) {
            return;
        }

        Set<String> candidateDays = parseDays(candidate.getMeetingDays());
        Long targetTermId = targetTerm != null ? targetTerm.getId() : null;

        List<Enrollment> activeOrPending = enrollmentRepository.findByUserId(user.getId()).stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus())
                          || "PENDING_APPROVAL".equalsIgnoreCase(e.getStatus())
                          || "WAITLISTED".equalsIgnoreCase(e.getStatus()))
                .filter(e -> {
                    if (targetTermId == null) return true;
                    AcademicTerm existingTerm = e.getCourse().getTerm();
                    return existingTerm == null || targetTermId.equals(existingTerm.getId());
                })
                .toList();

        for (Enrollment existing : activeOrPending) {
            Course other = existing.getCourse();
            if (other.getMeetingDays() == null || other.getStartTime() == null || other.getEndTime() == null) {
                continue;
            }

            Set<String> otherDays = parseDays(other.getMeetingDays());
            boolean sharesDay = candidateDays.stream().anyMatch(otherDays::contains);
            boolean timesOverlap = candidate.getStartTime().isBefore(other.getEndTime())
                    && other.getStartTime().isBefore(candidate.getEndTime());

            if (sharesDay && timesOverlap) {
                throw new RuntimeException(
                        "Schedule conflict: " + candidate.getCourseCode()
                        + " (" + candidate.getMeetingDays() + " " + candidate.getStartTime() + "-" + candidate.getEndTime() + ")"
                        + " overlaps with " + other.getCourseCode()
                        + " (" + other.getMeetingDays() + " " + other.getStartTime() + "-" + other.getEndTime() + ")."
                );
            }
        }
    }

    private Set<String> parseDays(String rawDays) {
        return Arrays.stream(rawDays.split(","))
                .map(String::trim)
                .map(String::toUpperCase)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    private boolean isPostgraduate(User user) {
        if ("PG".equalsIgnoreCase(user.getDegreeLevel())) {
            return true;
        }
        String batch = user.getBatch();
        return batch != null && batch.trim().toUpperCase().startsWith("PG-");
    }

    private String resolvePgDepartmentPrefix(User user) {
        if (user.getDepartmentCode() != null && !user.getDepartmentCode().isBlank()) {
            return "PG-" + user.getDepartmentCode().trim().toUpperCase();
        }
        String batch = user.getBatch();
        if (batch != null && batch.trim().toUpperCase().startsWith("PG-")) {
            String[] parts = batch.trim().toUpperCase().split("-");
            if (parts.length >= 2) {
                return parts[0] + "-" + parts[1];
            }
        }
        return "";
    }

    private String resolveDepartmentCode(User user) {
        if (user.getDepartmentCode() != null && !user.getDepartmentCode().isBlank()) {
            return user.getDepartmentCode().trim().toUpperCase();
        }
        String batch = user.getBatch();
        if (batch != null && !batch.isBlank()) {
            String[] parts = batch.trim().toUpperCase().split("-");
            if (parts.length >= 2 && (parts[0].equals("UG") || parts[0].equals("PG"))) {
                return parts[1];
            }
        }
        return "";
    }

    private int getEffectiveSemesterCreditLimit(User user, Long targetTermId) {
        int baseCap = isPostgraduate(user) ? 12 : MAX_SEMESTER_CREDITS;
        if (courseOverridePetitionRepository == null) {
            return baseCap;
        }
        return courseOverridePetitionRepository
                .findByStudentIdAndPetitionTypeAndStatus(user.getId(), "CREDIT_OVERLOAD", "APPROVED")
                .stream()
                .filter(p -> targetTermId == null
                        || p.getTerm() == null
                        || targetTermId.equals(p.getTerm().getId()))
                .map(p -> p.getRequestedMaxCredits() != null ? p.getRequestedMaxCredits() : baseCap)
                .max(Integer::compareTo)
                .map(approved -> Math.max(baseCap, approved))
                .orElse(baseCap);
    }

    private void assertStudentEligibleForTermCycle(User user, AcademicTerm targetTerm) {
        if (targetTerm == null || targetTerm.isNewIntakeOpen()) {
            return;
        }
        boolean isReturningStudent = enrollmentRepository.existsByUserIdAndStatusIn(
                user.getId(),
                Set.of("ENROLLED", "DROPPED")
        );
        if (!isReturningStudent) {
            throw new RuntimeException(
                    "Cycle 2 (Returning Students Only): " + targetTerm.getName()
                    + " is open only to returning students who have been registered in a prior cycle. "
                    + "New incoming student intake opens at the beginning of the academic year."
            );
        }
    }

    private void assertNoAcademicFaults(User user) {
        List<Enrollment> gradedRecords = enrollmentRepository.findByUserId(user.getId()).stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                .filter(e -> e.getGrade() != null && GRADE_POINTS.containsKey(e.getGrade().toUpperCase()))
                .toList();

        if (gradedRecords.isEmpty()) {
            return;
        }

        boolean pg = isPostgraduate(user);
        double minGoodStandingGpa = pg ? 3.00 : 2.00;

        Set<Long> passedCourseIds = gradedRecords.stream()
                .filter(e -> {
                    String g = e.getGrade().toUpperCase();
                    return pg ? (!"F".equals(g) && !"D".equals(g)) : !"F".equals(g);
                })
                .map(e -> e.getCourse().getId())
                .collect(Collectors.toSet());

        int attemptedCredits = 0;
        double qualityPoints = 0.0;
        List<String> unresolvedFailedCourses = new ArrayList<>();

        for (Enrollment e : gradedRecords) {
            String grade = e.getGrade().toUpperCase();
            int credits = e.getCourse().getCredits();
            attemptedCredits += credits;
            qualityPoints += GRADE_POINTS.get(grade) * credits;

            boolean isFailingForLevel = pg
                    ? ("F".equals(grade) || "D".equals(grade))
                    : "F".equals(grade);
            if (isFailingForLevel && !passedCourseIds.contains(e.getCourse().getId())) {
                unresolvedFailedCourses.add(e.getCourse().getCourseCode());
            }
        }

        double gpa = attemptedCredits > 0 ? (qualityPoints / attemptedCredits) : 0.0;
        if (gpa < minGoodStandingGpa) {
            throw new RuntimeException(
                    String.format(
                            "Academic fault: Your %s cumulative GPA (%.2f) is below the %.2f good-standing threshold. Contact your advisor or the Registrar for individual registration.",
                            pg ? "postgraduate" : "undergraduate",
                            gpa,
                            minGoodStandingGpa
                    )
            );
        }

        if (!unresolvedFailedCourses.isEmpty()) {
            throw new RuntimeException(
                    "Academic fault: You have an unresolved "
                    + (pg ? "below-C grade (D/F)" : "failing grade (F)")
                    + " in " + String.join(", ", unresolvedFailedCourses)
                    + ". Contact your advisor or the Registrar to arrange individual remediation."
            );
        }
    }
}