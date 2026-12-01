package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findTop100ByOrderByTimestampDesc();
    List<AuditLog> findTop250ByOrderByTimestampDesc();
    List<AuditLog> findTop1000ByOrderByTimestampDesc();
}