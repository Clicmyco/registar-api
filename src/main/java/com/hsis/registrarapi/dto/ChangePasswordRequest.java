package com.hsis.registrarapi.dto;

public record ChangePasswordRequest(
        String currentPassword,
        String newPassword
) {}