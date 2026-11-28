
package com.hsis.registrarapi.dto;

import java.util.List;
import java.util.Map;

public record RegistrarAnalyticsDto(
        long totalStudents,
        long activeStudents,
        long totalCourses,
        long activeEnrollments,
        long pendingApprovals,
        long totalWaitlisted,
        long activeHoldsCount,
        Map<String, Long> holdsByType,
        Double averageStudentGpa,
        long gradedStudentCount,
        List<GpaBucketDto> gpaDistribution,
        List<CourseDemandDto> highDemandCourses
) {}