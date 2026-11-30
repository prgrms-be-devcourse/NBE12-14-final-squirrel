package com.squirrel.tickting.domain.seller.facade;

import com.squirrel.tickting.domain.audit.service.AuditLogCommand;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.domain.audit.type.ActorType;
import com.squirrel.tickting.domain.seller.dto.SellerInvitationRequest;
import com.squirrel.tickting.domain.seller.dto.SellerInvitationResponse;
import com.squirrel.tickting.domain.seller.dto.SellerMemberRequest;
import com.squirrel.tickting.domain.seller.dto.SellerMemberResponse;
import com.squirrel.tickting.domain.seller.service.SellerInvitationService;
import com.squirrel.tickting.domain.seller.service.SellerMemberService;
import com.squirrel.tickting.domain.seller.type.SellerMemberStatus;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 판매자 계정 변경(가입·비활성화·복구·휴대폰)과 감사 로그를 한 트랜잭션으로 묶는다. 로그를 남기지 못하면 변경도 취소된다.
 * 감사 로그는 지울 수 없는 기록이라 이름·이메일은 넣지 않고 휴대폰은 가운데를 가린다.
 */
@Component
@RequiredArgsConstructor
public class SellerMemberFacade {

	private static final String TARGET_MEMBER = "SELLER_MEMBER";

	private final SellerMemberService sellerMemberService;
	private final SellerInvitationService sellerInvitationService;
	private final AuditLogService auditLogService;
	private final TransactionTemplate transactionTemplate;

	/** 초대 링크로 담당자 가입. 로그인 전 요청이라 행위자는 가입한 담당자 계정이다. */
	public SellerInvitationResponse.Accepted accept(SellerInvitationRequest.Accept request) {
		return transactionTemplate.execute(status -> {
			SellerInvitationService.Joined joined = sellerInvitationService.accept(request);
			Long memberId = joined.accepted().memberId();
			boolean reactivated = joined.accepted().reactivated();
			Map<String, Object> after = new LinkedHashMap<>();
			after.put("status", SellerMemberStatus.ACTIVE);
			after.put("phone", mask(request.phone()));
			saveHistory(joined.businessId(), memberId, memberId, reactivated ? "REACTIVATE" : "CREATE",
				reactivated ? Map.of("status", SellerMemberStatus.INACTIVE, "phone", mask(joined.previousPhone())) : null,
				after);
			return joined.accepted();
		});
	}

	public SellerMemberResponse.Member deactivate(Long businessId, Long actorId, Long memberId) {
		return transactionTemplate.execute(status -> {
			SellerMemberResponse.Member member = sellerMemberService.deactivate(businessId, memberId);
			saveHistory(businessId, actorId, memberId, "DEACTIVATE", Map.of("status", SellerMemberStatus.ACTIVE),
				Map.of("status", SellerMemberStatus.INACTIVE));
			return member;
		});
	}

	public SellerMemberResponse.Member reactivate(Long businessId, Long actorId, Long memberId) {
		return transactionTemplate.execute(status -> {
			SellerMemberResponse.Member member = sellerMemberService.reactivate(businessId, memberId);
			saveHistory(businessId, actorId, memberId, "REACTIVATE", Map.of("status", SellerMemberStatus.INACTIVE),
				Map.of("status", SellerMemberStatus.ACTIVE));
			return member;
		});
	}

	/** 같은 번호로 보낸 요청은 바뀐 것이 없어 남기지 않는다. */
	public SellerMemberResponse.Member changePhone(Long businessId, Long actorId, Long memberId,
		SellerMemberRequest.UpdatePhone request) {
		return transactionTemplate.execute(status -> {
			SellerMemberService.PhoneChange change = sellerMemberService.changePhone(businessId, memberId, request);
			if (!change.previousPhone().equals(request.phone())) {
				saveHistory(businessId, actorId, memberId, "UPDATE", Map.of("phone", mask(change.previousPhone())),
					Map.of("phone", mask(request.phone())));
			}
			return change.member();
		});
	}

	private void saveHistory(Long businessId, Long actorId, Long memberId, String action, Object before, Object after) {
		auditLogService.saveHistory(AuditLogCommand.builder()
			.actorType(ActorType.SELLER)
			.actorId(actorId)
			.businessId(businessId)
			.targetType(TARGET_MEMBER)
			.targetId(memberId)
			.action(action)
			.before(before)
			.after(after)
			.build());
	}

	/** 010****5678 처럼 앞 세 자리와 뒤 네 자리만 남긴다. */
	private static String mask(String phone) {
		int hidden = phone.length() - 7;
		return phone.substring(0, 3) + "*".repeat(hidden) + phone.substring(phone.length() - 4);
	}
}
