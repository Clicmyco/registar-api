package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.RegistrarAnalyticsDto;
import com.hsis.registrarapi.service.RegistrarAnalyticsService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/analytics")
@PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
public class RegistrarAnalyticsController {

    private final RegistrarAnalyticsService analyticsService;

    public RegistrarAnalyticsController(RegistrarAnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping
    public ResponseEntity<RegistrarAnalyticsDto> getAnalytics(
            @RequestParam(required = false) Long termId) {
        return ResponseEntity.ok(analyticsService.getAnalyticsSummary(termId));
    }
}