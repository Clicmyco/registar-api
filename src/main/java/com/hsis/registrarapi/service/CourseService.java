package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CourseDto;
import com.hsis.registrarapi.dto.CourseResponseDto;
import com.hsis.registrarapi.dto.SectionUpdateResponseDto;
import com.hsis.registrarapi.dto.UpdateCourseSectionRequestDto;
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
import com.hsis.registrarapi.dto.UpdateExamScheduleRequestDto;


import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class CourseService {

    private final AuditLogService auditLogService;
    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final AcademicTermRepository academicTermRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    public CourseService(
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            AuditLogService auditLogService,
            AcademicTermRepository academicTermRepository,
            UserRepository userRepository,
            NotificationService notificationService) {
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.auditLogService = auditLogService;
        this.academicTermRepository = academicTermRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
    }

    @Transactional
    public Course createCourse(CourseDto courseData) {
        Optional<Course> existingCourse = courseRepository.findByCourseCode(courseData.getCourseCode());
        if (existingCourse.isPresent()) {
            throw new RuntimeException("A course with this code already exists!");
        }

        if (courseData.getStartTime() != null && courseData.getEndTime() != null
                && !courseData.getStartTime().isBefore(courseData.getEndTime())) {
            throw new RuntimeException("Course end time must be after start time.");
        }

        Course newCourse = new Course();
        newCourse.setCourseCode(courseData.getCourseCode());
        newCourse.setTitle(courseData.getTitle());
        newCourse.setCredits(courseData.getCredits());
        newCourse.setMaxCapacity(courseData.getMaxCapacity());
        newCourse.setTargetBatch(courseData.getTargetBatch());
        String resolvedLevel = courseData.getDegreeLevel();
      String resolvedDept = courseData.getDepartmentCode();
      if ((resolvedDept == null || resolvedDept.isBlank()) && newCourse.getTargetBatch() != null) {
          String[] parts = newCourse.getTargetBatch().split("-");
          if (parts.length >= 2 && (parts[0].equals("UG") || parts[0].equals("PG"))) {
              resolvedLevel = parts[0];
              if (!parts[1].equals("ALL")) {
                  resolvedDept = parts[1];
              }
          }
      }
      newCourse.setDegreeLevel(resolvedLevel);
      newCourse.setDepartmentCode(resolvedDept);

        if (courseData.getMeetingDays() != null && !courseData.getMeetingDays().isBlank()) {
            newCourse.setMeetingDays(courseData.getMeetingDays().trim().toUpperCase());
        }
        newCourse.setStartTime(courseData.getStartTime());
        newCourse.setEndTime(courseData.getEndTime());
        if (courseData.getRoom() != null && !courseData.getRoom().isBlank()) {
            newCourse.setRoom(courseData.getRoom().trim());
        }

        if (courseData.getPrerequisiteCourseId() != null) {
            Course prereq = courseRepository.findById(courseData.getPrerequisiteCourseId())
                    .orElseThrow(() -> new RuntimeException("Prerequisite course not found."));
            newCourse.setPrerequisite(prereq);
        }

        AcademicTerm term = (courseData.getTermId() != null)
                ? academicTermRepository.findById(courseData.getTermId())
                        .orElseThrow(() -> new RuntimeException("Academic term not found."))
                : academicTermRepository.findByActiveTrue().orElse(null);
        newCourse.setTerm(term);

        if (courseData.getInstructorId() != null) {
            User instructor = userRepository.findById(courseData.getInstructorId())
                    .orElseThrow(() -> new RuntimeException("Assigned instructor not found."));
            newCourse.setInstructor(instructor);
        }

        Course saved = courseRepository.save(newCourse);

        String termNote = term != null ? " [" + term.getCode() + "]" : "";
        auditLogService.log(
                "COURSE_CREATED",
                "Course",
                "Created course " + saved.getCourseCode() + " (" + saved.getTitle() + ")" + termNote
        );

        return saved;
    }

    @Transactional
    public SectionUpdateResponseDto updateSectionAndPromoteWaitlist(
            Long courseId,
            UpdateCourseSectionRequestDto dto,
            String staffEmail) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found."));

        if (dto.startTime() != null && dto.endTime() != null
                && !dto.startTime().isBefore(dto.endTime())) {
            throw new RuntimeException("Course end time must be after start time.");
        }

        int newCapacity = dto.maxCapacity();
        long activeEnrolled = enrollmentRepository.countByCourseIdAndStatus(courseId, "ENROLLED");
        long pendingApproval = enrollmentRepository.countByCourseIdAndStatus(courseId, "PENDING_APPROVAL");
        long committedSeats = activeEnrolled + pendingApproval;

        if (newCapacity < committedSeats) {
            throw new RuntimeException(
                    "Cannot reduce capacity to " + newCapacity + ": "
                            + activeEnrolled + " enrolled and " + pendingApproval
                            + " pending approval currently occupy " + committedSeats + " seat(s)."
            );
        }

        int previousCapacity = course.getMaxCapacity();
        course.setMaxCapacity(newCapacity);
        course.setMeetingDays(
                dto.meetingDays() != null && !dto.meetingDays().isBlank()
                        ? dto.meetingDays().trim().toUpperCase()
                        : null
        );
        course.setStartTime(dto.startTime());
        course.setEndTime(dto.endTime());
        course.setRoom(
                dto.room() != null && !dto.room().isBlank()
                        ? dto.room().trim()
                        : null
        );
        course.setTargetBatch(dto.targetBatch());

        Course saved = courseRepository.save(course);

        int openHeadroom = (int) Math.max(0, newCapacity - committedSeats);
        List<String> promotedEmails = new ArrayList<>();

        if (openHeadroom > 0) {
            List<Enrollment> waitlistQueue = enrollmentRepository
                    .findByCourseIdAndStatusOrderByEnrollmentDateAsc(courseId, "WAITLISTED");

            int promoteCount = Math.min(openHeadroom, waitlistQueue.size());
            LocalDateTime now = LocalDateTime.now();

            for (int i = 0; i < promoteCount; i++) {
                Enrollment candidate = waitlistQueue.get(i);
                candidate.setStatus("PENDING_APPROVAL");
                candidate.setEnrollmentDate(now);
                candidate.setAdvisorNote("Auto-promoted from waitlist upon section capacity expansion");
                enrollmentRepository.save(candidate);

                String studentEmail = candidate.getUser().getEmail();
                promotedEmails.add(studentEmail);

                auditLogService.log(
                        "WAITLIST_PROMOTED",
                        "Enrollment",
                        "Auto-promoted " + studentEmail + " from waitlist to PENDING_APPROVAL for "
                                + saved.getCourseCode() + " (capacity " + previousCapacity + " -> " + newCapacity + ")"
                );

                notificationService.createNotification(
                        candidate.getUser(),
                        "Waitlist Seat Opened: " + saved.getCourseCode(),
                        "Additional seats opened in " + saved.getCourseCode() + " (" + saved.getTitle()
                                + "). Your enrollment has been promoted from the waitlist to Pending Advisor Approval.",
                        "WAITLIST_PROMOTED"
                );
            }
        }

        auditLogService.log(
                "COURSE_SECTION_UPDATED",
                "Course",
                "Updated section " + saved.getCourseCode() + " (capacity: "
                        + previousCapacity + " -> " + newCapacity
                        + ", auto-promoted: " + promotedEmails.size() + ") by " + staffEmail
        );

        String summaryMessage = promotedEmails.isEmpty()
                ? "Updated section " + saved.getCourseCode() + " (capacity: " + newCapacity + ")."
                : "Updated section " + saved.getCourseCode() + " (capacity: " + newCapacity
                        + ") and auto-promoted " + promotedEmails.size() + " waitlisted student(s) in FIFO order.";

        return new SectionUpdateResponseDto(
                mapToResponseDto(saved),
                previousCapacity,
                newCapacity,
                promotedEmails.size(),
                promotedEmails,
                summaryMessage
        );
    }

    @Transactional(readOnly = true)
    public List<CourseResponseDto> getAllCourses(Long termId) {
        List<Course> courses = (termId != null)
                ? courseRepository.findByTermId(termId)
                : courseRepository.findAll();

        return courses.stream()
                .map(this::mapToResponseDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<CourseResponseDto> getCoursesByInstructor(String email) {
        return courseRepository.findByInstructorEmail(email).stream()
                .map(this::mapToResponseDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public CourseResponseDto assignInstructor(Long courseId, Long instructorId) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found."));

        if (instructorId == null) {
            course.setInstructor(null);
            Course saved = courseRepository.save(course);
            auditLogService.log(
                    "INSTRUCTOR_UNASSIGNED",
                    "Course",
                    "Removed instructor from " + saved.getCourseCode()
            );
            return mapToResponseDto(saved);
        }

        User instructor = userRepository.findById(instructorId)
                .orElseThrow(() -> new RuntimeException("Instructor user not found."));
        course.setInstructor(instructor);
        Course saved = courseRepository.save(course);

        auditLogService.log(
                "INSTRUCTOR_ASSIGNED",
                "Course",
                "Assigned " + instructor.getEmail() + " to teach " + saved.getCourseCode()
        );
        return mapToResponseDto(saved);
    }

    @Transactional
    public int sendSectionAnnouncement(
            Long courseId,
            String subject,
            String message,
            String senderEmail,
            boolean isAdminOrRegistrar) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new RuntimeException("Course not found."));

        boolean isAssignedInstructor = course.getInstructor() != null
                && course.getInstructor().getEmail() != null
                && course.getInstructor().getEmail().equalsIgnoreCase(senderEmail);

        if (!isAdminOrRegistrar && !isAssignedInstructor) {
            throw new RuntimeException(
                    "Access denied: You are not the assigned instructor for " + course.getCourseCode() + "."
            );
        }

        List<Enrollment> enrolledStudents = enrollmentRepository
                .findByCourseIdAndStatusOrderByEnrollmentDateAsc(courseId, "ENROLLED");

        if (enrolledStudents.isEmpty()) {
            throw new RuntimeException(
                    "No actively enrolled students in " + course.getCourseCode() + " to notify."
            );
        }

        String cleanSubject = subject.trim();
        String cleanMessage = message.trim();
        String notificationTitle = "[" + course.getCourseCode() + "] " + cleanSubject;

        for (Enrollment enrollment : enrolledStudents) {
            notificationService.createNotification(
                    enrollment.getUser(),
                    notificationTitle,
                    cleanMessage,
                    "ANNOUNCEMENT"
            );
        }

        auditLogService.log(
                "SECTION_ANNOUNCEMENT_SENT",
                "Course",
                "Sent announcement \"" + cleanSubject + "\" to " + enrolledStudents.size()
                        + " enrolled student(s) in " + course.getCourseCode()
        );

        return enrolledStudents.size();
    }

  private CourseResponseDto mapToResponseDto(Course course) {
      AcademicTerm term = course.getTerm();
      User instructor = course.getInstructor();
      String level = course.getDegreeLevel();
      String dept = course.getDepartmentCode();
      if ((dept == null || dept.isBlank()) && course.getTargetBatch() != null) {
          String[] parts = course.getTargetBatch().split("-");
          if (parts.length >= 2 && (parts[0].equals("UG") || parts[0].equals("PG"))) {
              if (level == null || level.isBlank()) level = parts[0];
              if (!parts[1].equals("ALL")) dept = parts[1];
          }
      }
      return new CourseResponseDto(
              course.getId(),
              course.getCourseCode(),
              course.getTitle(),
              course.getCredits(),
              course.getMaxCapacity(),
              enrollmentRepository.countByCourseIdAndStatus(course.getId(), "ENROLLED"),
              course.getPrerequisite() != null ? course.getPrerequisite().getCourseCode() : null,
              term != null ? term.getId() : null,
              term != null ? term.getCode() : null,
              term != null ? term.getName() : null,
              course.getMeetingDays(),
              course.getStartTime(),
              course.getEndTime(),
              course.getRoom(),
              enrollmentRepository.countByCourseIdAndStatus(course.getId(), "WAITLISTED"),
              instructor != null ? instructor.getId() : null,
              instructor != null ? instructor.getFullName() : null,
              instructor != null ? instructor.getEmail() : null,
              course.getExamDate(),
              course.getExamStartTime(),
              course.getExamEndTime(),
              course.getExamRoom(),
              course.getTargetBatch(),
              level,
              dept
      );
  }

    @Transactional
public CourseResponseDto updateExamSchedule(
        Long courseId,
        UpdateExamScheduleRequestDto dto,
        String staffEmail) {
    Course course = courseRepository.findById(courseId)
            .orElseThrow(() -> new RuntimeException("Course not found."));

    boolean isClearing = dto.examDate() == null
            && dto.examStartTime() == null
            && dto.examEndTime() == null
            && (dto.examRoom() == null || dto.examRoom().isBlank());

    if (isClearing) {
        course.setExamDate(null);
        course.setExamStartTime(null);
        course.setExamEndTime(null);
        course.setExamRoom(null);
        Course saved = courseRepository.save(course);

        auditLogService.log(
                "EXAM_SCHEDULE_UPDATED",
                "Course",
                "Cleared final exam schedule for " + saved.getCourseCode() + " by " + staffEmail
        );
        return mapToResponseDto(saved);
    }

    if (dto.examDate() == null || dto.examStartTime() == null || dto.examEndTime() == null) {
        throw new RuntimeException("Exam date, start time, and end time are all required.");
    }

    if (!dto.examStartTime().isBefore(dto.examEndTime())) {
        throw new RuntimeException("Exam end time must be after exam start time.");
    }

    String cleanRoom = (dto.examRoom() != null && !dto.examRoom().isBlank())
            ? dto.examRoom().trim()
            : null;

    course.setExamDate(dto.examDate());
    course.setExamStartTime(dto.examStartTime());
    course.setExamEndTime(dto.examEndTime());
    course.setExamRoom(cleanRoom);

    Course saved = courseRepository.save(course);

    auditLogService.log(
            "EXAM_SCHEDULE_UPDATED",
            "Course",
            "Scheduled final exam for " + saved.getCourseCode() + " on " + dto.examDate()
                    + " (" + dto.examStartTime() + "-" + dto.examEndTime()
                    + (cleanRoom != null ? ", " + cleanRoom : "") + ") by " + staffEmail
    );

    return mapToResponseDto(saved);
}
}