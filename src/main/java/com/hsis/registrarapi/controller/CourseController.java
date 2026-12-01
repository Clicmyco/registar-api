package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.CourseDto;
import com.hsis.registrarapi.dto.CourseResponseDto;
import com.hsis.registrarapi.dto.SectionAnnouncementRequestDto;
import com.hsis.registrarapi.dto.UpdateCourseSectionRequestDto;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.service.CourseService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.hsis.registrarapi.dto.UpdateExamScheduleRequestDto;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final CourseService courseService;

    public CourseController(CourseService courseService) {
        this.courseService = courseService;
    }

    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR')")
    @PostMapping
    public ResponseEntity<Course> createCourse(@Valid @RequestBody CourseDto courseData) {
        Course savedCourse = courseService.createCourse(courseData);
        return ResponseEntity.ok(savedCourse);
    }

    @PreAuthorize("hasAnyRole('STUDENT', 'ADMIN', 'REGISTRAR', 'ADVISOR')")
    @GetMapping
    public ResponseEntity<List<CourseResponseDto>> getAllCourses(
            @RequestParam(required = false) Long termId) {
        List<CourseResponseDto> courses = courseService.getAllCourses(termId);
        return ResponseEntity.ok(courses);
    }

    @GetMapping("/my-teaching")
    @PreAuthorize("hasAnyRole('INSTRUCTOR', 'ADMIN', 'REGISTRAR')")
    public ResponseEntity<List<CourseResponseDto>> getMyTeachingCourses(Principal principal) {
        return ResponseEntity.ok(courseService.getCoursesByInstructor(principal.getName()));
    }

    @PutMapping("/{courseId}/instructor")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<CourseResponseDto> assignInstructor(
            @PathVariable Long courseId,
            @RequestBody(required = false) Map<String, Long> body) {
        Long instructorId = (body != null) ? body.get("instructorId") : null;
        return ResponseEntity.ok(courseService.assignInstructor(courseId, instructorId));
    }

    @PatchMapping("/{courseId}/section")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> updateCourseSection(
            @PathVariable Long courseId,
            @Valid @RequestBody UpdateCourseSectionRequestDto request,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    courseService.updateSectionAndPromoteWaitlist(
                            courseId,
                            request,
                            principal.getName()
                    )
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PatchMapping("/{courseId}/exam-schedule")
@PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
public ResponseEntity<?> updateExamSchedule(
        @PathVariable Long courseId,
        @Valid @RequestBody UpdateExamScheduleRequestDto request,
        Principal principal) {
    try {
        return ResponseEntity.ok(
                courseService.updateExamSchedule(courseId, request, principal.getName())
        );
    } catch (RuntimeException e) {
        return ResponseEntity.badRequest().body(e.getMessage());
    }
}

    @PostMapping("/{courseId}/announcements")
    @PreAuthorize("hasAnyRole('INSTRUCTOR', 'ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> sendSectionAnnouncement(
            @PathVariable Long courseId,
            @Valid @RequestBody SectionAnnouncementRequestDto request,
            Authentication authentication) {
        try {
            boolean isAdminOrRegistrar = authentication != null
                    && authentication.getAuthorities().stream().anyMatch(a ->
                            "ROLE_ADMIN".equals(a.getAuthority())
                                    || "ROLE_REGISTRAR".equals(a.getAuthority()));

            int recipientCount = courseService.sendSectionAnnouncement(
                    courseId,
                    request.subject(),
                    request.message(),
                    authentication.getName(),
                    isAdminOrRegistrar
            );

            return ResponseEntity.ok(Map.of(
                    "recipientCount", recipientCount,
                    "message", "Announcement sent to " + recipientCount + " enrolled student(s)."
            ));
        } catch (RuntimeException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Access denied")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
            }
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}