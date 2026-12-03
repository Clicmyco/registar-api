package com.hsis.registrarapi.dto;

import java.util.List;

public record AdminUserResponseDto(
        Long id,
        String fullName,
        String email,
        boolean active,
        List<String> roles,
        String batch,
        String degreeLevel,
        String departmentCode
) {
    public AdminUserResponseDto(
            Long id, String fullName, String email, boolean active, List<String> roles) {
        this(id, fullName, email, active, roles, null, null, null);
    }

    public AdminUserResponseDto(
            Long id, String fullName, String email, boolean active, List<String> roles, String batch) {
        this(id, fullName, email, active, roles, batch, null, null);
    }
}