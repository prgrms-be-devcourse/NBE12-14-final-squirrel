package com.squirrel.tickting.domain.seller.dto;

import com.squirrel.tickting.domain.seller.infra.entity.SellerBusiness;
import com.squirrel.tickting.domain.seller.infra.entity.SellerInvitation;
import com.squirrel.tickting.domain.seller.infra.entity.SellerMember;
import com.squirrel.tickting.domain.seller.service.SellerBusinessDetail;
import com.squirrel.tickting.domain.seller.type.SellerBusinessStatus;
import com.squirrel.tickting.domain.seller.type.SellerMemberStatus;
import com.squirrel.tickting.domain.seller.type.SellerRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Builder;

/** 판매자 도메인 응답. 사업체 관리(관리자), 담당자 초대·가입(AUTH-23~25), 담당자 관리(AUTH-26~28·33)와 판매자 내 정보(AUTH-31·32). */
public class SellerResponse {

	private SellerResponse() {
	}

	// ---- 사업체 승인·반려(관리자)

	/**
	 * 관리자 사업체 목록의 한 줄. 상세를 눌러서 보는 값(연락처, 반려 사유 등)은 넣지 않고 목록에서 고를 때 필요한 것만 둔다.
	 * 계정 정보는 어느 응답에도 넣지 않는다.
	 */
	@Builder
	@Schema(name = "SellerBusinessSummary", description = "판매자 사업체 목록 항목")
	public record Summary(
		@Schema(description = "사업체 번호")
		Long businessId,
		@Schema(description = "상호")
		String companyName,
		@Schema(description = "대표자명")
		String representativeName,
		@Schema(description = "사업자번호 (하이픈 없는 숫자 10자리)")
		String businessNumber,
		@Schema(description = "상태", example = "PENDING")
		SellerBusinessStatus status,
		@Schema(description = "신청 일시")
		LocalDateTime createdAt,
		@Schema(description = "승인·반려 처리 일시. 처리 전에는 null")
		LocalDateTime reviewedAt
	) {

		public static Summary from(SellerBusiness business) {
			return Summary.builder()
				.businessId(business.getId())
				.companyName(business.getCompanyName())
				.representativeName(business.getRepresentativeName())
				.businessNumber(business.getBusinessNumber())
				.status(business.getStatus())
				.createdAt(business.getCreatedAt())
				.reviewedAt(business.getReviewedAt())
				.build();
		}
	}

	/**
	 * 관리자 사업체 상세. 승인·반려를 판단하는 데 필요한 값을 모두 담는다.
	 * 대표 계정(owner)은 신청과 함께 가입한 본인이다. 비밀번호 같은 값은 넣지 않는다.
	 * 계정 이름은 넣지 않는다. 관리자는 사업체의 대표자명으로 신청자를 판단한다.
	 */
	@Builder
	@Schema(name = "SellerBusinessDetail", description = "판매자 사업체 상세")
	public record Detail(
		@Schema(description = "사업체 번호")
		Long businessId,
		@Schema(description = "상호")
		String companyName,
		@Schema(description = "대표자명")
		String representativeName,
		@Schema(description = "사업자번호 (하이픈 없는 숫자 10자리)")
		String businessNumber,
		@Schema(description = "업무 연락처 (대표 계정의 휴대폰과 다를 수 있다)")
		String contactPhone,
		@Schema(description = "업무 연락 이메일")
		String contactEmail,
		@Schema(description = "상태", example = "PENDING")
		SellerBusinessStatus status,
		@Schema(description = "반려 사유. 반려된 경우에만 값이 있다")
		String rejectReason,
		@Schema(description = "승인·반려한 관리자 번호. 처리 전에는 null")
		Long reviewedBy,
		@Schema(description = "승인·반려 처리 일시. 처리 전에는 null")
		LocalDateTime reviewedAt,
		@Schema(description = "약관 동의 일시")
		LocalDateTime termsAgreedAt,
		@Schema(description = "신청 일시")
		LocalDateTime createdAt,
		@Schema(description = "대표 계정 (신청과 함께 가입한 사람)")
		Owner owner
	) {

		public static Detail from(SellerBusinessDetail detail) {
			SellerBusiness business = detail.business();
			return Detail.builder()
				.businessId(business.getId())
				.companyName(business.getCompanyName())
				.representativeName(business.getRepresentativeName())
				.businessNumber(business.getBusinessNumber())
				.contactPhone(business.getContactPhone())
				.contactEmail(business.getContactEmail())
				.status(business.getStatus())
				.rejectReason(business.getRejectReason())
				.reviewedBy(business.getReviewedBy())
				.reviewedAt(business.getReviewedAt())
				.termsAgreedAt(business.getTermsAgreedAt())
				.createdAt(business.getCreatedAt())
				.owner(detail.owner() == null ? null : Owner.from(detail.owner()))
				.build();
		}
	}

	@Builder
	@Schema(name = "SellerBusinessApproval", description = "사업체 승인 결과")
	public record Approval(
		@Schema(description = "사업체 번호")
		Long businessId,
		@Schema(description = "승인 후 상태", example = "APPROVED")
		SellerBusinessStatus status,
		@Schema(description = "승인 일시")
		LocalDateTime reviewedAt
	) {

		public static Approval from(SellerBusiness business) {
			return Approval.builder()
				.businessId(business.getId())
				.status(business.getStatus())
				.reviewedAt(business.getReviewedAt())
				.build();
		}
	}

	@Builder
	@Schema(name = "SellerBusinessRejection", description = "사업체 반려 결과")
	public record Rejection(
		@Schema(description = "사업체 번호")
		Long businessId,
		@Schema(description = "반려 후 상태", example = "REJECTED")
		SellerBusinessStatus status,
		@Schema(description = "저장된 반려 사유 (앞뒤 공백을 자른 값)")
		String rejectReason,
		@Schema(description = "반려 일시")
		LocalDateTime reviewedAt
	) {

		public static Rejection from(SellerBusiness business) {
			return Rejection.builder()
				.businessId(business.getId())
				.status(business.getStatus())
				.rejectReason(business.getRejectReason())
				.reviewedAt(business.getReviewedAt())
				.build();
		}
	}

	@Builder
	@Schema(name = "SellerBusinessOwner", description = "사업체 대표 계정")
	public record Owner(
		@Schema(description = "계정 번호")
		Long memberId,
		@Schema(description = "로그인 이메일")
		String email,
		@Schema(description = "대표 계정 휴대폰")
		String phone,
		@Schema(description = "계정 상태", example = "ACTIVE")
		SellerMemberStatus status
	) {

		public static Owner from(SellerMember member) {
			return Owner.builder()
				.memberId(member.getId())
				.email(member.getEmail())
				.phone(member.getPhone())
				.status(member.getStatus())
				.build();
		}
	}

	// ---- 담당자 초대(AUTH-23~25)

	@Schema(name = "SellerInvitationInvitedResponse", description = "담당자 초대 결과. 200 은 메일 발송을 접수했다는 뜻이고 도착을 보장하지 않는다")
	public record Invited(

		@Schema(description = "만든 초대 번호", example = "3")
		Long invitationId,

		@Schema(description = "초대한 이메일 (소문자로 맞춘 값)", example = "staff@company.com")
		String email,

		@Schema(description = "링크 유효 시각", example = "2026-11-30T14:00:00")
		LocalDateTime expiresAt
	) {
	}

	@Schema(name = "SellerInvitationValidityResponse", description = "초대 링크 확인 결과")
	public record Validity(

		@Schema(description = "링크가 유효한지. 만료·사용됨·다시 초대해서 무효·없는 토큰은 모두 false", example = "true")
		boolean valid,

		@Schema(description = "가입할 이메일. valid 가 false 면 null", example = "staff@company.com")
		String email,

		@Schema(description = "초대한 회사 이름. valid 가 false 면 null", example = "(주)가상기획")
		String companyName
	) {

		public static Validity from(SellerInvitation invitation) {
			return new Validity(true, invitation.getEmail(), invitation.getBusiness().getCompanyName());
		}

		public static Validity invalid() {
			return new Validity(false, null, null);
		}
	}

	@Schema(name = "SellerInvitationAcceptedResponse", description = "담당자 가입 결과. 자동 로그인은 하지 않는다")
	public record Accepted(

		@Schema(description = "만든 담당자 계정 번호", example = "12")
		Long memberId,

		@Schema(description = "로그인 이메일", example = "staff@company.com")
		String email,

		@Schema(description = "소속 회사 이름", example = "(주)가상기획")
		String companyName,

		@Schema(description = "같은 회사의 비활성 계정을 다시 사용했으면 true, 새로 만들었으면 false", example = "false")
		boolean reactivated
	) {

		public static Accepted from(SellerMember member, boolean reactivated) {
			return new Accepted(member.getId(), member.getEmail(), member.getBusiness().getCompanyName(), reactivated);
		}
	}

	// ---- 담당자 관리와 내 정보

	@Schema(name = "SellerMemberItem", description = "내 회사의 계정 한 개 (내 정보도 같은 모양)")
	public record Member(

		@Schema(description = "계정 번호", example = "12")
		Long memberId,

		@Schema(description = "로그인 이메일", example = "staff@company.com")
		String email,

		@Schema(description = "이름", example = "이담당")
		String name,

		@Schema(description = "휴대폰 번호", example = "01055556666")
		String phone,

		@Schema(description = "역할", example = "STAFF")
		SellerRole role,

		@Schema(description = "상태 (ACTIVE 사용 중, INACTIVE 비활성)", example = "ACTIVE")
		SellerMemberStatus status,

		@Schema(description = "계정을 만든 시각", example = "2026-11-27T14:00:00")
		LocalDateTime createdAt
	) {

		public static Member from(SellerMember member) {
			return new Member(member.getId(), member.getEmail(), member.getName(), member.getPhone(), member.getRole(),
				member.getStatus(), member.getCreatedAt());
		}
	}
}
