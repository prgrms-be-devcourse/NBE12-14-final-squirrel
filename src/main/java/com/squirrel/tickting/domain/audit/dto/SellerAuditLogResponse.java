package com.squirrel.tickting.domain.audit.dto;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.squirrel.tickting.domain.audit.infra.entity.AuditLog;
import com.squirrel.tickting.domain.audit.type.ActorType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Builder;

/**
 * 판매자의 내 사업체 변경 이력 응답.
 * 행위자가 판매자·관리자·시스템 중 하나라 이름을 붙이려면 계정 테이블을 종류마다 따로 읽어야 해서, 종류와 번호만 준다.
 */
public class SellerAuditLogResponse {

	private SellerAuditLogResponse() {
	}

	@Builder
	@Schema(name = "SellerAuditLogSummary", description = "변경 이력 한 줄")
	public record Summary(
		Long auditLogId,
		@Schema(description = "행위자 종류. 공연장 사용 중지로 회차가 취소되면 ADMIN 으로 남는다")
		ActorType actorType,
		@Schema(description = "판매자·관리자 계정 번호. 시스템이면 null")
		Long actorId,
		@Schema(description = "대상 종류", example = "SCHEDULE")
		String targetType,
		Long targetId,
		@Schema(description = "행동", example = "POSTPONE")
		String action,
		/* 대상마다 모양이 달라 DB 에 JSON 그대로 저장했다. 문자열로 내리면 프론트가 한 번 더 파싱해야 해서 객체로 끼워 넣는다. */
		@JsonRawValue
		@Schema(description = "바뀌기 전 값(대상마다 모양이 다름). 새로 만든 것이면 null", type = "object")
		String before,
		@JsonRawValue
		@Schema(description = "바뀐 뒤 값(대상마다 모양이 다름). 없으면 null", type = "object")
		String after,
		LocalDateTime createdAt
	) {

		public static Summary from(AuditLog log) {
			return Summary.builder()
				.auditLogId(log.getId())
				.actorType(log.getActorType())
				.actorId(log.getActorId())
				.targetType(log.getTargetType())
				.targetId(log.getTargetId())
				.action(log.getAction())
				.before(log.getBeforeValue())
				.after(log.getAfterValue())
				.createdAt(log.getCreatedAt())
				.build();
		}
	}
}
