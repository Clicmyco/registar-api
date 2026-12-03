package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.AdminUserResponseDto;
import com.hsis.registrarapi.dto.UpdateUserBatchRequest;
import com.hsis.registrarapi.dto.UpdateUserRolesRequest;
import com.hsis.registrarapi.dto.UpdateUserStatusRequest;
import com.hsis.registrarapi.service.AdminUserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<List<AdminUserResponseDto>> getAllUsers() {
        return ResponseEntity.ok(adminUserService.getAllUsers());
    }

    @PatchMapping("/{id}/roles")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AdminUserResponseDto> updateUserRoles(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserRolesRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                adminUserService.updateUserRoles(id, request.roles(), authentication.getName())
        );
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AdminUserResponseDto> updateUserStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserStatusRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                adminUserService.updateUserStatus(id, request.active(), authentication.getName())
        );
    }

    @PatchMapping("/{id}/batch")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<AdminUserResponseDto> updateUserBatch(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserBatchRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(
                adminUserService.updateUserBatch(id, request.batch(), authentication.getName())
        );
    }
    @PatchMapping("/{id}/department")
 @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
 public ResponseEntity<AdminUserResponseDto> updateUserDepartment(
         @PathVariable Long id,
         @RequestBody java.util.Map<String, String> payload,
         Authentication authentication) {
     return ResponseEntity.ok(
             adminUserService.updateUserDepartment(
                     id,
                     payload.get("degreeLevel"),
                     payload.get("departmentCode"),
                     authentication.getName()
             )
     );
 }
}