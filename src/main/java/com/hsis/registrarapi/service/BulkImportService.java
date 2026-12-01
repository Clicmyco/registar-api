package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.BulkImportRowResultDto;
import com.hsis.registrarapi.dto.BulkImportSummaryDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class BulkImportService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Set<String> VALID_DAYS =
            Set.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
    private static final DateTimeFormatter FLEX_TIME =
            DateTimeFormatter.ofPattern("H:mm");
    private static final String DEFAULT_TEMP_PASSWORD = "ChangeMe123!";

    private final CourseRepository courseRepository;
    private final AcademicTermRepository academicTermRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;

    public BulkImportService(
            CourseRepository courseRepository,
            AcademicTermRepository academicTermRepository,
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            AuditLogService auditLogService) {
        this.courseRepository = courseRepository;
        this.academicTermRepository = academicTermRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public BulkImportSummaryDto importCoursesCsv(String csvContent, boolean dryRun, String staffEmail) {
        List<List<String>> table = parseCsv(csvContent);
        if (table.isEmpty()) {
            throw new RuntimeException("CSV file is empty.");
        }

        Map<String, Integer> headers = mapHeaders(table.get(0));
        int codeIdx = findColumn(headers, "coursecode", "code");
        int titleIdx = findColumn(headers, "title", "coursetitle");
        int creditsIdx = findColumn(headers, "credits", "credithours");

        if (codeIdx < 0 || titleIdx < 0 || creditsIdx < 0) {
            throw new RuntimeException(
                    "Missing required course CSV columns: courseCode, title, credits."
            );
        }

        int capIdx = findColumn(headers, "maxcapacity", "capacity", "seats");
        int termIdx = findColumn(headers, "termcode", "term");
        int prereqIdx = findColumn(headers, "prerequisitecoursecode", "prerequisite", "prereq");
        int instIdx = findColumn(headers, "instructoremail", "instructor");
        int daysIdx = findColumn(headers, "meetingdays", "days");
        int startIdx = findColumn(headers, "starttime");
        int endIdx = findColumn(headers, "endtime");
        int roomIdx = findColumn(headers, "room", "location");

        Set<String> seenCodesInBatch = new HashSet<>();
        Map<String, Course> pendingCoursesByCode = new LinkedHashMap<>();
        List<BulkImportRowResultDto> results = new ArrayList<>();

        int validCount = 0;
        int duplicateCount = 0;
        int errorCount = 0;

        for (int i = 1; i < table.size(); i++) {
            List<String> row = table.get(i);
            int rowNumber = i + 1;

            String rawCode = getCell(row, codeIdx).toUpperCase(Locale.ROOT);
            String title = getCell(row, titleIdx);
            String rawCredits = getCell(row, creditsIdx);

            if (rawCode.isEmpty() || title.isEmpty()) {
                errorCount++;
                results.add(new BulkImportRowResultDto(
                        rowNumber,
                        rawCode.isEmpty() ? "(blank)" : rawCode,
                        title,
                        "ERROR",
                        "Course code and title are required."
                ));
                continue;
            }

            if (seenCodesInBatch.contains(rawCode) || courseRepository.findByCourseCode(rawCode).isPresent()) {
                duplicateCount++;
                results.add(new BulkImportRowResultDto(
                        rowNumber,
                        rawCode,
                        title,
                        "SKIPPED_DUPLICATE",
                        "Course code " + rawCode + " already exists."
                ));
                continue;
            }

            int credits;
            try {
                credits = Integer.parseInt(rawCredits);
                if (credits < 1 || credits > 5) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException ex) {
                errorCount++;
                results.add(new BulkImportRowResultDto(
                        rowNumber,
                        rawCode,
                        title,
                        "ERROR",
                        "Credits must be an integer between 1 and 5."
                ));
                continue;
            }

            int maxCapacity = 30;
            String rawCap = getCell(row, capIdx);
            if (!rawCap.isEmpty()) {
                try {
                    maxCapacity = Integer.parseInt(rawCap);
                    if (maxCapacity < 1 || maxCapacity > 500) {
                        throw new NumberFormatException();
                    }
                } catch (NumberFormatException ex) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "Max capacity must be an integer between 1 and 500."
                    ));
                    continue;
                }
            }

            AcademicTerm term = null;
            String rawTerm = getCell(row, termIdx);
            if (!rawTerm.isEmpty()) {
                term = academicTermRepository.findByCodeIgnoreCase(rawTerm).orElse(null);
                if (term == null) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "Academic term not found for code: " + rawTerm
                    ));
                    continue;
                }
            }

            Course prerequisite = null;
            String rawPrereq = getCell(row, prereqIdx).toUpperCase(Locale.ROOT);
            if (!rawPrereq.isEmpty()) {
                if (rawPrereq.equals(rawCode)) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "A course cannot list itself as a prerequisite."
                    ));
                    continue;
                }
                prerequisite = pendingCoursesByCode.get(rawPrereq);
                if (prerequisite == null) {
                    prerequisite = courseRepository.findByCourseCode(rawPrereq).orElse(null);
                }
                if (prerequisite == null) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "Prerequisite course not found: " + rawPrereq
                    ));
                    continue;
                }
            }

            User instructor = null;
            String rawInstructor = getCell(row, instIdx).toLowerCase(Locale.ROOT);
            if (!rawInstructor.isEmpty()) {
                instructor = userRepository.findByEmail(rawInstructor).orElse(null);
                boolean isValidInstructor = instructor != null
                        && instructor.isActive()
                        && instructor.getRoles().stream().anyMatch(r -> "ROLE_INSTRUCTOR".equals(r.getName()));
                if (!isValidInstructor) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "Active instructor not found for email: " + rawInstructor
                    ));
                    continue;
                }
            }

            String normalizedDays = null;
            String rawDays = getCell(row, daysIdx);
            if (!rawDays.isEmpty()) {
                List<String> dayTokens = new ArrayList<>();
                boolean badDay = false;
                for (String token : rawDays.split("[,;/\\s]+")) {
                    String d = token.trim().toUpperCase(Locale.ROOT);
                    if (d.isEmpty()) continue;
                    if (!VALID_DAYS.contains(d)) {
                        badDay = true;
                        break;
                    }
                    if (!dayTokens.contains(d)) {
                        dayTokens.add(d);
                    }
                }
                if (badDay || dayTokens.isEmpty()) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "Invalid meetingDays value: " + rawDays + " (expected MON,TUE,WED,THU,FRI)"
                    ));
                    continue;
                }
                normalizedDays = String.join(",", dayTokens);
            }

            String rawStart = getCell(row, startIdx);
            String rawEnd = getCell(row, endIdx);
            LocalTime startTime = null;
            LocalTime endTime = null;

            if (!rawStart.isEmpty() || !rawEnd.isEmpty()) {
                if (rawStart.isEmpty() || rawEnd.isEmpty()) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "Both startTime and endTime must be provided together."
                    ));
                    continue;
                }
                try {
                    startTime = LocalTime.parse(rawStart, FLEX_TIME);
                    endTime = LocalTime.parse(rawEnd, FLEX_TIME);
                } catch (DateTimeParseException ex) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "Invalid time format (expected HH:mm): " + rawStart + " - " + rawEnd
                    ));
                    continue;
                }
                if (!startTime.isBefore(endTime)) {
                    errorCount++;
                    results.add(new BulkImportRowResultDto(
                            rowNumber,
                            rawCode,
                            title,
                            "ERROR",
                            "endTime (" + rawEnd + ") must be after startTime (" + rawStart + ")."
                    ));
                    continue;
                }
            }

            String cleanRoom = getCell(row, roomIdx);
            if (cleanRoom.length() > 50) {
                cleanRoom = cleanRoom.substring(0, 50);
            }

            Course course = new Course();
            course.setCourseCode(rawCode);
            course.setTitle(title);
            course.setCredits(credits);
            course.setMaxCapacity(maxCapacity);
            course.setTerm(term);
            course.setPrerequisite(prerequisite);
            course.setInstructor(instructor);
            course.setMeetingDays(normalizedDays);
            course.setStartTime(startTime);
            course.setEndTime(endTime);
            course.setRoom(cleanRoom.isEmpty() ? null : cleanRoom);

            if (!dryRun) {
                course = courseRepository.save(course);
            }

            seenCodesInBatch.add(rawCode);
            pendingCoursesByCode.put(rawCode, course);
            validCount++;

            results.add(new BulkImportRowResultDto(
                    rowNumber,
                    rawCode,
                    title,
                    dryRun ? "VALID" : "IMPORTED",
                    dryRun
                            ? "Ready to publish (" + credits + " cr, cap " + maxCapacity + ")."
                            : "Published to course catalog."
            ));
        }

        if (!dryRun && validCount > 0) {
            auditLogService.log(
                    "BULK_IMPORT_EXECUTED",
                    "Course",
                    "Bulk imported " + validCount + " course(s) (" + duplicateCount + " duplicate(s) skipped, "
                            + errorCount + " error(s)) by " + staffEmail
            );
        }

        return new BulkImportSummaryDto(
                "COURSES",
                dryRun,
                results.size(),
                validCount,
                duplicateCount,
                errorCount,
                results
        );
    }

    @Transactional
    public BulkImportSummaryDto importStudentsCsv(String csvContent, boolean dryRun, String staffEmail) {
        List<List<String>> table = parseCsv(csvContent);
        if (table.isEmpty()) {
            throw new RuntimeException("CSV file is empty.");
        }

        Map<String, Integer> headers = mapHeaders(table.get(0));
        int emailIdx = findColumn(headers, "email", "studentemail");
        int firstIdx = findColumn(headers, "firstname", "givenname");
        int middleIdx = findColumn(headers, "middlename");
        int lastIdx = findColumn(headers, "lastname", "surname");
        int fullIdx = findColumn(headers, "fullname", "name", "studentname");
        int passIdx = findColumn(headers, "password", "initialpassword");

        if (emailIdx < 0 || (firstIdx < 0 && fullIdx < 0)) {
            throw new RuntimeException(
                    "Missing required student CSV columns: email and firstName (or fullName)."
            );
        }

        Role studentRole = null;
        if (!dryRun) {
            studentRole = roleRepository.findByName("ROLE_STUDENT")
                    .orElseGet(() -> {
                        Role r = new Role();
                        r.setName("ROLE_STUDENT");
                        return roleRepository.save(r);
                    });
        }

        Set<String> seenEmailsInBatch = new HashSet<>();
        List<BulkImportRowResultDto> results = new ArrayList<>();

        int validCount = 0;
        int duplicateCount = 0;
        int errorCount = 0;

        for (int i = 1; i < table.size(); i++) {
            List<String> row = table.get(i);
            int rowNumber = i + 1;

            String email = getCell(row, emailIdx).toLowerCase(Locale.ROOT);
            String firstName = getCell(row, firstIdx);
            String middleName = getCell(row, middleIdx);
            String lastName = getCell(row, lastIdx);
            String fullName = getCell(row, fullIdx);

            if (firstName.isEmpty() && !fullName.isEmpty()) {
                String[] parts = fullName.trim().split("\\s+");
                firstName = parts[0];
                if (parts.length == 2) {
                    lastName = parts[1];
                } else if (parts.length >= 3) {
                    middleName = parts[1];
                    lastName = String.join(" ", java.util.Arrays.copyOfRange(parts, 2, parts.length));
                }
            }

            String displayLabel = buildDisplayName(firstName, middleName, lastName, email);

            if (email.isEmpty() || !EMAIL_PATTERN.matcher(email).matches()) {
                errorCount++;
                results.add(new BulkImportRowResultDto(
                        rowNumber,
                        email.isEmpty() ? "(blank)" : email,
                        displayLabel,
                        "ERROR",
                        "Invalid or missing email address."
                ));
                continue;
            }

            if (firstName.isEmpty()) {
                errorCount++;
                results.add(new BulkImportRowResultDto(
                        rowNumber,
                        email,
                        email,
                        "ERROR",
                        "Student firstName or fullName is required."
                ));
                continue;
            }

            if (seenEmailsInBatch.contains(email) || userRepository.findByEmail(email).isPresent()) {
                duplicateCount++;
                results.add(new BulkImportRowResultDto(
                        rowNumber,
                        email,
                        displayLabel,
                        "SKIPPED_DUPLICATE",
                        "Account already exists for " + email + "."
                ));
                continue;
            }

            String rawPassword = getCell(row, passIdx);
            boolean usedDefaultPassword = rawPassword.isEmpty();
            String effectivePassword = usedDefaultPassword ? DEFAULT_TEMP_PASSWORD : rawPassword;

            if (effectivePassword.length() < 6) {
                errorCount++;
                results.add(new BulkImportRowResultDto(
                        rowNumber,
                        email,
                        displayLabel,
                        "ERROR",
                        "Password must be at least 6 characters."
                ));
                continue;
            }

            if (!dryRun) {
                User student = new User();
                student.setFirstName(firstName);
                student.setMiddleName(middleName.isEmpty() ? null : middleName);
                student.setLastName(lastName.isEmpty() ? null : lastName);
                student.setEmail(email);
                student.setPasswordHash(passwordEncoder.encode(effectivePassword));
                student.setActive(true);
                student.setRoles(Set.of(studentRole));
                userRepository.save(student);
            }

            seenEmailsInBatch.add(email);
            validCount++;

            results.add(new BulkImportRowResultDto(
                    rowNumber,
                    email,
                    displayLabel,
                    dryRun ? "VALID" : "IMPORTED",
                    dryRun
                            ? (usedDefaultPassword
                                    ? "Ready to onboard (default temp password)."
                                    : "Ready to onboard (custom password).")
                            : "Student account created with ROLE_STUDENT."
            ));
        }

        if (!dryRun && validCount > 0) {
            auditLogService.log(
                    "BULK_IMPORT_EXECUTED",
                    "User",
                    "Bulk onboarded " + validCount + " student account(s) (" + duplicateCount + " duplicate(s) skipped, "
                            + errorCount + " error(s)) by " + staffEmail
            );
        }

        return new BulkImportSummaryDto(
                "STUDENTS",
                dryRun,
                results.size(),
                validCount,
                duplicateCount,
                errorCount,
                results
        );
    }

   public String getCourseTemplateCsv() {
        String activeTermCode = academicTermRepository.findByActiveTrue()
                .map(AcademicTerm::getCode)
                .orElse("");

        String sampleInstructorEmail = userRepository.findAll().stream()
                .filter(u -> u.isActive()
                        && u.getRoles().stream().anyMatch(r -> "ROLE_INSTRUCTOR".equals(r.getName())))
                .map(User::getEmail)
                .findFirst()
                .orElse("");

        return String.format("""
                courseCode,title,credits,maxCapacity,termCode,prerequisiteCourseCode,instructorEmail,meetingDays,startTime,endTime,room
                CS410,Distributed Systems,3,30,%s,,%s,"MON,WED",09:00,10:30,Engineering 301
                CS420,Advanced Distributed Algorithms,3,25,%s,CS410,%s,"TUE,THU",11:00,12:30,Engineering 305
                """, activeTermCode, sampleInstructorEmail, activeTermCode, sampleInstructorEmail);
    }

    public String getStudentTemplateCsv() {
        return """
                firstName,middleName,lastName,email,password
                Sara,Bekele,Tadesse,sara.tadesse@hsis.edu,Welcome2026!
                Yonatan,,Girma,yonatan.girma@hsis.edu,
                """;
    }

    private List<List<String>> parseCsv(String raw) {
        List<List<String>> rows = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return rows;
        }

        String content = raw.startsWith("\uFEFF") ? raw.substring(1) : raw;
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < content.length(); i++) {
            char ch = content.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < content.length() && content.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                } else if (ch == '\r' || ch == '\n') {
                    if (ch == '\r' && i + 1 < content.length() && content.charAt(i + 1) == '\n') {
                        i++;
                    }
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                    if (!isRowBlank(currentRow)) {
                        rows.add(currentRow);
                    }
                    currentRow = new ArrayList<>();
                } else {
                    field.append(ch);
                }
            }
        }

        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString().trim());
            if (!isRowBlank(currentRow)) {
                rows.add(currentRow);
            }
        }

        return rows;
    }

    private boolean isRowBlank(List<String> row) {
        return row.stream().allMatch(String::isEmpty);
    }

    private Map<String, Integer> mapHeaders(List<String> headerRow) {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < headerRow.size(); i++) {
            String normalized = headerRow.get(i)
                    .toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9]", "");
            if (!normalized.isEmpty()) {
                map.putIfAbsent(normalized, i);
            }
        }
        return map;
    }

    private int findColumn(Map<String, Integer> headers, String... aliases) {
        for (String alias : aliases) {
            Integer idx = headers.get(alias);
            if (idx != null) return idx;
        }
        return -1;
    }

    private String getCell(List<String> row, int index) {
        if (index < 0 || index >= row.size()) return "";
        return row.get(index).trim();
    }

    private String buildDisplayName(String first, String middle, String last, String fallbackEmail) {
        StringBuilder sb = new StringBuilder();
        if (!first.isEmpty()) sb.append(first);
        if (!middle.isEmpty()) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(middle);
        }
        if (!last.isEmpty()) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(last);
        }
        return sb.isEmpty() ? fallbackEmail : sb.toString();
    }
}