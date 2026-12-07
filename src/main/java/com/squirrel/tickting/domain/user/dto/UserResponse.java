package com.squirrel.tickting.domain.user.dto;

import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.domain.user.infra.entity.UserMember;
import com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository.UserListRow;
import com.squirrel.tickting.domain.user.type.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;

/** 예매자 회원 응답. 내 정보, 회원 목록·정지 영향·정지·해제(관리자). */
public class UserResponse {

	private UserResponse() {
	}

	// ---- 내 정보

	/**
	 * 로그인한 예매자 본인의 정보. 본인에게만 보여 주는 값이라 이름·휴대폰도 그대로 준다.
	 * 비밀번호는 어느 응답에도 넣지 않는다.
	 */
	@Builder
	@Schema(name = "UserMe", description = "내 정보")
	public record Me(
		@Schema(description = "회원 번호")
		Long userId,
		@Schema(description = "이메일 (로그인 아이디)", example = "user@example.com")
		String email,
		@Schema(description = "이름", example = "홍길동")
		String name,
		@Schema(description = "닉네임", example = "길동이")
		String nickname,
		@Schema(description = "휴대폰 번호", example = "01012345678")
		String phone,
		@Schema(description = "프로필 이미지 주소. 없으면 null")
		String profileImg,
		@Schema(description = "가입 일시")
		LocalDateTime createdAt
	) {

		public static Me from(UserMember user) {
			return Me.builder()
				.userId(user.getId())
				.email(user.getEmail())
				.name(user.getName())
				.nickname(user.getNickname())
				.phone(user.getPhone())
				.profileImg(user.getProfileImg())
				.createdAt(user.getCreatedAt())
				.build();
		}
	}

	/** 내 정보 수정 결과. 바꿀 수 있는 값과 수정 일시만 준다. (API 명세 AUTH-07) */
	@Builder
	@Schema(name = "UserUpdatedMe", description = "수정된 내 정보")
	public record UpdatedMe(
		@Schema(description = "회원 번호")
		Long userId,
		@Schema(description = "이름", example = "홍길동")
		String name,
		@Schema(description = "닉네임", example = "길동이2")
		String nickname,
		@Schema(description = "휴대폰 번호", example = "01012345678")
		String phone,
		@Schema(description = "프로필 이미지 주소. 없으면 null")
		String profileImg,
		@Schema(description = "수정 일시")
		LocalDateTime updatedAt
	) {

		public static UpdatedMe from(UserMember user) {
			return UpdatedMe.builder()
				.userId(user.getId())
				.name(user.getName())
				.nickname(user.getNickname())
				.phone(user.getPhone())
				.profileImg(user.getProfileImg())
				.updatedAt(user.getUpdatedAt())
				.build();
		}
	}

	// ---- 회원 관리(관리자)

	/** 회원 목록의 한 줄. 휴대폰·프로필 이미지는 넣지 않는다. */
	@Schema(name = "AdminUserSummary", description = "회원 목록 항목")
	public record Summary(
		@Schema(description = "회원 번호")
		Long userId,
		@Schema(description = "이메일")
		String email,
		@Schema(description = "이름")
		String name,
		@Schema(description = "닉네임")
		String nickname,
		@Schema(description = "상태", example = "ACTIVE")
		UserStatus status,
		@Schema(description = "가입 일시")
		LocalDateTime createdAt,
		@Schema(description = "정지 일시. 정지 상태가 아니면 null")
		LocalDateTime suspendedAt,
		@Schema(description = "정지 사유. 정지 상태가 아니면 null")
		String suspendReason
	) {

		public static Summary from(UserListRow row) {
			return new Summary(row.id(), row.email(), row.name(), row.nickname(), row.status(), row.createdAt(),
				row.suspendedAt(), row.suspendReason());
		}
	}

	@Schema(name = "AdminUserRefundTarget", description = "정지하면 전액 환불할 예매")
	public record RefundTarget(
		Long bookingId,
		@Schema(description = "예매 번호")
		String bookingNo,
		String performanceTitle,
		@Schema(description = "회차 시작 일시")
		LocalDateTime scheduleStartAt,
		@Schema(description = "환불할 좌석 수(남은 좌석)")
		int seatCount,
		@Schema(description = "환불 금액(좌석 가격 + 예매 수수료, 취소 수수료 없음)")
		int refundAmount
	) {
	}

	@Schema(name = "AdminUserPendingBooking", description = "결제 대기 예매. 이 시각이 지나야 정지할 수 있다")
	public record PendingBooking(Long bookingId, LocalDateTime expiresAt) {
	}

	@Schema(name = "AdminUserScheduleCancelRefundBooking", description = "취소된 회차의 환불을 기다리는 예매")
	public record ScheduleCancelRefundBooking(
		Long bookingId,
		@Schema(description = "회차 취소 환불의 진행 상태. 환불을 아직 만들지 않았으면 null")
		RefundStatus refundStatus
	) {
	}

	@Schema(name = "AdminUserShippedBooking", description = "이미 발송해서 환불하지 않는 예매")
	public record ShippedBooking(
		Long bookingId,
		String performanceTitle,
		@Schema(description = "회차 시작 일시")
		LocalDateTime scheduleStartAt
	) {
	}

	/**
	 * 회원 정지 영향 미리보기(ADM-20). 이미 정지된 회원도 에러 없이 상태로 보여 준다.
	 * pendingBookings 나 scheduleCancelRefundBookings 가 비어 있지 않으면 지금은 정지할 수 없다.
	 */
	@Schema(name = "AdminUserSuspendImpact", description = "회원 정지 영향 미리보기")
	public record SuspendImpact(
		Long userId,
		String email,
		String name,
		String nickname,
		UserStatus status,
		List<RefundTarget> refundTargets,
		@Schema(description = "환불 금액 합계")
		int refundTotal,
		List<PendingBooking> pendingBookings,
		List<ScheduleCancelRefundBooking> scheduleCancelRefundBookings,
		List<ShippedBooking> shippedBookings
	) {
	}

	@Schema(name = "AdminUserRefund", description = "정지로 환불한 결과")
	public record Refund(
		Long bookingId,
		@Schema(description = "환불 번호. 취소하지 못한 예매는 null")
		Long refundId,
		@Schema(description = "환불 금액. 취소하지 못한 예매는 null")
		Integer amount,
		@Schema(description = "환불 상태. 취소하지 못한 예매는 FAILED")
		RefundStatus refundStatus
	) {
	}

	/** 정지 결과. 환불이 모두 끝나지 않았으면 정지하지 않고 status 가 ACTIVE 로 온다. */
	@Schema(name = "AdminUserSuspended", description = "회원 정지 결과")
	public record Suspended(
		Long userId,
		@Schema(description = "정지했으면 SUSPENDED, 환불이 하나라도 끝나지 않아 정지하지 못했으면 ACTIVE")
		UserStatus status,
		List<Refund> refunds,
		@Schema(description = "발송해서 환불하지 않은 예매 번호")
		List<Long> shippedBookingIds
	) {
	}

	@Schema(name = "AdminUserUnsuspended", description = "회원 정지 해제 결과")
	public record Unsuspended(Long userId, UserStatus status) {
	}
}
