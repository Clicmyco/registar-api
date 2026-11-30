package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;

public record GraduationPetitionDto(
        Long id,
        Long studentId,
        String studentName,
        String studentEmail,
        String programCode,
        String programName,
        String diplomaName,
        Long targetTermId,
        String targetTermName,
        int completedCreditsSnapshot,
        int requiredCreditsSnapshot,
        double cumulativeGpaSnapshot,
        String studentNote,
        String status,
        LocalDateTime submittedAt,
        String reviewedByEmail,
        LocalDateTime reviewedAt,
        String reviewerNote,
        String conferredByEmail,
        LocalDateTime conferredAt
) {}