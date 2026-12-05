package com.squirrel.tickting.domain.performance.service;

import com.squirrel.tickting.domain.audit.service.AuditLogCommand;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.domain.audit.type.ActorType;
import com.squirrel.tickting.domain.performance.infra.entity.CommonGuide;
import com.squirrel.tickting.domain.performance.infra.repository.CommonGuideRepository;
import com.squirrel.tickting.domain.performance.type.GuideType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 모든 공연에 똑같이 보여주는 공통 안내. 관리자만 바꾼다. 예매자는 공연 상세에서 읽기만 한다. */
@Service
@RequiredArgsConstructor
public class CommonGuideService {

	private static final String TARGET_TYPE = "COMMON_GUIDE";

	private final CommonGuideRepository commonGuideRepository;
	private final AuditLogService auditLogService;

	/** 지금 저장된 안내. 아직 넣지 않은 유형은 목록에 없다. */
	@Transactional(readOnly = true)
	public List<CommonGuide> getGuides() {
		return commonGuideRepository.findAllOrderByType();
	}

	/**
	 * 그 유형의 내용을 통째로 바꾸고 감사 로그를 같은 트랜잭션에 남긴다. 행이 없으면 새로 만든다. (운영 DB 에는 시드가 없어서 관리자가 처음 저장할 때 생긴다)
	 * 바뀌기 전 내용을 잠그고 읽은 뒤 바꾼다. 두 관리자가 동시에 고치면 한 명씩 차례로 바뀌고 나중에 저장한 쪽이 남는다.
	 * 같은 유형을 동시에 처음 만들면 UNIQUE(uq_common_guide_type)가 하나만 남기고 나머지는 409 다.
	 * 로그에는 전후 내용을 통째로 남긴다. 처음 만든 경우 바뀌기 전 값은 비운다.
	 */
	@Transactional
	public CommonGuide update(Long adminId, GuideType type, String content) {
		Optional<CommonGuide> existing = commonGuideRepository.findForUpdate(type);
		String before = existing.map(CommonGuide::getContent).orElse(null);
		CommonGuide guide = existing.orElseGet(() -> CommonGuide.builder().type(type).build());
		guide.update(content.strip(), adminId);
		// 처음 만들 때도 수정 시각이 채워진 값을 돌려주려고 바로 반영한다
		CommonGuide saved = commonGuideRepository.saveAndFlush(guide);
		auditLogService.saveHistory(AuditLogCommand.builder()
			.actorType(ActorType.ADMIN)
			.actorId(adminId)
			.targetType(TARGET_TYPE)
			.targetId(saved.getId())
			.action("UPDATE")
			.before(before == null ? null : Map.of("type", type, "content", before))
			.after(Map.of("type", type, "content", saved.getContent()))
			.build());
		return saved;
	}
}
