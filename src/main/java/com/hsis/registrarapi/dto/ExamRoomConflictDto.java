package com.hsis.registrarapi.dto;

import java.time.LocalDate;
import java.time.LocalTime;

public record ExamRoomConflictDto(
        String examRoom,
        LocalDate examDate,
        Long courseAId,
        String courseACode,
        String courseATitle,
        LocalTime courseAStartTime,
        LocalTime courseAEndTime,
        Long courseBId,
        String courseBCode,
        String courseBTitle,
        LocalTime courseBStartTime,
        LocalTime courseBEndTime
) {}