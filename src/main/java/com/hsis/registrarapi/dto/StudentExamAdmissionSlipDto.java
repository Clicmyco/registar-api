package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;
import java.util.List;

public record StudentExamAdmissionSlipDto(
        Long studentId,
        String studentName,
        String studentEmail,
        String termLabel,
        boolean hasActiveHold,
        int enrolledCourseCount,
        int scheduledExamCount,
        int conflictCount,
        LocalDateTime generatedAt,
        List<StudentExamSlotDto> exams
) {}