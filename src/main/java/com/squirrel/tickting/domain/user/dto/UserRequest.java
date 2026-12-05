package com.squirrel.tickting.domain.user.dto;

import com.squirrel.tickting.domain.image.validation.ImageUrl;
import com.squirrel.tickting.global.validation.ValidPhone;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 예매자 회원 요청. 내 정보 수정, 회원 정지·해제(관리자). */
public class UserRequest {

	private UserRequest() {
	}

	// ---- 내 정보

	/**
	 * 바꿀 수 있는 값 전체를 받아 통째로 바꾼다. 빈 값 확인을 여기서 끝내서 엔티티는 받은 값을 넣기만 한다.
	 * 닉네임·휴대폰 규칙은 가입(AuthRequest.UserSignup)과 같게 맞췄다. 이름은 가입한 뒤에는 바꾸지 않는다. 수정으로 가입 규칙을 우회하지 못하게 하려는 것이다.
	 */
	@Schema(name = "UserUpdateMeRequest", description = "내 정보 수정 요청. 닉네임·휴대폰·프로필 이미지를 통째로 바꾼다")
	public record UpdateMe(

		@NotBlank(message = "닉네임을 입력해 주세요.")
		@Size(min = 2, max = 20, message = "닉네임은 2글자 이상 20글자 이하로 입력해 주세요.")
		@Schema(description = "새 닉네임 (필수)", example = "길동이2")
		String nickname,

		@NotBlank(message = "휴대폰 번호를 입력해 주세요.")
		@ValidPhone
		@Schema(description = "새 휴대폰 번호 (필수, 하이픈 없이 숫자만)", example = "01012345678")
		String phone,

		/* 이미지 업로드(IMG-01)로 올린 우리 저장소의 주소만 받는다. 화면이 이 값을 그대로 이미지 주소로 쓰기 때문이다. */
		@Size(max = 2048, message = "프로필 이미지 주소는 2048자 이하로 입력해 주세요.")
		@ImageUrl
		@Schema(description = "새 프로필 이미지 주소. 이미지 업로드 주소 발급(IMG-01)의 imageUrl 값. 생략하거나 null 이면 사진 없음으로 저장된다",
			example = "https://cdn.example.com/public/profile/user-5/3f2a9c1e.png")
		String profileImg
	) {
	}

	// ---- 회원 정지·해제(관리자)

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
