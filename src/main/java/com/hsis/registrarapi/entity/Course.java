package com.hsis.registrarapi.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "courses")
public class Course {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String courseCode;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private int credits;

    @Column(name = "max_capacity", columnDefinition = "integer default 30")
    private Integer maxCapacity = 30;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "prerequisite_id")
    private Course prerequisite;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "term_id")
    private AcademicTerm term;

    @Column(name = "meeting_days", length = 30)
    private String meetingDays;

    @Column(name = "start_time")
    private LocalTime startTime;

    @Column(name = "end_time")
    private LocalTime endTime;

    @Column(length = 50)
    private String room;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instructor_id")
    private User instructor;

    @Column(name = "exam_date")
    private LocalDate examDate;

    @Column(name = "exam_start_time")
    private LocalTime examStartTime;

    @Column(name = "exam_end_time")
    private LocalTime examEndTime;

    @Column(name = "exam_room", length = 80)
    private String examRoom;

    @Column(name = "degree_level", length = 10)
    private String degreeLevel; // "UG" or "PG"

    @Column(name = "department_code", length = 20)
    private String departmentCode; // "SE", "CS", "CYS", "IS"

    @Column(name = "target_batch", length = 40)
    private String targetBatch;

    public Course() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public int getMaxCapacity() {
        return maxCapacity != null ? maxCapacity : 30;
    }

    public void setMaxCapacity(Integer maxCapacity) {
        this.maxCapacity = (maxCapacity != null && maxCapacity > 0) ? maxCapacity : 30;
    }

    public String getCourseCode() { return courseCode; }
    public void setCourseCode(String courseCode) { this.courseCode = courseCode; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public int getCredits() { return credits; }
    public void setCredits(int credits) { this.credits = credits; }

    public Course getPrerequisite() { return prerequisite; }
    public void setPrerequisite(Course prerequisite) { this.prerequisite = prerequisite; }

    public AcademicTerm getTerm() { return term; }
    public void setTerm(AcademicTerm term) { this.term = term; }

    public String getMeetingDays() { return meetingDays; }
    public void setMeetingDays(String meetingDays) { this.meetingDays = meetingDays; }

    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }

    public LocalTime getEndTime() { return endTime; }
    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }

    public String getRoom() { return room; }
    public void setRoom(String room) { this.room = room; }

    public User getInstructor() { return instructor; }
    public void setInstructor(User instructor) { this.instructor = instructor; }

    public LocalDate getExamDate() { return examDate; }
    public void setExamDate(LocalDate examDate) { this.examDate = examDate; }

    public LocalTime getExamStartTime() { return examStartTime; }
    public void setExamStartTime(LocalTime examStartTime) { this.examStartTime = examStartTime; }

    public LocalTime getExamEndTime() { return examEndTime; }
    public void setExamEndTime(LocalTime examEndTime) { this.examEndTime = examEndTime; }

    public String getExamRoom() { return examRoom; }
    public void setExamRoom(String examRoom) { this.examRoom = examRoom; }

    public String getDegreeLevel() { return degreeLevel; }
    public void setDegreeLevel(String degreeLevel) {
        this.degreeLevel = (degreeLevel != null && !degreeLevel.isBlank())
                ? degreeLevel.trim().toUpperCase()
                : null;
    }

    public String getDepartmentCode() { return departmentCode; }
    public void setDepartmentCode(String departmentCode) {
        this.departmentCode = (departmentCode != null && !departmentCode.isBlank())
                ? departmentCode.trim().toUpperCase()
                : null;
    }

    public String getTargetBatch() { return targetBatch; }
    public void setTargetBatch(String targetBatch) {
        this.targetBatch = (targetBatch != null && !targetBatch.isBlank())
                ? targetBatch.trim().toUpperCase()
                : null;
    }
}