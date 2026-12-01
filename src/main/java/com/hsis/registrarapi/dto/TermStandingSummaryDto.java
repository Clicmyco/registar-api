package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;
import java.util.List;

public record TermStandingSummaryDto(
        Long termId,
        String termCode,
        String termName,
        boolean previewOnly,
        int totalStudentsEvaluated,
        int deansListCount,
        int goodStandingCount,
        int probationCount,
        int inProgressCount,
        int newProbationHoldsPlaced,
        LocalDateTime evaluatedAt,
        List<StudentStandingEvaluationDto> students
) {}