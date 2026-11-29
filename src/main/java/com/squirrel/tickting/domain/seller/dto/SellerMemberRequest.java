package com.squirrel.tickting.domain.seller.dto;

import com.squirrel.tickting.global.validation.ValidPhone;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 판매자 계정 요청 (AUTH-32) */
public final class SellerMemberRequest {

	private SellerMemberRequest() {
	}

	/** 바꿀 수 있는 값 전체를 받아 통째로 바꾼다. 규칙은 가입과 같게 맞춰서 수정으로 가입 규칙을 우회하지 못하게 한다. */
	@Schema(name = "SellerUpdateMeRequest", description = "판매자 내 정보 수정 요청. 이름·휴대폰을 통째로 바꾼다")
	public record UpdateMe(

		@NotBlank(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50글자 이하로 입력해 주세요.")
		@Schema(description = "새 이름 (필수)", example = "이담당")
		String name,

		@NotBlank(message = "휴대폰 번호를 입력해 주세요.")
		@ValidPhone
		@Schema(description = "새 휴대폰 번호 (필수, 하이픈 없이 숫자만)", example = "01055556666")
		String phone
	) {

		public UpdateMe {
			// 가입과 같이 검증 전에 앞뒤 공백을 지운다
			name = name == null ? null : name.trim();
		}
	}
}
