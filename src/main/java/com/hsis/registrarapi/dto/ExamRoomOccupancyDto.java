package com.hsis.registrarapi.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record ExamRoomOccupancyDto(
        LocalDate examDate,
        String examRoom,
        LocalTime examStartTime,
        LocalTime examEndTime,
        int courseCount,
        List<String> courseCodes,
        List<String> courseTitles,
        int enrolledCandidates,
        int totalSectionCapacity,
        int occupancyPercent,
        boolean hasRoomConflict
) {}