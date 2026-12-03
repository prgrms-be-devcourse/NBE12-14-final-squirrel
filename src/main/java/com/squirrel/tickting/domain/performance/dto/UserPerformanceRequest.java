package com.squirrel.tickting.domain.performance.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 예매자 공연·좌석 조회 요청. */
public class UserPerformanceRequest {

	private UserPerformanceRequest() {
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
}
