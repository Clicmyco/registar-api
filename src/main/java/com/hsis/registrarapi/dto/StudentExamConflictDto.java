package com.hsis.registrarapi.dto;

import java.time.LocalDate;
import java.time.LocalTime;

public record StudentExamConflictDto(
        Long studentId,
        String studentName,
        String studentEmail,
        LocalDate examDate,
        Long courseAId,
        String courseACode,
        String courseATitle,
        LocalTime courseAStartTime,
        LocalTime courseAEndTime,
        String courseARoom,
        Long courseBId,
        String courseBCode,
        String courseBTitle,
        LocalTime courseBStartTime,
        LocalTime courseBEndTime,
        String courseBRoom
) {}