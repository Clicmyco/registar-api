package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.CourseOverridePetitionDto;
import com.hsis.registrarapi.dto.ResolveOverridePetitionDto;
import com.hsis.registrarapi.dto.SubmitOverridePetitionDto;
import com.hsis.registrarapi.service.CourseOverrideService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/overrides")
public class CourseOverrideController {

    private final CourseOverrideService courseOverrideService;

    public CourseOverrideController(CourseOverrideService courseOverrideService) {
        this.courseOverrideService = courseOverrideService;
    }

    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<?> submitPetition(
            @Valid @RequestBody SubmitOverridePetitionDto request,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    courseOverrideService.submitPetition(request, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/my")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<List<CourseOverridePetitionDto>> getMyPetitions(Principal principal) {
        return ResponseEntity.ok(courseOverrideService.getMyPetitions(principal.getName()));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<List<CourseOverridePetitionDto>> getPetitions(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(courseOverrideService.getPetitions(status));
    }

    @PatchMapping("/{petitionId}/resolve")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<?> resolvePetition(
            @PathVariable Long petitionId,
            @Valid @RequestBody ResolveOverridePetitionDto request,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    courseOverrideService.resolvePetition(petitionId, request, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}