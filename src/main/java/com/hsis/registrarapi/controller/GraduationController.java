package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.GraduationPetitionDto;
import com.hsis.registrarapi.dto.ReviewGraduationPetitionDto;
import com.hsis.registrarapi.dto.SubmitGraduationPetitionDto;
import com.hsis.registrarapi.service.GraduationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/graduation")
public class GraduationController {

    private final GraduationService graduationService;

    public GraduationController(GraduationService graduationService) {
        this.graduationService = graduationService;
    }

    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<?> submitPetition(
            @Valid @RequestBody SubmitGraduationPetitionDto request,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    graduationService.submitPetition(request, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/my")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<List<GraduationPetitionDto>> getMyPetitions(Principal principal) {
        return ResponseEntity.ok(graduationService.getMyPetitions(principal.getName()));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<List<GraduationPetitionDto>> getPetitions(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(graduationService.getPetitions(status));
    }

    @PatchMapping("/{petitionId}/review")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<?> reviewPetition(
            @PathVariable Long petitionId,
            @Valid @RequestBody ReviewGraduationPetitionDto request,
            Authentication authentication) {
        try {
            boolean canConfer = authentication.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())
                            || "ROLE_REGISTRAR".equals(a.getAuthority()));

            return ResponseEntity.ok(
                    graduationService.reviewPetition(
                            petitionId,
                            request,
                            authentication.getName(),
                            canConfer
                    )
            );
        } catch (RuntimeException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Access denied")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
            }
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}