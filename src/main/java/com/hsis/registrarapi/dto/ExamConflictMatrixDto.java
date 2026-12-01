package com.hsis.registrarapi.dto;

import java.util.List;

public record ExamConflictMatrixDto(
        Long termId,
        int scheduledCoursesCount,
        int studentConflictCount,
        int roomConflictCount,
        List<StudentExamConflictDto> studentConflicts,
        List<ExamRoomConflictDto> roomConflicts,
        List<ExamRoomOccupancyDto> roomOccupancies
) {
    public ExamConflictMatrixDto(
            Long termId,
            int scheduledCoursesCount,
            int studentConflictCount,
            int roomConflictCount,
            List<StudentExamConflictDto> studentConflicts,
            List<ExamRoomConflictDto> roomConflicts) {
        this(
                termId,
                scheduledCoursesCount,
                studentConflictCount,
                roomConflictCount,
                studentConflicts,
                roomConflicts,
                List.of()
        );
    }
}