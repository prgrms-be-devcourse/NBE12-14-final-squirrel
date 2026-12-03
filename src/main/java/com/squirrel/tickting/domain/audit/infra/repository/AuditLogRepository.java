package com.squirrel.tickting.domain.audit.infra.repository;

import com.squirrel.tickting.domain.audit.infra.entity.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

	/** 같은 시각에 여러 줄이 남을 수 있어서(한 요청에 대상 여러 개) 번호로 한 번 더 정렬해 페이지가 흔들리지 않게 한다. */
	Page<AuditLog> findByBusinessIdOrderByCreatedAtDescIdDesc(Long businessId, Pageable pageable);
}
