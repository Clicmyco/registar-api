package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.service.BulkImportService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;

@RestController
@RequestMapping("/api/import")
@PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
public class BulkImportController {

    private static final MediaType TEXT_CSV_UTF8 =
            new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final BulkImportService bulkImportService;

    public BulkImportController(BulkImportService bulkImportService) {
        this.bulkImportService = bulkImportService;
    }

    @PostMapping(value = "/courses", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importCourses(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "true") boolean dryRun,
            Principal principal) {
        try {
            String csvContent = readCsvFile(file);
            return ResponseEntity.ok(
                    bulkImportService.importCoursesCsv(csvContent, dryRun, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping(value = "/students", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importStudents(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "true") boolean dryRun,
            Principal principal) {
        try {
            String csvContent = readCsvFile(file);
            return ResponseEntity.ok(
                    bulkImportService.importStudentsCsv(csvContent, dryRun, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/templates/{type}")
    public ResponseEntity<?> downloadTemplate(@PathVariable String type) {
        String normalized = type.trim().toLowerCase();
        String filename;
        String content;

        if ("courses".equals(normalized)) {
            filename = "hsis_courses_import_template.csv";
            content = bulkImportService.getCourseTemplateCsv();
        } else if ("students".equals(normalized)) {
            filename = "hsis_students_import_template.csv";
            content = bulkImportService.getStudentTemplateCsv();
        } else {
            return ResponseEntity.badRequest().body("Unknown template type: " + type);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(filename).build()
        );
        return new ResponseEntity<>(content.getBytes(StandardCharsets.UTF_8), headers, HttpStatus.OK);
    }

    private String readCsvFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new RuntimeException("Please select a non-empty .csv file to upload.");
        }
        try {
            return new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Unable to read uploaded CSV file.");
        }
    }
}