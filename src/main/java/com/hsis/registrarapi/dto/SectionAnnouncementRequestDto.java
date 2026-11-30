package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SectionAnnouncementRequestDto(
        @NotBlank(message = "Announcement subject is required.")
        @Size(max = 120, message = "Subject cannot exceed 120 characters.")
        String subject,

        @NotBlank(message = "Announcement message is required.")
        @Size(max = 1000, message = "Message cannot exceed 1000 characters.")
        String message
) {}