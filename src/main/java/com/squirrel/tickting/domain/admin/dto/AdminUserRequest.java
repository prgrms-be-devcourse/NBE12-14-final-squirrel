package com.squirrel.tickting.domain.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AdminUserRequest {

	private AdminUserRequest() {
	}

	/**
	 * 회원 정지(ADM-21). 환불할 예매가 있으면 refundBookings 를 true 로 보내 확인했음을 알린다. 기본값을 두지 않는다.
	 * 기본값이 있으면 영향 미리보기를 보지 않고 돈이 나가는 정지를 요청할 수 있다. 사유는 메일에 넣지 않고 감사 로그와 회원 행에만 남는다.
	 */
	@Schema(name = "AdminUserSuspendRequest", description = "회원 정지 요청")
	public record Suspend(

		@NotBlank(message = "정지 사유를 입력해 주세요.")
		@Size(max = 500, message = "정지 사유는 500자 이하로 입력해 주세요.")
		@Schema(description = "정지 사유. 회원에게 보내는 메일에는 넣지 않는다", example = "타인 명의 결제 도용 의심")
		String reason,

		@Schema(description = "환불할 예매가 있을 때 true. 미리보기의 환불 대상을 전액 환불하고 정지한다. 없거나 false 면 환불 대상이 있을 때 409", example = "true")
		Boolean refundBookings
	) {

		public Suspend {
			reason = reason == null ? null : reason.trim();
		}
	}

	@Schema(name = "AdminUserUnsuspendRequest", description = "회원 정지 해제 요청")
	public record Unsuspend(

		@NotBlank(message = "해제 사유를 입력해 주세요.")
		@Size(max = 500, message = "해제 사유는 500자 이하로 입력해 주세요.")
		@Schema(description = "해제 사유", example = "본인 확인 완료")
		String reason
	) {

		public Unsuspend {
			reason = reason == null ? null : reason.trim();
		}
	}
}
