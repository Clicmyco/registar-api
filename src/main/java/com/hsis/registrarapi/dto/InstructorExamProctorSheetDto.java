package com.hsis.registrarapi.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public record InstructorExamProctorSheetDto(
        Long courseId,
        String courseCode,
        String courseTitle,
        int credits,
        String termCode,
        String termName,
        String instructorName,
        String instructorEmail,
        LocalDate examDate,
        LocalTime examStartTime,
        LocalTime examEndTime,
        String examRoom,
        boolean scheduled,
        int enrolledCount,
        int clearedCount,
        int holdFlaggedCount,
        LocalDateTime generatedAt,
        List<ProctorRosterEntryDto> students
) {}