package com.hsis.registrarapi.dto;

import java.math.BigDecimal;

public record RecordTuitionPaymentRequestDto(
        Long studentId,
        Long termId,
        BigDecimal amount,
        String paymentMethod,
        String referenceNumber,
        String note
) {}