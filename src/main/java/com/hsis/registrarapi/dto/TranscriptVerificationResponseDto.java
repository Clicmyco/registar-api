package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;

public record TranscriptVerificationResponseDto(
        boolean valid,
        String verificationCode,
        String institutionName,
        String studentName,
        Long studentId,
        int attemptedCredits,
        int earnedCredits,
        double cumulativeGpa,
        String academicStanding,
        int courseCount,
        LocalDateTime issuedAt
) {}