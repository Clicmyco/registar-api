package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.ExamConflictMatrixDto;
import com.hsis.registrarapi.dto.ExamRoomConflictDto;
import com.hsis.registrarapi.dto.ExamRoomOccupancyDto;
import com.hsis.registrarapi.dto.InstructorExamProctorSheetDto;
import com.hsis.registrarapi.dto.ProctorRosterEntryDto;
import com.hsis.registrarapi.dto.StudentExamAdmissionSlipDto;
import com.hsis.registrarapi.dto.StudentExamConflictDto;
import com.hsis.registrarapi.dto.StudentExamSlotDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class ExamScheduleService {

    private static final DateTimeFormatter TIME_HM = DateTimeFormatter.ofPattern("HH:mm");

    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final AcademicTermRepository academicTermRepository;
    private final AcademicHoldService academicHoldService;
    private final AuditLogService auditLogService;
    private final TransactionTemplate requiresNewReadOnlyTx;

    public ExamScheduleService(
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            UserRepository userRepository,
            AcademicTermRepository academicTermRepository,
            AcademicHoldService academicHoldService,
            AuditLogService auditLogService,
            PlatformTransactionManager transactionManager) {
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.academicTermRepository = academicTermRepository;
        this.academicHoldService = academicHoldService;
        this.auditLogService = auditLogService;
        this.requiresNewReadOnlyTx = new TransactionTemplate(transactionManager);
        this.requiresNewReadOnlyTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadOnlyTx.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public ExamConflictMatrixDto getConflictMatrix(Long termId) {
        List<Course> courses = (termId != null)
                ? courseRepository.findByTermId(termId)
                : courseRepository.findAll();

        List<Course> scheduledCourses = courses.stream()
                .filter(this::isExamScheduled)
                .sorted(Comparator
                        .comparing(Course::getExamDate)
                        .thenComparing(Course::getExamStartTime)
                        .thenComparing(Course::getCourseCode, String.CASE_INSENSITIVE_ORDER))
                .toList();

        // 1. Detect Exam Hall / Room Double-Bookings
        List<ExamRoomConflictDto> roomConflicts = new ArrayList<>();
        Set<Long> roomConflictedCourseIds = new HashSet<>();

        for (int i = 0; i < scheduledCourses.size(); i++) {
            Course a = scheduledCourses.get(i);
            if (a.getExamRoom() == null || a.getExamRoom().isBlank()) continue;

            for (int j = i + 1; j < scheduledCourses.size(); j++) {
                Course b = scheduledCourses.get(j);
                if (b.getExamRoom() == null || b.getExamRoom().isBlank()) continue;

                if (a.getExamDate().equals(b.getExamDate())
                        && a.getExamRoom().trim().equalsIgnoreCase(b.getExamRoom().trim())
                        && windowsOverlap(a, b)) {
                    roomConflictedCourseIds.add(a.getId());
                    roomConflictedCourseIds.add(b.getId());
                    roomConflicts.add(new ExamRoomConflictDto(
                            a.getExamRoom().trim(),
                            a.getExamDate(),
                            a.getId(),
                            a.getCourseCode(),
                            a.getTitle(),
                            a.getExamStartTime(),
                            a.getExamEndTime(),
                            b.getId(),
                            b.getCourseCode(),
                            b.getTitle(),
                            b.getExamStartTime(),
                            b.getExamEndTime()
                    ));
                }
            }
        }

        // 2. Detect Student Exam Time Collisions & Cache Enrolled Headcounts
        Map<Long, User> studentsById = new LinkedHashMap<>();
        Map<Long, List<Course>> studentCourses = new LinkedHashMap<>();
        Map<Long, Integer> enrolledCountByCourseId = new LinkedHashMap<>();

        for (Course course : scheduledCourses) {
            List<Enrollment> enrolled = enrollmentRepository
                    .findByCourseIdAndStatusOrderByEnrollmentDateAsc(course.getId(), "ENROLLED");
            enrolledCountByCourseId.put(course.getId(), enrolled.size());

            for (Enrollment enr : enrolled) {
                User student = enr.getUser();
                studentsById.putIfAbsent(student.getId(), student);
                studentCourses.computeIfAbsent(student.getId(), k -> new ArrayList<>()).add(course);
            }
        }

        List<StudentExamConflictDto> studentConflicts = new ArrayList<>();
        for (Map.Entry<Long, List<Course>> entry : studentCourses.entrySet()) {
            List<Course> list = entry.getValue();
            if (list.size() < 2) continue;

            User student = studentsById.get(entry.getKey());
            String displayName = formatUserName(student);

            for (int i = 0; i < list.size(); i++) {
                Course a = list.get(i);
                for (int j = i + 1; j < list.size(); j++) {
                    Course b = list.get(j);
                    if (a.getExamDate().equals(b.getExamDate()) && windowsOverlap(a, b)) {
                        studentConflicts.add(new StudentExamConflictDto(
                                student.getId(),
                                displayName,
                                student.getEmail(),
                                a.getExamDate(),
                                a.getId(),
                                a.getCourseCode(),
                                a.getTitle(),
                                a.getExamStartTime(),
                                a.getExamEndTime(),
                                a.getExamRoom(),
                                b.getId(),
                                b.getCourseCode(),
                                b.getTitle(),
                                b.getExamStartTime(),
                                b.getExamEndTime(),
                                b.getExamRoom()
                        ));
                    }
                }
            }
        }

        studentConflicts.sort(Comparator
                .comparing(StudentExamConflictDto::examDate)
                .thenComparing(StudentExamConflictDto::studentEmail, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(StudentExamConflictDto::courseACode, String.CASE_INSENSITIVE_ORDER));

        // 3. Build Date-by-Hall Occupancy Matrix
        List<ExamRoomOccupancyDto> roomOccupancies = buildRoomOccupancyMatrix(
                scheduledCourses,
                enrolledCountByCourseId,
                roomConflictedCourseIds
        );

        return new ExamConflictMatrixDto(
                termId,
                scheduledCourses.size(),
                studentConflicts.size(),
                roomConflicts.size(),
                studentConflicts,
                roomConflicts,
                roomOccupancies
        );
    }

    @Transactional
    public String exportMasterExamTimetableCsv(Long termId) {
        List<Course> courses = (termId != null)
                ? courseRepository.findByTermId(termId)
                : courseRepository.findAll();

        List<Course> sortedCourses = courses.stream()
                .sorted(Comparator
                        .comparing(this::isExamScheduled).reversed()
                        .thenComparing(Course::getExamDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Course::getExamStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Course::getCourseCode, String.CASE_INSENSITIVE_ORDER))
                .toList();

        StringBuilder csv = new StringBuilder();
        csv.append("courseCode,courseTitle,credits,termCode,termName,instructorName,instructorEmail,examDate,examStartTime,examEndTime,examRoom,enrolledCount,maxCapacity,status\n");

        int scheduledCount = 0;
        for (Course course : sortedCourses) {
            boolean scheduled = isExamScheduled(course);
            if (scheduled) scheduledCount++;

            int enrolledCount = enrollmentRepository
                    .findByCourseIdAndStatusOrderByEnrollmentDateAsc(course.getId(), "ENROLLED")
                    .size();
          //  int maxCapacity = course.getMaxCapacity() != null ? course.getMaxCapacity() : 30;
          int maxCapacity = course.getMaxCapacity() > 0 ? course.getMaxCapacity() : 30;
            AcademicTerm term = course.getTerm();
            User instructor = course.getInstructor();

            csv.append(escapeCsv(course.getCourseCode())).append(',')
                    .append(escapeCsv(course.getTitle())).append(',')
                    .append(course.getCredits()).append(',')
                    .append(escapeCsv(term != null ? term.getCode() : "")).append(',')
                    .append(escapeCsv(term != null ? term.getName() : "")).append(',')
                    .append(escapeCsv(instructor != null ? formatUserName(instructor) : "TBA")).append(',')
                    .append(escapeCsv(instructor != null ? instructor.getEmail() : "")).append(',')
                    .append(escapeCsv(scheduled ? course.getExamDate().toString() : "")).append(',')
                    .append(escapeCsv(scheduled ? course.getExamStartTime().format(TIME_HM) : "")).append(',')
                    .append(escapeCsv(scheduled ? course.getExamEndTime().format(TIME_HM) : "")).append(',')
                    .append(escapeCsv(scheduled && course.getExamRoom() != null ? course.getExamRoom() : "")).append(',')
                    .append(enrolledCount).append(',')
                    .append(maxCapacity).append(',')
                    .append(scheduled ? "SCHEDULED" : "UNSCHEDULED")
                    .append('\n');
        }

        auditLogService.log(
                "EXAM_TIMETABLE_EXPORTED",
                "Course",
                "Exported master final exam timetable CSV (" + sortedCourses.size() + " course(s), "
                        + scheduledCount + " scheduled)"
                        + (termId != null ? " for term ID " + termId : " across all terms")
        );

        return csv.toString();
    }

    @Transactional(readOnly = true)
    public StudentExamAdmissionSlipDto getStudentExamSchedule(String studentEmail, Long termId) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student not found."));

        boolean hasActiveHold = hasStudentActiveHold(student.getId());

        List<Course> enrolledCourses = enrollmentRepository.findByUserId(student.getId()).stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                .map(Enrollment::getCourse)
                .filter(c -> termId == null || (c.getTerm() != null && termId.equals(c.getTerm().getId())))
                .toList();

        List<Course> scheduled = enrolledCourses.stream()
                .filter(this::isExamScheduled)
                .toList();

        int conflictPairs = 0;
        for (int i = 0; i < scheduled.size(); i++) {
            for (int j = i + 1; j < scheduled.size(); j++) {
                if (scheduled.get(i).getExamDate().equals(scheduled.get(j).getExamDate())
                        && windowsOverlap(scheduled.get(i), scheduled.get(j))) {
                    conflictPairs++;
                }
            }
        }

        List<StudentExamSlotDto> slots = enrolledCourses.stream()
                .map(course -> {
                    boolean isSched = isExamScheduled(course);
                    boolean slotConflict = isSched && scheduled.stream().anyMatch(other ->
                            !other.getId().equals(course.getId())
                                    && other.getExamDate().equals(course.getExamDate())
                                    && windowsOverlap(course, other)
                    );

                    AcademicTerm t = course.getTerm();
                    User inst = course.getInstructor();
                    String instName = inst != null ? formatUserName(inst) : "TBA";

                    return new StudentExamSlotDto(
                            course.getId(),
                            course.getCourseCode(),
                            course.getTitle(),
                            course.getCredits(),
                            t != null ? t.getCode() : null,
                            t != null ? t.getName() : null,
                            instName,
                            course.getExamDate(),
                            course.getExamStartTime(),
                            course.getExamEndTime(),
                            course.getExamRoom(),
                            isSched,
                            slotConflict
                    );
                })
                .sorted(Comparator
                        .comparing(StudentExamSlotDto::scheduled).reversed()
                        .thenComparing(StudentExamSlotDto::examDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(StudentExamSlotDto::examStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(StudentExamSlotDto::courseCode, String.CASE_INSENSITIVE_ORDER))
                .toList();

        String termLabel = "All Enrolled Semesters";
        if (termId != null) {
            termLabel = academicTermRepository.findById(termId)
                    .map(t -> t.getName() + " (" + t.getCode() + ")")
                    .orElse("Selected Semester");
        }

        return new StudentExamAdmissionSlipDto(
                student.getId(),
                formatUserName(student),
                student.getEmail(),
                termLabel,
                hasActiveHold,
                enrolledCourses.size(),
                scheduled.size(),
                conflictPairs,
                LocalDateTime.now(),
                slots
        );
    }

    @Transactional(readOnly = true)
    public List<InstructorExamProctorSheetDto> getInstructorExamSchedule(String instructorEmail) {
        return courseRepository.findByInstructorEmail(instructorEmail).stream()
                .map(course -> buildProctorSheetDto(course, false))
                .sorted(Comparator
                        .comparing(InstructorExamProctorSheetDto::scheduled).reversed()
                        .thenComparing(InstructorExamProctorSheetDto::examDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(InstructorExamProctorSheetDto::examStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(InstructorExamProctorSheetDto::courseCode, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional
    public InstructorExamProctorSheetDto getProctorSignInSheet(
            Long courseId,
            String callerEmail,
            boolean hasFullAccess) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found."));

        if (!hasFullAccess) {
            boolean isAssignedInstructor = course.getInstructor() != null
                    && course.getInstructor().getEmail() != null
                    && course.getInstructor().getEmail().equalsIgnoreCase(callerEmail);
            if (!isAssignedInstructor) {
                throw new RuntimeException(
                        "Access denied: You are not the assigned instructor for " + course.getCourseCode() + "."
                );
            }
        }

        InstructorExamProctorSheetDto sheet = buildProctorSheetDto(course, true);

        auditLogService.log(
                "PROCTOR_SHEET_GENERATED",
                "Course",
                "Generated exam proctor sign-in sheet for " + course.getCourseCode()
                        + " (" + sheet.enrolledCount() + " student(s)) by " + callerEmail
        );

        return sheet;
    }

    private List<ExamRoomOccupancyDto> buildRoomOccupancyMatrix(
            List<Course> scheduledCourses,
            Map<Long, Integer> enrolledCountByCourseId,
            Set<Long> roomConflictedCourseIds) {
        Map<String, List<Course>> grouped = new LinkedHashMap<>();

        for (Course course : scheduledCourses) {
            String roomLabel = (course.getExamRoom() == null || course.getExamRoom().isBlank())
                    ? "Unassigned (TBA)"
                    : course.getExamRoom().trim();
            String key = course.getExamDate() + "|"
                    + roomLabel.toLowerCase(Locale.ROOT) + "|"
                    + course.getExamStartTime() + "|"
                    + course.getExamEndTime();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(course);
        }

        List<ExamRoomOccupancyDto> result = new ArrayList<>();
        for (List<Course> bucket : grouped.values()) {
            Course first = bucket.get(0);
            String roomDisplay = (first.getExamRoom() == null || first.getExamRoom().isBlank())
                    ? "Unassigned (TBA)"
                    : first.getExamRoom().trim();

            List<String> codes = bucket.stream().map(Course::getCourseCode).toList();
            List<String> titles = bucket.stream().map(Course::getTitle).toList();
            int enrolledCandidates = bucket.stream()
                    .mapToInt(c -> enrolledCountByCourseId.getOrDefault(c.getId(), 0))
                    .sum();
           int totalCapacity = bucket.stream()
        .mapToInt(c -> c.getMaxCapacity() > 0 ? c.getMaxCapacity() : 30)
        .sum();
            int pct = totalCapacity > 0
                    ? Math.min(100, Math.round((enrolledCandidates * 100.0f) / totalCapacity))
                    : 0;
            boolean hasConflict = bucket.stream().anyMatch(c -> roomConflictedCourseIds.contains(c.getId()));

            result.add(new ExamRoomOccupancyDto(
                    first.getExamDate(),
                    roomDisplay,
                    first.getExamStartTime(),
                    first.getExamEndTime(),
                    bucket.size(),
                    codes,
                    titles,
                    enrolledCandidates,
                    totalCapacity,
                    pct,
                    hasConflict
            ));
        }

        result.sort(Comparator
                .comparing(ExamRoomOccupancyDto::examDate)
                .thenComparing(ExamRoomOccupancyDto::examRoom, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(ExamRoomOccupancyDto::examStartTime));

        return result;
    }

    private InstructorExamProctorSheetDto buildProctorSheetDto(Course course, boolean includeStudentList) {
        List<Enrollment> enrolled = enrollmentRepository
                .findByCourseIdAndStatusOrderByEnrollmentDateAsc(course.getId(), "ENROLLED");

        List<ProctorRosterEntryDto> entries = enrolled.stream()
                .map(enr -> {
                    User student = enr.getUser();
                    boolean holdActive = hasStudentActiveHold(student.getId());
                    return new ProctorRosterEntryDto(
                            enr.getId(),
                            student.getId(),
                            formatUserName(student),
                            student.getEmail(),
                            holdActive,
                            enr.getEnrollmentDate()
                    );
                })
                .sorted(Comparator
                        .comparing(ProctorRosterEntryDto::studentName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ProctorRosterEntryDto::studentEmail, String.CASE_INSENSITIVE_ORDER))
                .toList();

        int holdCount = (int) entries.stream().filter(ProctorRosterEntryDto::hasActiveHold).count();
        int clearedCount = entries.size() - holdCount;

        AcademicTerm term = course.getTerm();
        User instructor = course.getInstructor();

        return new InstructorExamProctorSheetDto(
                course.getId(),
                course.getCourseCode(),
                course.getTitle(),
                course.getCredits(),
                term != null ? term.getCode() : null,
                term != null ? term.getName() : null,
                instructor != null ? formatUserName(instructor) : "TBA",
                instructor != null ? instructor.getEmail() : null,
                course.getExamDate(),
                course.getExamStartTime(),
                course.getExamEndTime(),
                course.getExamRoom(),
                isExamScheduled(course),
                entries.size(),
                clearedCount,
                holdCount,
                LocalDateTime.now(),
                includeStudentList ? entries : List.of()
        );
    }

    private boolean hasStudentActiveHold(Long studentId) {
        try {
            requiresNewReadOnlyTx.executeWithoutResult(status ->
                    academicHoldService.assertNoActiveHolds(studentId)
            );
            return false;
        } catch (RuntimeException ex) {
            return true;
        }
    }

    private String formatUserName(User user) {
        if (user == null) return "TBA";
        return (user.getFullName() != null && !user.getFullName().isBlank())
                ? user.getFullName()
                : user.getEmail();
    }

    private boolean isExamScheduled(Course c) {
        return c.getExamDate() != null
                && c.getExamStartTime() != null
                && c.getExamEndTime() != null;
    }

    private boolean windowsOverlap(Course a, Course b) {
        return a.getExamStartTime().isBefore(b.getExamEndTime())
                && b.getExamStartTime().isBefore(a.getExamEndTime());
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuotes = value.contains(",")
                || value.contains("\"")
                || value.contains("\n")
                || value.contains("\r");
        String escaped = value.replace("\"", "\"\"");
        return needsQuotes ? "\"" + escaped + "\"" : escaped;
    }
}