package com.squirrel.tickting.domain.seller.service;

import com.squirrel.tickting.domain.audit.service.AuditLogCommand;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.domain.audit.type.ActorType;
import com.squirrel.tickting.domain.seller.infra.entity.SellerBusiness;
import com.squirrel.tickting.domain.seller.infra.entity.SellerMember;
import com.squirrel.tickting.domain.seller.infra.repository.SellerBusinessRepository;
import com.squirrel.tickting.domain.seller.infra.repository.SellerMemberRepository;
import com.squirrel.tickting.domain.seller.type.SellerBusinessSearchStatus;
import com.squirrel.tickting.domain.seller.type.SellerBusinessStatus;
import com.squirrel.tickting.domain.seller.type.SellerRole;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.SellerExceptionCode;
import com.squirrel.tickting.global.util.LikeUtil;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 판매자 사업체. 승인·반려는 감사 로그를 같은 트랜잭션에 남겨서, 로그 없이 승인만 남는 일이 없다. */
@Service
@RequiredArgsConstructor
public class SellerBusinessService {

	private final SellerBusinessRepository sellerBusinessRepository;
	private final SellerMemberRepository sellerMemberRepository;
	private final AuditLogService auditLogService;

	/**
	 * 사업체 검색. 검색어가 비어 있으면 상태 조건만 적용한다.
	 * 검색어는 LikeUtil 로 LIKE 패턴으로 바꿔서 넘긴다. (%, _ 를 글자 그대로 찾고, 비면 전체가 일치하는 패턴이 된다)
	 */
	@Transactional(readOnly = true)
	public Page<SellerBusiness> search(SellerBusinessSearchStatus status, String keyword, Pageable pageable) {
		return sellerBusinessRepository.search(status.toStatuses(), LikeUtil.containsPattern(keyword), pageable);
	}

	/** 사업체 상세. 신청과 동시에 만들어진 대표 계정을 같이 돌려준다. */
	@Transactional(readOnly = true)
	public SellerBusinessDetail getDetail(Long businessId) {
		SellerBusiness business = getBusiness(businessId);
		// 가입이 사업체와 대표를 한 트랜잭션으로 만들기 때문에 대표가 없을 수는 없지만, 없어도 상세는 볼 수 있게 null 을 허용한다.
		SellerMember owner = sellerMemberRepository.findByBusinessIdAndRole(businessId, SellerRole.OWNER)
			.orElse(null);
		return new SellerBusinessDetail(business, owner);
	}

	/**
	 * 사업체 하나. 없으면 비어서 돌아온다. (예외를 던지지 않는다)
	 * 예매자 공연 상세의 판매자 정보처럼, 사업체 행이 없어도(논리 FK) 화면 전체가 실패하면 안 되는 곳에서 쓴다.
	 */
	@Transactional(readOnly = true)
	public Optional<SellerBusiness> findBusiness(Long businessId) {
		return sellerBusinessRepository.findById(businessId);
	}

	/**
	 * 사업체 승인. 승인 대기(PENDING)만 승인할 수 있다.
	 * 행을 잠그지 않는다. 관리자가 몇 명 안 되고 같은 사업체를 같은 순간에 처리할 일이 드물어서다.
	 * (같은 순간에 승인과 반려가 겹치면 나중에 저장한 쪽이 남을 수 있다. 순서대로 처리되는 경우는 아래 상태 확인이 막는다)
	 */
	@Transactional
	public SellerBusiness approve(Long adminId, Long businessId) {
		SellerBusiness business = getPendingBusiness(businessId);
		business.approve(adminId);
		saveHistory(adminId, businessId, "APPROVE", Map.of("status", SellerBusinessStatus.PENDING),
			Map.of("status", business.getStatus()));
		return business;
	}

	/**
	 * 사업체 반려. 승인과 같이 승인 대기(PENDING)만 반려할 수 있고, 이미 승인한 사업체는 반려로 되돌리지 않는다.
	 * 반려된 사업체는 같은 사업자번호로 다시 신청할 수 없다. (가입의 사업자번호 중복 검사가 상태와 상관없이 막는다)
	 * 사유의 앞뒤 공백은 잘라서 저장한다.
	 */
	@Transactional
	public SellerBusiness reject(Long adminId, Long businessId, String reason) {
		SellerBusiness business = getPendingBusiness(businessId);
		business.reject(adminId, reason.strip());
		// 로그에는 저장된(공백을 자른) 반려 사유를 남긴다
		saveHistory(adminId, businessId, "REJECT", Map.of("status", SellerBusinessStatus.PENDING),
			Map.of("status", business.getStatus(), "rejectReason", business.getRejectReason()));
		return business;
	}

	/** 승인·반려 대상이다. 승인 대기가 아니면 이미 처리된 것이다. */
	private SellerBusiness getPendingBusiness(Long businessId) {
		SellerBusiness business = getBusiness(businessId);
		if (business.getStatus() != SellerBusinessStatus.PENDING) {
			throw new BusinessException(SellerExceptionCode.BUSINESS_ALREADY_REVIEWED);
		}
		return business;
	}

	private SellerBusiness getBusiness(Long businessId) {
		return sellerBusinessRepository.findById(businessId)
			.orElseThrow(() -> new BusinessException(SellerExceptionCode.BUSINESS_NOT_FOUND));
	}

	private void saveHistory(Long adminId, Long businessId, String action, Map<String, Object> before,
		Map<String, Object> after) {
		auditLogService.saveHistory(AuditLogCommand.builder()
			.actorType(ActorType.ADMIN)
			.actorId(adminId)
			.targetType("SELLER_BUSINESS")
			.targetId(businessId)
			.action(action)
			.before(before)
			.after(after)
			.build());
	}
}
