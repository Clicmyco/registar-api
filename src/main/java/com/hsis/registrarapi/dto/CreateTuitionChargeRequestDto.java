package com.hsis.registrarapi.dto;

import java.math.BigDecimal;

public record CreateTuitionChargeRequestDto(
        Long studentId,
        Long termId,
        String chargeType,
        String description,
        BigDecimal amount
) {}