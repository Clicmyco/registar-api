package com.hsis.registrarapi.dto;

import java.util.List;

public record CourseGradebookDto(
        Long courseId,
        String courseCode,
        String courseTitle,
        double totalConfiguredWeight,
        boolean readyToPublish,
        List<GradebookComponentDto> components,
        List<StudentGradebookRowDto> students
) {}