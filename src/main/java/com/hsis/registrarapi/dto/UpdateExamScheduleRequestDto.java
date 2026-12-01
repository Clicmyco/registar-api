package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;

public record UpdateExamScheduleRequestDto(
        LocalDate examDate,
        LocalTime examStartTime,
        LocalTime examEndTime,
        @Size(max = 80, message = "Exam room must be 80 characters or fewer.")
        String examRoom
) {}