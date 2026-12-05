package com.squirrel.tickting.domain.performance.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 예매자 공연·좌석 조회 요청과 관리자 공통 안내 수정 요청. */
public class PerformanceRequest {

	private PerformanceRequest() {
	}

	/**
	 * 여러 구역 좌석 조회(PFM-05). 좌석 화면이 구역 하나를 누르면 붙어 있는 구역을 최대 4개까지 함께 보여 줘서,
	 * 구역마다 따로 부르던 것을 한 번에 받는다. 상한 4개는 그 화면의 구역 수와 같다.
	 */
	@Schema(name = "UserZoneSeatsSearch", description = "여러 구역 좌석 조회 조건")
	public record ZoneSeatsSearch(
		@Schema(description = "구역 번호 1~4개. 쉼표로 잇거나(zoneIds=8,9) 같은 이름을 반복한다(zoneIds=8&zoneIds=9). 같은 번호는 한 번만 본다",
			example = "8,9,23,24")
		@NotEmpty(message = "구역을 한 개 이상 골라 주세요.")
		@Size(max = 4, message = "구역은 한 번에 4개까지 볼 수 있습니다.")
		List<@NotNull(message = "구역 번호가 비어 있습니다.") Long> zoneIds
	) {
	}

	/** 공통 안내 수정(ADM-18). 길이는 임시 정책이다. (컬럼은 text 라 제한이 없다) 공연 상세에 그대로 보여서 일반 텍스트만 받는다. */
	@Schema(name = "AdminCommonGuideUpdateRequest", description = "공통 안내 수정 요청")
	public record GuideUpdate(

		@NotBlank(message = "안내 내용을 입력해 주세요.")
		@Size(max = 2000, message = "안내 내용은 2000자 이하로 입력해 주세요.")
		@Schema(description = "안내 내용 (일반 텍스트, 줄바꿈 가능, 최대 2000자). 앞뒤 공백은 잘라서 저장한다",
			example = "좌석을 선택한 뒤 7분 안에 결제해야 합니다. 시간이 지나면 선택한 좌석이 풀립니다.")
		String content
	) {
	}
}
