package com.hsis.registrarapi.dto;

import java.time.LocalDate;
import java.time.LocalTime;

public record StudentExamSlotDto(
        Long courseId,
        String courseCode,
        String courseTitle,
        int credits,
        String termCode,
        String termName,
        String instructorName,
        LocalDate examDate,
        LocalTime examStartTime,
        LocalTime examEndTime,
        String examRoom,
        boolean scheduled,
        boolean hasConflict
) {}