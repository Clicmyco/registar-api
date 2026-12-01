package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.StudentAssessmentScore;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StudentAssessmentScoreRepository extends JpaRepository<StudentAssessmentScore, Long> {

    List<StudentAssessmentScore> findByComponentCourseId(Long courseId);

    List<StudentAssessmentScore> findByEnrollmentId(Long enrollmentId);

    Optional<StudentAssessmentScore> findByComponentIdAndEnrollmentId(Long componentId, Long enrollmentId);

    void deleteByComponentId(Long componentId);
}