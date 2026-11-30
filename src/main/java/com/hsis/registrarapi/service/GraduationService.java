package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.DegreeAuditDto;
import com.hsis.registrarapi.dto.GraduationPetitionDto;
import com.hsis.registrarapi.dto.ReviewGraduationPetitionDto;
import com.hsis.registrarapi.dto.SubmitGraduationPetitionDto;
import com.hsis.registrarapi.dto.TranscriptDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.GraduationPetition;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.GraduationPetitionRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
public class GraduationService {

    private static final double MIN_GRADUATION_GPA = 2.00;
    private static final Set<String> VALID_ACTIONS = Set.of("APPROVE", "CONFER", "REJECT");

    private final GraduationPetitionRepository petitionRepository;
    private final UserRepository userRepository;
    private final AcademicTermRepository academicTermRepository;
    private final AcademicHoldService academicHoldService;
    private final DegreeAuditService degreeAuditService;
    private final EnrollmentService enrollmentService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;

    public GraduationService(
            GraduationPetitionRepository petitionRepository,
            UserRepository userRepository,
            AcademicTermRepository academicTermRepository,
            AcademicHoldService academicHoldService,
            DegreeAuditService degreeAuditService,
            EnrollmentService enrollmentService,
            AuditLogService auditLogService,
            NotificationService notificationService) {
        this.petitionRepository = petitionRepository;
        this.userRepository = userRepository;
        this.academicTermRepository = academicTermRepository;
        this.academicHoldService = academicHoldService;
        this.degreeAuditService = degreeAuditService;
        this.enrollmentService = enrollmentService;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
    }

    @Transactional
    public GraduationPetitionDto submitPetition(
            SubmitGraduationPetitionDto dto,
            String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        // 1. Ensure student has zero active registration/financial/advising holds
        academicHoldService.assertNoActiveHolds(student.getId());

        // 2. Evaluate Degree Audit completion
        DegreeAuditDto audit = degreeAuditService.evaluateStudentAuditById(
                student.getId(),
                dto.programCode()
        );

        if (audit.totalRequiredCredits() <= 0) {
            throw new RuntimeException(
                    "Cannot apply for graduation: No curriculum requirements are configured for "
                            + audit.programCode() + "."
            );
        }

        if (!audit.eligibleForGraduation()) {
            throw new RuntimeException(
                    "Degree requirements incomplete: You have completed "
                            + audit.completedCredits() + " of " + audit.totalRequiredCredits()
                            + " required credits for " + audit.programName() + "."
            );
        }

        // 3. Verify minimum cumulative GPA >= 2.00
        TranscriptDto transcript = enrollmentService.getStudentTranscriptByUserId(student.getId());
        if (transcript.cumulativeGpa() < MIN_GRADUATION_GPA) {
            throw new RuntimeException(
                    String.format(
                            "Minimum cumulative GPA of %.2f is required for graduation clearance (current GPA: %.2f).",
                            MIN_GRADUATION_GPA,
                            transcript.cumulativeGpa()
                    )
            );
        }

        // 4. Prevent duplicate open or already-conferred petitions for the same program
        boolean alreadyActiveOrConferred = petitionRepository
                .existsByStudentIdAndProgramCodeIgnoreCaseAndStatusIn(
                        student.getId(),
                        audit.programCode(),
                        List.of("PENDING", "APPROVED", "CONFERRED")
                );
        if (alreadyActiveOrConferred) {
            throw new RuntimeException(
                    "You already have an active or conferred graduation clearance petition for "
                            + audit.programCode() + "."
            );
        }

        AcademicTerm targetTerm = null;
        if (dto.targetTermId() != null) {
            targetTerm = academicTermRepository.findById(dto.targetTermId())
                    .orElseThrow(() -> new RuntimeException("Target graduation term not found."));
        } else {
            targetTerm = academicTermRepository.findByActiveTrue().orElse(null);
        }

        GraduationPetition petition = new GraduationPetition();
        petition.setStudent(student);
        petition.setProgramCode(audit.programCode());
        petition.setProgramName(audit.programName());
        petition.setDiplomaName(dto.diplomaName().trim());
        petition.setTargetTerm(targetTerm);
        petition.setCompletedCreditsSnapshot(audit.completedCredits());
        petition.setRequiredCreditsSnapshot(audit.totalRequiredCredits());
        petition.setCumulativeGpaSnapshot(transcript.cumulativeGpa());
        petition.setStudentNote(
                dto.studentNote() != null && !dto.studentNote().isBlank()
                        ? dto.studentNote().trim()
                        : null
        );
        petition.setStatus("PENDING");
        petition.setSubmittedAt(LocalDateTime.now());

        GraduationPetition saved = petitionRepository.save(petition);

        auditLogService.log(
                "GRADUATION_PETITION_SUBMITTED",
                "GraduationPetition",
                student.getEmail() + " submitted graduation clearance petition for "
                        + audit.programCode() + " (GPA: " + String.format("%.2f", transcript.cumulativeGpa()) + ")"
        );

        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<GraduationPetitionDto> getMyPetitions(String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        return petitionRepository.findByStudentIdOrderBySubmittedAtDesc(student.getId())
                .stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<GraduationPetitionDto> getPetitions(String statusFilter) {
        List<GraduationPetition> items = (statusFilter != null && !statusFilter.isBlank())
                ? petitionRepository.findByStatusOrderBySubmittedAtAsc(statusFilter.trim().toUpperCase())
                : petitionRepository.findAllByOrderBySubmittedAtDesc();

        return items.stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public GraduationPetitionDto reviewPetition(
            Long petitionId,
            ReviewGraduationPetitionDto dto,
            String staffEmail,
            boolean canConferDegree) {
        GraduationPetition petition = petitionRepository.findById(petitionId)
                .orElseThrow(() -> new RuntimeException("Graduation clearance petition not found."));

        String action = dto.action().trim().toUpperCase();
        if (!VALID_ACTIONS.contains(action)) {
            throw new RuntimeException("Invalid action. Allowed: APPROVE, CONFER, REJECT.");
        }

        if ("CONFERRED".equals(petition.getStatus()) || "REJECTED".equals(petition.getStatus())) {
            throw new RuntimeException(
                    "This graduation petition is already finalized (" + petition.getStatus() + ")."
            );
        }

        LocalDateTime now = LocalDateTime.now();

        if ("APPROVE".equals(action)) {
            if (!"PENDING".equals(petition.getStatus())) {
                throw new RuntimeException("Only PENDING petitions can be marked APPROVED.");
            }
            academicHoldService.assertNoActiveHolds(petition.getStudent().getId());

            String note = (dto.reviewerNote() != null && !dto.reviewerNote().isBlank())
                    ? dto.reviewerNote().trim()
                    : "Academic requirements verified and cleared for degree conferral";

            petition.setStatus("APPROVED");
            petition.setReviewedByEmail(staffEmail);
            petition.setReviewedAt(now);
            petition.setReviewerNote(note);

            GraduationPetition saved = petitionRepository.save(petition);

            auditLogService.log(
                    "GRADUATION_PETITION_APPROVED",
                    "GraduationPetition",
                    "Cleared graduation petition #" + saved.getId() + " for "
                            + saved.getStudent().getEmail() + " by " + staffEmail
            );

            notificationService.createNotification(
                    saved.getStudent(),
                    "Graduation Clearance Approved",
                    "Your graduation application for " + saved.getProgramName()
                            + " has been cleared by Advising/Registrar (" + note + ").",
                    "GRADUATION_UPDATE"
            );

            return toDto(saved);
        }

        if ("CONFER".equals(action)) {
            if (!canConferDegree) {
                throw new RuntimeException(
                        "Access denied: Only Registrar or Admin staff may confer degrees."
                );
            }
            academicHoldService.assertNoActiveHolds(petition.getStudent().getId());

            String note = (dto.reviewerNote() != null && !dto.reviewerNote().isBlank())
                    ? dto.reviewerNote().trim()
                    : "Degree officially conferred by the Office of the Registrar";

            if (petition.getReviewedByEmail() == null) {
                petition.setReviewedByEmail(staffEmail);
                petition.setReviewedAt(now);
            }
            petition.setReviewerNote(note);
            petition.setStatus("CONFERRED");
            petition.setConferredByEmail(staffEmail);
            petition.setConferredAt(now);

            GraduationPetition saved = petitionRepository.save(petition);

            auditLogService.log(
                    "DEGREE_CONFERRED",
                    "GraduationPetition",
                    "Conferred " + saved.getProgramName() + " (" + saved.getProgramCode()
                            + ") upon " + saved.getStudent().getEmail() + " by " + staffEmail
            );

            notificationService.createNotification(
                    saved.getStudent(),
                    "Degree Officially Conferred",
                    "Congratulations! Your " + saved.getProgramName()
                            + " degree has been officially conferred (" + note + ").",
                    "GRADUATION_UPDATE"
            );

            return toDto(saved);
        }

        // REJECT
        String note = (dto.reviewerNote() != null && !dto.reviewerNote().isBlank())
                ? dto.reviewerNote().trim()
                : "Graduation clearance petition declined";

        petition.setStatus("REJECTED");
        petition.setReviewedByEmail(staffEmail);
        petition.setReviewedAt(now);
        petition.setReviewerNote(note);

        GraduationPetition saved = petitionRepository.save(petition);

        auditLogService.log(
                "GRADUATION_PETITION_REJECTED",
                "GraduationPetition",
                "Rejected graduation petition #" + saved.getId() + " for "
                        + saved.getStudent().getEmail() + " by " + staffEmail
        );

        notificationService.createNotification(
                saved.getStudent(),
                "Graduation Clearance Declined",
                "Your graduation clearance application for " + saved.getProgramName()
                        + " was declined (" + note + ").",
                "GRADUATION_UPDATE"
        );

        return toDto(saved);
    }

    private GraduationPetitionDto toDto(GraduationPetition p) {
        User student = p.getStudent();
        AcademicTerm term = p.getTargetTerm();

        String fullName = (student.getFullName() != null && !student.getFullName().isBlank())
                ? student.getFullName()
                : student.getEmail();

        return new GraduationPetitionDto(
                p.getId(),
                student.getId(),
                fullName,
                student.getEmail(),
                p.getProgramCode(),
                p.getProgramName(),
                p.getDiplomaName(),
                term != null ? term.getId() : null,
                term != null ? term.getName() : null,
                p.getCompletedCreditsSnapshot(),
                p.getRequiredCreditsSnapshot(),
                p.getCumulativeGpaSnapshot(),
                p.getStudentNote(),
                p.getStatus(),
                p.getSubmittedAt(),
                p.getReviewedByEmail(),
                p.getReviewedAt(),
                p.getReviewerNote(),
                p.getConferredByEmail(),
                p.getConferredAt()
        );
    }
}