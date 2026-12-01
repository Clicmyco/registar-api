package com.hsis.registrarapi.dto;

import java.util.List;

public record StudentGradebookRowDto(
        Long enrollmentId,
        Long studentId,
        String studentName,
        String studentEmail,
        double totalWeightedScore,
        double gradedWeightCoverage,
        String projectedLetterGrade,
        String publishedGrade,
        List<StudentComponentScoreDto> scores
) {}