package com.squirrel.tickting.domain.inquiry.dto;

import com.squirrel.tickting.domain.image.validation.ImageUrl;
import com.squirrel.tickting.domain.inquiry.type.InquiryCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 문의 요청. 예매자(Create·Update), 판매자(SellerCreate·SellerUpdate), 관리자(Answer)가 한 파일을 쓴다.
 * 판매자 문의는 예매를 고르지 않아 값이 달라 따로 두고, 사진(Image)은 모두 같은 모양을 쓴다.
 */
public class InquiryRequest {

	private InquiryRequest() {
	}

	// ---------- 예매자 ----------

	/** 문의 작성. 길이·사진 수는 임시 정책이고 컬럼 크기와 같다. (doc/inquiry-design.md) */
	public record Create(
		@NotNull(message = "문의 유형을 선택해 주세요.")
		@Schema(description = "문의 유형. 예매자 유형 목록에 있는 값만", example = "CANCEL_REFUND")
		InquiryCategory category,

		@Schema(description = "관련 예매 번호(내부 번호). 고르지 않으면 비운다. 내 예매만 고를 수 있다", example = "1001")
		Long bookingId,

		@NotBlank(message = "제목을 입력해 주세요.")
		@Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
		@Schema(description = "제목", example = "환불이 아직 들어오지 않았어요")
		String title,

		@NotBlank(message = "내용을 입력해 주세요.")
		@Size(max = 2000, message = "내용은 2000자 이하로 입력해 주세요.")
		@Schema(description = "내용", example = "11/27 에 취소했는데 아직 환불되지 않았습니다.")
		String content,

		@Size(max = 3, message = "사진은 3장까지 첨부할 수 있습니다.")
		@Schema(description = "첨부 사진. 비우면 없음. 보낸 순서대로 저장한다")
		List<@Valid @NotNull(message = "사진이 비어 있습니다.") Image> images
	) {
	}

	/** 문의 수정. 작성과 같은 값을 통째로 다시 보낸다. (보내지 않은 사진·예매는 지운 것으로 본다) */
	public record Update(
		@NotNull(message = "문의 유형을 선택해 주세요.")
		@Schema(description = "문의 유형. 예매자 유형 목록에 있는 값만", example = "CANCEL_REFUND")
		InquiryCategory category,

		@Schema(description = "관련 예매 번호(내부 번호). 비우면 연결을 푼다. 내 예매만 고를 수 있다", example = "1001")
		Long bookingId,

		@NotBlank(message = "제목을 입력해 주세요.")
		@Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
		@Schema(description = "제목", example = "환불이 아직 들어오지 않았어요")
		String title,

		@NotBlank(message = "내용을 입력해 주세요.")
		@Size(max = 2000, message = "내용은 2000자 이하로 입력해 주세요.")
		@Schema(description = "내용", example = "11/27 에 취소했는데 아직 환불되지 않았습니다. 카드사에도 확인했어요.")
		String content,

		@Size(max = 3, message = "사진은 3장까지 첨부할 수 있습니다.")
		@Schema(description = "첨부 사진 전체. 비우면 사진을 모두 지운다. 보낸 순서대로 저장한다")
		List<@Valid @NotNull(message = "사진이 비어 있습니다.") Image> images
	) {
	}

	/** 첨부 사진 하나. 공연 상세 이미지처럼 객체로 받는다. (@ImageUrl 은 목록의 문자열 원소에 걸 수 없다) 판매자 문의도 함께 쓴다. */
	public record Image(
		@NotBlank(message = "사진 주소를 입력해 주세요.")
		@Size(max = 2048, message = "사진 주소는 2048자 이하로 입력해 주세요.")
		@ImageUrl
		@Schema(description = "이미지 업로드(IMG-01)의 imageUrl 값. 예매자는 purpose USER_INQUIRY, 판매자는 SELLER_INQUIRY",
			example = "https://cdn.example.com/public/user_inquiry/user-5/3f2a9c1e.jpg")
		String url
	) {
	}

	// ---------- 판매자 ----------

	/** 문의 작성. 길이·사진 수는 예매자 문의와 같은 임시 정책이고 컬럼 크기와 같다. (doc/inquiry-design.md) */
	@Schema(name = "SellerInquiryCreateRequest", description = "판매자 문의 작성 요청")
	public record SellerCreate(
		@NotNull(message = "문의 유형을 선택해 주세요.")
		@Schema(description = "문의 유형. 판매자 유형 목록에 있는 값만", example = "SETTLEMENT")
		InquiryCategory category,

		@NotBlank(message = "제목을 입력해 주세요.")
		@Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
		@Schema(description = "제목", example = "정산 금액이 예상과 달라요")
		String title,

		@NotBlank(message = "내용을 입력해 주세요.")
		@Size(max = 2000, message = "내용은 2000자 이하로 입력해 주세요.")
		@Schema(description = "내용", example = "11월 공연 정산 금액이 판매 현황과 다릅니다.")
		String content,

		@Size(max = 3, message = "사진은 3장까지 첨부할 수 있습니다.")
		@Schema(description = "첨부 사진. 비우면 없음. 보낸 순서대로 저장한다")
		List<@Valid @NotNull(message = "사진이 비어 있습니다.") Image> images
	) {
	}

	/** 문의 수정. 작성과 같은 값을 통째로 다시 보낸다. (보내지 않은 사진은 지운 것으로 본다) */
	@Schema(name = "SellerInquiryUpdateRequest", description = "판매자 문의 수정 요청")
	public record SellerUpdate(
		@NotNull(message = "문의 유형을 선택해 주세요.")
		@Schema(description = "문의 유형. 판매자 유형 목록에 있는 값만", example = "SETTLEMENT")
		InquiryCategory category,

		@NotBlank(message = "제목을 입력해 주세요.")
		@Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
		@Schema(description = "제목", example = "정산 금액이 예상과 달라요")
		String title,

		@NotBlank(message = "내용을 입력해 주세요.")
		@Size(max = 2000, message = "내용은 2000자 이하로 입력해 주세요.")
		@Schema(description = "내용", example = "11월 공연 정산 금액이 판매 현황과 다릅니다. 정산 내역서를 첨부합니다.")
		String content,

		@Size(max = 3, message = "사진은 3장까지 첨부할 수 있습니다.")
		@Schema(description = "첨부 사진 전체. 비우면 사진을 모두 지운다. 보낸 순서대로 저장한다")
		List<@Valid @NotNull(message = "사진이 비어 있습니다.") Image> images
	) {
	}

	// ---------- 관리자 ----------

	@Schema(name = "AdminInquiryAnswerRequest", description = "문의 답변 요청")
	public record Answer(

		// 2000자는 inquiry.answer 컬럼 크기다
		@NotBlank(message = "답변을 입력해 주세요.")
		@Size(max = 2000, message = "답변은 2000자 이하로 입력해 주세요.")
		@Schema(description = "답변 (최대 2000자). 앞뒤 공백은 잘라서 저장한다", example = "환불은 카드사 사정에 따라 3~5영업일 걸립니다.")
		String answer
	) {
	}
}
