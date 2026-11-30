package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.CourseOverridePetition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CourseOverridePetitionRepository extends JpaRepository<CourseOverridePetition, Long> {

    boolean existsByStudentIdAndCourseIdAndPetitionTypeAndStatusIn(
            Long studentId,
            Long courseId,
            String petitionType,
            List<String> statuses
    );

    boolean existsByStudentIdAndCourseIdAndPetitionTypeAndStatus(
            Long studentId,
            Long courseId,
            String petitionType,
            String status
    );

    List<CourseOverridePetition> findByStudentIdAndPetitionTypeAndStatus(
            Long studentId,
            String petitionType,
            String status
    );

    List<CourseOverridePetition> findByStudentIdOrderBySubmittedAtDesc(Long studentId);

    List<CourseOverridePetition> findByStatusOrderBySubmittedAtAsc(String status);

    List<CourseOverridePetition> findAllByOrderBySubmittedAtDesc();
}