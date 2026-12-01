package com.hsis.registrarapi.dto;

public record StudentComponentScoreDto(
        Long componentId,
        String componentName,
        double weightPercentage,
        double maxScore,
        Double pointsEarned,
        double weightedContribution,
        String feedback
) {}