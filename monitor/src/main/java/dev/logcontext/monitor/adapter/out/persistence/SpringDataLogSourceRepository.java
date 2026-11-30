package dev.logcontext.monitor.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SpringDataLogSourceRepository extends JpaRepository<LogSourceEntity, UUID> { }
