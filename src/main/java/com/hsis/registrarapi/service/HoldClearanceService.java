package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.HoldClearanceRequestDto;
import com.hsis.registrarapi.dto.ResolveClearanceRequestDto;
import com.hsis.registrarapi.dto.SubmitClearanceRequestDto;
import com.hsis.registrarapi.entity.AcademicHold;
import com.hsis.registrarapi.entity.HoldClearanceRequest;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicHoldRepository;
import com.hsis.registrarapi.repository.HoldClearanceRequestRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class HoldClearanceService {

    private final HoldClearanceRequestRepository clearanceRepository;
    private final AcademicHoldRepository holdRepository;
    private final UserRepository userRepository;
    private final AcademicHoldService academicHoldService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;

    public HoldClearanceService(
            HoldClearanceRequestRepository clearanceRepository,
            AcademicHoldRepository holdRepository,
            UserRepository userRepository,
            AcademicHoldService academicHoldService,
            AuditLogService auditLogService,
            NotificationService notificationService) {
        this.clearanceRepository = clearanceRepository;
        this.holdRepository = holdRepository;
        this.userRepository = userRepository;
        this.academicHoldService = academicHoldService;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
    }

    @Transactional
    public HoldClearanceRequestDto submitClearanceRequest(
            SubmitClearanceRequestDto dto,
            String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        AcademicHold hold = holdRepository.findById(dto.holdId())
                .orElseThrow(() -> new RuntimeException("Academic hold not found."));

        if (!hold.getStudent().getId().equals(student.getId())) {
            throw new RuntimeException("You can only request clearance for holds on your own account.");
        }

        if (!hold.isActive()) {
            throw new RuntimeException("This academic hold has already been cleared.");
        }

        if (clearanceRepository.existsByHoldIdAndStatus(hold.getId(), "PENDING")) {
            throw new RuntimeException("A clearance request for this hold is already pending staff review.");
        }

        HoldClearanceRequest request = new HoldClearanceRequest();
        request.setHold(hold);
        request.setStudent(student);
        request.setStudentStatement(dto.studentStatement().trim());
        request.setReferenceNumber(
                dto.referenceNumber() != null && !dto.referenceNumber().isBlank()
                        ? dto.referenceNumber().trim()
                        : null
        );
        request.setStatus("PENDING");
        request.setSubmittedAt(LocalDateTime.now());

        HoldClearanceRequest saved = clearanceRepository.save(request);

        auditLogService.log(
                "HOLD_CLEARANCE_REQUESTED",
                "HoldClearanceRequest",
                "Student " + student.getEmail() + " requested clearance for "
                        + hold.getHoldType() + " hold #" + hold.getId()
        );

        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<HoldClearanceRequestDto> getMyClearanceRequests(String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        return clearanceRepository.findByStudentIdOrderBySubmittedAtDesc(student.getId())
                .stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<HoldClearanceRequestDto> getClearanceRequests(String statusFilter) {
        List<HoldClearanceRequest> items = (statusFilter != null && !statusFilter.isBlank())
                ? clearanceRepository.findByStatusOrderBySubmittedAtAsc(statusFilter.trim().toUpperCase())
                : clearanceRepository.findAllByOrderBySubmittedAtDesc();

        return items.stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public HoldClearanceRequestDto resolveClearanceRequest(
            Long requestId,
            ResolveClearanceRequestDto dto,
            String staffEmail) {
        HoldClearanceRequest request = clearanceRepository.findById(requestId)
                .orElseThrow(() -> new RuntimeException("Hold clearance request not found."));

        if (!"PENDING".equals(request.getStatus())) {
            throw new RuntimeException("This clearance request has already been reviewed.");
        }

        String note = (dto.reviewerNote() != null && !dto.reviewerNote().isBlank())
                ? dto.reviewerNote().trim()
                : (dto.approved() ? "Clearance verified and approved" : "Insufficient clearance documentation");

        request.setReviewedByEmail(staffEmail);
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewerNote(note);

        AcademicHold hold = request.getHold();

        if (dto.approved()) {
            request.setStatus("APPROVED");

            if (hold.isActive()) {
                academicHoldService.liftHold(
                        hold.getId(),
                        "Clearance request #" + request.getId() + " approved: " + note,
                        staffEmail
                );
            }

            auditLogService.log(
                    "HOLD_CLEARANCE_APPROVED",
                    "HoldClearanceRequest",
                    "Approved clearance request #" + request.getId() + " for "
                            + request.getStudent().getEmail() + " by " + staffEmail
            );
        } else {
            request.setStatus("REJECTED");

            auditLogService.log(
                    "HOLD_CLEARANCE_REJECTED",
                    "HoldClearanceRequest",
                    "Rejected clearance request #" + request.getId() + " for "
                            + request.getStudent().getEmail() + " by " + staffEmail
            );

            notificationService.createNotification(
                    request.getStudent(),
                    hold.getHoldType() + " Hold Clearance Rejected",
                    "Your clearance request for the " + hold.getHoldType().toLowerCase()
                            + " hold was not approved (" + note
                            + "). You may submit a new request with updated details.",
                    "HOLD_ALERT"
            );
        }

        HoldClearanceRequest saved = clearanceRepository.save(request);
        return toDto(saved);
    }

    private HoldClearanceRequestDto toDto(HoldClearanceRequest req) {
        AcademicHold hold = req.getHold();
        User student = req.getStudent();
        String fullName = (student.getFullName() != null && !student.getFullName().isBlank())
                ? student.getFullName()
                : student.getEmail();

        return new HoldClearanceRequestDto(
                req.getId(),
                hold.getId(),
                hold.getHoldType(),
                hold.getReason(),
                hold.isActive(),
                student.getId(),
                fullName,
                student.getEmail(),
                req.getStudentStatement(),
                req.getReferenceNumber(),
                req.getStatus(),
                req.getSubmittedAt(),
                req.getReviewedByEmail(),
                req.getReviewedAt(),
                req.getReviewerNote()
        );
    }
}