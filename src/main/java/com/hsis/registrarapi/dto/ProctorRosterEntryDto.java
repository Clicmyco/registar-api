package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;

public record ProctorRosterEntryDto(
        Long enrollmentId,
        Long studentId,
        String studentName,
        String studentEmail,
        boolean hasActiveHold,
        LocalDateTime enrolledAt
) {}