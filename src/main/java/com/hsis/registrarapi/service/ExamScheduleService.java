package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.ExamConflictMatrixDto;
import com.hsis.registrarapi.dto.ExamRoomConflictDto;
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
import org.springframework.transaction.annotation.Transactional;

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

    public ExamScheduleService(
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            UserRepository userRepository,
            AcademicTermRepository academicTermRepository,
            AcademicHoldService academicHoldService) {
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.academicTermRepository = academicTermRepository;
        this.academicHoldService = academicHoldService;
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
            String displayName = (student.getFullName() != null && !student.getFullName().isBlank())
                    ? student.getFullName()
                    : student.getEmail();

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

        boolean hasActiveHold = false;
        try {
            academicHoldService.assertNoActiveHolds(student.getId());
        } catch (RuntimeException ex) {
            hasActiveHold = true;
        }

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
                    String instName = inst != null
                            ? ((inst.getFullName() != null && !inst.getFullName().isBlank())
                                    ? inst.getFullName()
                                    : inst.getEmail())
                            : "TBA";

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

        String displayName = (student.getFullName() != null && !student.getFullName().isBlank())
                ? student.getFullName()
                : student.getEmail();

        String termLabel = "All Enrolled Semesters";
        if (termId != null) {
            termLabel = academicTermRepository.findById(termId)
                    .map(t -> t.getName() + " (" + t.getCode() + ")")
                    .orElse("Selected Semester");
        }

        return new StudentExamAdmissionSlipDto(
                student.getId(),
                displayName,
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