package com.hsis.registrarapi.dto;

public record StudentStandingEvaluationDto(
        Long studentId,
        String studentName,
        String studentEmail,
        int termAttemptedCredits,
        int termEarnedCredits,
        double termGpa,
        int cumulativeAttemptedCredits,
        int cumulativeEarnedCredits,
        double cumulativeGpa,
        String academicStanding,
        boolean probationHoldActive,
        boolean probationHoldNewlyPlaced
) {}