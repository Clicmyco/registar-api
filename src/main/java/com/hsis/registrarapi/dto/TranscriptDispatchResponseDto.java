package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;

public record TranscriptDispatchResponseDto(
        String studentName,
        String studentEmail,
        String recipientName,
        String recipientEmail,
        String organizationName,
        String verificationCode,
        String dispatchedBy,
        LocalDateTime dispatchedAt,
        String deliveryMode
) {}