package com.hsis.registrarapi.dto;

public record UpdateProfileRequest(
        String firstName,
        String middleName,
        String lastName
) {}