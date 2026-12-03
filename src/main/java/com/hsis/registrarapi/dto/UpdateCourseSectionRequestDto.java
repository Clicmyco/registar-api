package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalTime;

public record UpdateCourseSectionRequestDto(
        @NotNull(message = "Seat capacity is required.")
        @Min(value = 1, message = "Seat capacity must be at least 1.")
        @Max(value = 500, message = "Seat capacity cannot exceed 500.")
        Integer maxCapacity,

        @Size(max = 50, message = "Meeting days must be 50 characters or fewer.")
        String meetingDays,

        LocalTime startTime,

        LocalTime endTime,

        @Size(max = 100, message = "Room must be 100 characters or fewer.")
        String room,

        @Size(max = 40, message = "Target batch must be 40 characters or fewer.")
        String targetBatch
) {
    public UpdateCourseSectionRequestDto(
            Integer maxCapacity,
            String meetingDays,
            LocalTime startTime,
            LocalTime endTime,
            String room) {
        this(maxCapacity, meetingDays, startTime, endTime, room, null);
    }
}