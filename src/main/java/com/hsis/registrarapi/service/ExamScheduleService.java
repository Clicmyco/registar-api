package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.ExamConflictMatrixDto;
import com.hsis.registrarapi.dto.ExamRoomConflictDto;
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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ExamScheduleService {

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
        for (int i = 0; i < scheduledCourses.size(); i++) {
            Course a = scheduledCourses.get(i);
            if (a.getExamRoom() == null || a.getExamRoom().isBlank()) continue;

            for (int j = i + 1; j < scheduledCourses.size(); j++) {
                Course b = scheduledCourses.get(j);
                if (b.getExamRoom() == null || b.getExamRoom().isBlank()) continue;

                if (a.getExamDate().equals(b.getExamDate())
                        && a.getExamRoom().trim().equalsIgnoreCase(b.getExamRoom().trim())
                        && windowsOverlap(a, b)) {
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

        // 2. Detect Student Exam Time Collisions across ENROLLED courses
        Map<Long, User> studentsById = new LinkedHashMap<>();
        Map<Long, List<Course>> studentCourses = new LinkedHashMap<>();

        for (Course course : scheduledCourses) {
            List<Enrollment> enrolled = enrollmentRepository
                    .findByCourseIdAndStatusOrderByEnrollmentDateAsc(course.getId(), "ENROLLED");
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

        return new ExamConflictMatrixDto(
                termId,
                scheduledCourses.size(),
                studentConflicts.size(),
                roomConflicts.size(),
                studentConflicts,
                roomConflicts
        );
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
}