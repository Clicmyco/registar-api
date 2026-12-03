package com.hsis.registrarapi.dto;

import java.util.List;

public record UserProfileDto(
        Long id,
        String email,
        String firstName,
        String middleName,
        String lastName,
        String fullName,
        List<String> roles,
        String token,
        String batch
) {
    public UserProfileDto(
            Long id,
            String email,
            String firstName,
            String middleName,
            String lastName,
            String fullName,
            List<String> roles,
            String token) {
        this(id, email, firstName, middleName, lastName, fullName, roles, token, null);
    }
}