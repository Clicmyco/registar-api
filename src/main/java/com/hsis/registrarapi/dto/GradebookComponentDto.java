package com.hsis.registrarapi.dto;

public record GradebookComponentDto(
        Long id,
        String name,
        double weightPercentage,
        double maxScore,
        int displayOrder
) {}