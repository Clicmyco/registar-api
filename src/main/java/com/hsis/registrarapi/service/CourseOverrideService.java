package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CourseOverridePetitionDto;
import com.hsis.registrarapi.dto.ResolveOverridePetitionDto;
import com.hsis.registrarapi.dto.SubmitOverridePetitionDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.CourseOverridePetition;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseOverridePetitionRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
public class CourseOverrideService {

    private static final Set<String> VALID_TYPES = Set.of(
            "PREREQUISITE_WAIVER", "CREDIT_OVERLOAD"
    );

    private final CourseOverridePetitionRepository petitionRepository;
    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final AcademicTermRepository academicTermRepository;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;

    public CourseOverrideService(
            CourseOverridePetitionRepository petitionRepository,
            UserRepository userRepository,
            CourseRepository courseRepository,
            AcademicTermRepository academicTermRepository,
            AuditLogService auditLogService,
            NotificationService notificationService) {
        this.petitionRepository = petitionRepository;
        this.userRepository = userRepository;
        this.courseRepository = courseRepository;
        this.academicTermRepository = academicTermRepository;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
    }

    @Transactional
    public CourseOverridePetitionDto submitPetition(
            SubmitOverridePetitionDto dto,
            String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        String normalizedType = dto.petitionType().trim().toUpperCase();
        if (!VALID_TYPES.contains(normalizedType)) {
            throw new RuntimeException(
                    "Invalid petition type. Allowed: PREREQUISITE_WAIVER, CREDIT_OVERLOAD."
            );
        }

        Course course = null;
        if (dto.courseId() != null) {
            course = courseRepository.findById(dto.courseId())
                    .orElseThrow(() -> new RuntimeException("Target course not found."));
        }

        AcademicTerm term = null;
        if (dto.termId() != null) {
            term = academicTermRepository.findById(dto.termId())
                    .orElseThrow(() -> new RuntimeException("Academic term not found."));
        } else if (course != null && course.getTerm() != null) {
            term = course.getTerm();
        } else {
            term = academicTermRepository.findByActiveTrue().orElse(null);
        }

        Integer requestedCredits = null;

        if ("PREREQUISITE_WAIVER".equals(normalizedType)) {
            if (course == null) {
                throw new RuntimeException("Please select the course requiring a prerequisite waiver.");
            }
            if (course.getPrerequisite() == null) {
                throw new RuntimeException(
                        course.getCourseCode() + " does not have a prerequisite requirement to waive."
                );
            }
            boolean alreadyOpenOrGranted = petitionRepository
                    .existsByStudentIdAndCourseIdAndPetitionTypeAndStatusIn(
                            student.getId(),
                            course.getId(),
                            "PREREQUISITE_WAIVER",
                            List.of("PENDING", "APPROVED")
                    );
            if (alreadyOpenOrGranted) {
                throw new RuntimeException(
                        "You already have a pending or approved prerequisite waiver for "
                                + course.getCourseCode() + "."
                );
            }
        } else {
            // CREDIT_OVERLOAD
            if (dto.requestedMaxCredits() == null
                    || dto.requestedMaxCredits() < 20
                    || dto.requestedMaxCredits() > 27) {
                throw new RuntimeException(
                        "Requested credit limit must be between 20 and 27 credits."
                );
            }
            requestedCredits = dto.requestedMaxCredits();

            Long targetTermId = term != null ? term.getId() : null;
            boolean hasPendingOverload = petitionRepository
                    .findByStudentIdAndPetitionTypeAndStatus(
                            student.getId(), "CREDIT_OVERLOAD", "PENDING"
                    )
                    .stream()
                    .anyMatch(p -> targetTermId == null
                            || p.getTerm() == null
                            || targetTermId.equals(p.getTerm().getId()));

            if (hasPendingOverload) {
                throw new RuntimeException(
                        "You already have a pending credit overload petition for this term."
                );
            }
        }

        CourseOverridePetition petition = new CourseOverridePetition();
        petition.setStudent(student);
        petition.setPetitionType(normalizedType);
        petition.setCourse(course);
        petition.setTerm(term);
        petition.setRequestedMaxCredits(requestedCredits);
        petition.setStudentJustification(dto.studentJustification().trim());
        petition.setStatus("PENDING");
        petition.setSubmittedAt(LocalDateTime.now());

        CourseOverridePetition saved = petitionRepository.save(petition);

        auditLogService.log(
                "OVERRIDE_PETITION_SUBMITTED",
                "CourseOverridePetition",
                student.getEmail() + " submitted " + normalizedType
                        + (course != null ? " for " + course.getCourseCode() : "")
                        + (requestedCredits != null ? " (up to " + requestedCredits + " Cr)" : "")
        );

        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<CourseOverridePetitionDto> getMyPetitions(String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        return petitionRepository.findByStudentIdOrderBySubmittedAtDesc(student.getId())
                .stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CourseOverridePetitionDto> getPetitions(String statusFilter) {
        List<CourseOverridePetition> items = (statusFilter != null && !statusFilter.isBlank())
                ? petitionRepository.findByStatusOrderBySubmittedAtAsc(statusFilter.trim().toUpperCase())
                : petitionRepository.findAllByOrderBySubmittedAtDesc();

        return items.stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public CourseOverridePetitionDto resolvePetition(
            Long petitionId,
            ResolveOverridePetitionDto dto,
            String staffEmail) {
        CourseOverridePetition petition = petitionRepository.findById(petitionId)
                .orElseThrow(() -> new RuntimeException("Course override petition not found."));

        if (!"PENDING".equals(petition.getStatus())) {
            throw new RuntimeException("This override petition has already been reviewed.");
        }

        if (dto.approved()) {
            if ("CREDIT_OVERLOAD".equals(petition.getPetitionType())
                    && dto.approvedMaxCredits() != null) {
                if (dto.approvedMaxCredits() < 20 || dto.approvedMaxCredits() > 27) {
                    throw new RuntimeException(
                            "Approved credit ceiling must be between 20 and 27 credits."
                    );
                }
                petition.setRequestedMaxCredits(dto.approvedMaxCredits());
            }

            String note = (dto.reviewerNote() != null && !dto.reviewerNote().isBlank())
                    ? dto.reviewerNote().trim()
                    : "Override petition approved";

            petition.setStatus("APPROVED");
            petition.setReviewedByEmail(staffEmail);
            petition.setReviewedAt(LocalDateTime.now());
            petition.setReviewerNote(note);

            CourseOverridePetition saved = petitionRepository.save(petition);

            String summary = "PREREQUISITE_WAIVER".equals(petition.getPetitionType())
                    ? "Prerequisite waiver approved for " + petition.getCourse().getCourseCode()
                    : "Credit overload approved up to " + petition.getRequestedMaxCredits() + " credits";

            auditLogService.log(
                    "OVERRIDE_PETITION_APPROVED",
                    "CourseOverridePetition",
                    summary + " (" + petition.getStudent().getEmail() + ") by " + staffEmail
            );

            notificationService.createNotification(
                    petition.getStudent(),
                    "Override Petition Approved",
                    summary + " (" + note + "). You may now submit your course enrollment request.",
                    "OVERRIDE_UPDATE"
            );

            return toDto(saved);
        } else {
            String note = (dto.reviewerNote() != null && !dto.reviewerNote().isBlank())
                    ? dto.reviewerNote().trim()
                    : "Override petition declined by academic advising";

            petition.setStatus("REJECTED");
            petition.setReviewedByEmail(staffEmail);
            petition.setReviewedAt(LocalDateTime.now());
            petition.setReviewerNote(note);

            CourseOverridePetition saved = petitionRepository.save(petition);

            auditLogService.log(
                    "OVERRIDE_PETITION_REJECTED",
                    "CourseOverridePetition",
                    "Rejected " + petition.getPetitionType() + " petition #" + petition.getId()
                            + " for " + petition.getStudent().getEmail() + " by " + staffEmail
            );

            notificationService.createNotification(
                    petition.getStudent(),
                    "Override Petition Declined",
                    "Your " + petition.getPetitionType().toLowerCase().replace('_', ' ')
                            + " petition was not approved (" + note + ").",
                    "OVERRIDE_UPDATE"
            );

            return toDto(saved);
        }
    }

    private CourseOverridePetitionDto toDto(CourseOverridePetition p) {
        User student = p.getStudent();
        Course course = p.getCourse();
        AcademicTerm term = p.getTerm();

        String fullName = (student.getFullName() != null && !student.getFullName().isBlank())
                ? student.getFullName()
                : student.getEmail();

        return new CourseOverridePetitionDto(
                p.getId(),
                student.getId(),
                fullName,
                student.getEmail(),
                p.getPetitionType(),
                course != null ? course.getId() : null,
                course != null ? course.getCourseCode() : null,
                course != null ? course.getTitle() : null,
                (course != null && course.getPrerequisite() != null)
                        ? course.getPrerequisite().getCourseCode()
                        : null,
                term != null ? term.getId() : null,
                term != null ? term.getName() : null,
                p.getRequestedMaxCredits(),
                p.getStudentJustification(),
                p.getStatus(),
                p.getSubmittedAt(),
                p.getReviewedByEmail(),
                p.getReviewedAt(),
                p.getReviewerNote()
        );
    }
}