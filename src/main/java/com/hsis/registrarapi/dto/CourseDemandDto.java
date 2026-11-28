package com.hsis.registrarapi.dto;

public record CourseDemandDto(
        Long courseId,
        String courseCode,
        String title,
        String termCode,
        int enrolledCount,
        int maxCapacity,
        int waitlistCount,
        int pendingCount,
        double fillRatePercent
) {}