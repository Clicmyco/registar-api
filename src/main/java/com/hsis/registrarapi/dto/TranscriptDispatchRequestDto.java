package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TranscriptDispatchRequestDto(
        @NotBlank(message = "Recipient name is required.")
        @Size(max = 120, message = "Recipient name must be 120 characters or fewer.")
        String recipientName,

        @NotBlank(message = "Recipient email address is required.")
        @Email(message = "Please enter a valid recipient email address.")
        @Size(max = 150, message = "Recipient email must be 150 characters or fewer.")
        String recipientEmail,

        @Size(max = 150, message = "Institution or organization name must be 150 characters or fewer.")
        String organizationName,

        @Size(max = 400, message = "Purpose note must be 400 characters or fewer.")
        String purposeNote
) {}