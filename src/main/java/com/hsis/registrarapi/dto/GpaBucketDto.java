package com.hsis.registrarapi.dto;

public record GpaBucketDto(
        String label,
        String range,
        long studentCount,
        double percentage
) {}