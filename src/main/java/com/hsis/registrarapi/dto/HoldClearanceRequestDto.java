package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;

public record HoldClearanceRequestDto(
        Long id,
        Long holdId,
        String holdType,
        String holdReason,
        boolean holdActive,
        Long studentId,
        String studentName,
        String studentEmail,
        String studentStatement,
        String referenceNumber,
        String status,
        LocalDateTime submittedAt,
        String reviewedByEmail,
        LocalDateTime reviewedAt,
        String reviewerNote
) {}