package com.hsis.registrarapi.dto;

import java.util.List;

public record SectionUpdateResponseDto(
        CourseResponseDto course,
        int previousCapacity,
        int newCapacity,
        int promotedCount,
        List<String> promotedStudentEmails,
        String message
) {}