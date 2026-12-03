package com.hsis.registrarapi.dto;

import java.time.LocalDate;

public record TermStatusUpdateRequest(
        Boolean active,
        Boolean registrationOpen,
        LocalDate addDropDeadline,
        String name,
        Boolean clearAddDropDeadline,
        Boolean newIntakeOpen
) {
    public TermStatusUpdateRequest(Boolean active, Boolean registrationOpen, LocalDate addDropDeadline) {
        this(active, registrationOpen, addDropDeadline, null, false, null);
    }

    public TermStatusUpdateRequest(
            Boolean active,
            Boolean registrationOpen,
            LocalDate addDropDeadline,
            String name,
            Boolean clearAddDropDeadline) {
        this(active, registrationOpen, addDropDeadline, name, clearAddDropDeadline, null);
    }
}