package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;

public record CourseOverridePetitionDto(
        Long id,
        Long studentId,
        String studentName,
        String studentEmail,
        String petitionType,
        Long courseId,
        String courseCode,
        String courseTitle,
        String prerequisiteCourseCode,
        Long termId,
        String termName,
        Integer requestedMaxCredits,
        String studentJustification,
        String status,
        LocalDateTime submittedAt,
        String reviewedByEmail,
        LocalDateTime reviewedAt,
        String reviewerNote
) {}