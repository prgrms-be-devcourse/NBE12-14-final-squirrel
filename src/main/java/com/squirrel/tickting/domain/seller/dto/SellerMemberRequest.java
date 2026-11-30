package com.squirrel.tickting.domain.seller.dto;

import com.squirrel.tickting.global.validation.ValidPhone;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/** 판매자 계정 요청 (AUTH-32·33) */
public final class SellerMemberRequest {

	private SellerMemberRequest() {
	}

	/** 이름은 가입한 뒤에는 바꾸지 않는다. 휴대폰 규칙은 가입과 같게 맞춰서 수정으로 가입 규칙을 우회하지 못하게 한다. */
	@Schema(name = "SellerUpdatePhoneRequest", description = "판매자 계정 휴대폰 수정 요청")
	public record UpdatePhone(

		@NotBlank(message = "휴대폰 번호를 입력해 주세요.")
		@ValidPhone
		@Schema(description = "새 휴대폰 번호 (필수, 하이픈 없이 숫자만)", example = "01055556666")
		String phone
	) {
	}
}
