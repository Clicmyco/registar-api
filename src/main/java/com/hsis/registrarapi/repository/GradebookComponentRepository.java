package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.GradebookComponent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GradebookComponentRepository extends JpaRepository<GradebookComponent, Long> {

    List<GradebookComponent> findByCourseIdOrderByDisplayOrderAscIdAsc(Long courseId);
}