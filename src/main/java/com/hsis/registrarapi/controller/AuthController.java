package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.ChangePasswordRequest;
import com.hsis.registrarapi.dto.ForgotPasswordDto;
import com.hsis.registrarapi.dto.ResetPasswordDto;
import com.hsis.registrarapi.dto.UpdateProfileRequest;
import com.hsis.registrarapi.dto.UserLoginDto;
import com.hsis.registrarapi.dto.UserRegistrationDto;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.service.UserService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody UserRegistrationDto registrationData) {
        try {
            User savedUser = userService.registerUser(registrationData);
            return ResponseEntity.ok(savedUser);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody UserLoginDto loginData) {
        try {
            String token = userService.loginUser(loginData);
            return ResponseEntity.ok(Map.of("token", token));
        } catch (RuntimeException e) {
            return ResponseEntity.status(401).body(e.getMessage());
        }
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@RequestBody ForgotPasswordDto request) {
        try {
            userService.requestPasswordReset(request.getEmail());
            return ResponseEntity.ok("A 6-digit confirmation code has been sent to your email.");
        } catch (RuntimeException e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestBody ResetPasswordDto request) {
        try {
            userService.resetPassword(request.getEmail(), request.getCode(), request.getNewPassword());
            return ResponseEntity.ok("Password updated successfully! You can now sign in.");
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getMyProfile(Authentication auth) {
        try {
            return ResponseEntity.ok(userService.getUserProfile(auth.getName()));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> updateMyProfile(
            @RequestBody UpdateProfileRequest request,
            Authentication auth) {
        try {
            return ResponseEntity.ok(userService.updateUserProfile(auth.getName(), request));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/change-password")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> changeMyPassword(
            @RequestBody ChangePasswordRequest request,
            Authentication auth) {
        try {
            userService.changePassword(auth.getName(), request);
            return ResponseEntity.ok(Map.of("message", "Password changed successfully."));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}