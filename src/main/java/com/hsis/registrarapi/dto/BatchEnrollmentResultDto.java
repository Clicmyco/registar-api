package com.hsis.registrarapi.dto;

import java.util.List;

public record BatchEnrollmentResultDto(
        String batch,
        String termCode,
        String termName,
        int totalBatchCourses,
        int submittedCount,
        int waitlistedCount,
        int skippedCount,
        List<BatchCourseOutcomeDto> outcomes
) {
    public record BatchCourseOutcomeDto(
            Long courseId,
            String courseCode,
            String title,
            int credits,
            String outcome,
            String message
    ) {}
}