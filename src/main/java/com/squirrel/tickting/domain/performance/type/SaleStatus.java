package com.squirrel.tickting.domain.performance.type;

import java.time.LocalDateTime;

/**
 * 예매자에게 보여 주는 공연의 판매 상태. 저장하지 않고 조회할 때마다 계산한다. (3부: 저장하는 상태가 적을수록 값이 어긋나는 버그가 준다)
 * 공연 목록과 공연 상세가 같은 규칙을 쓰도록 계산을 여기 한 곳에 둔다.
 * 단 목록을 판매 상태로 거르는 조건(판매 중·오픈 예정)은 페이지를 자르기 전에 걸러야 해서 UserPerformanceRepository.findPublished 에
 * 한 번 더 있다. 이 규칙을 바꾸면 그 조건도 같이 고친다.
 */
public enum SaleStatus {

	/** 일정 미정으로 연기. 아직 시작하지 않은 판매 중·일시 중지 회차는 없고 미정 연기 회차가 있음 */
	POSTPONED,
	/** 판매자가 일시 중지. 아직 시작하지 않은 회차에 일시 중지는 있고 판매 중은 없다 */
	PAUSED,
	/** 판매 오픈 전 */
	UPCOMING,
	/** 판매 중 */
	ON_SALE,
	/** 남은 좌석이 없음 */
	SOLD_OUT,
	/** 판매 종료 (판매 종료 시각이 지났거나 마지막 회차가 시작됨) */
	ENDED;

	/**
	 * 판매 상태를 계산한다. 현재 시각을 밖에서 받아서, 한 요청 안에서 기준 시각이 어긋나지 않고 경계값을 테스트하기 쉽다.
	 * 종료를 가장 먼저 본다. 끝난 공연은 좌석이 남아 있어도 살 수 없기 때문이다.
	 * 단 일정 미정 연기는 원래 일시가 지났어도 끝난 것이 아니라서, 판매 종료 시각만 먼저 보고 마지막 회차보다 앞에 둔다.
	 * 일시 중지는 오픈 예정보다 먼저다. 재개하지 않으면 오픈 시각이 되어도 살 수 없다.
	 *
	 * @param lastStartAt       취소되지 않은 회차 중 가장 늦은 공연 일시. 회차가 없으면 null 이고 살 수 있는 회차가 없으니 종료로 본다
	 * @param paused            아직 시작하지 않은 회차에 일시 중지는 있고 판매 중은 없는지
	 * @param postponed         아직 시작하지 않은 판매 중·일시 중지 회차는 없고 일정 미정 연기 회차가 있는지
	 * @param hasAvailableSeat  아직 시작하지 않은 판매 중 회차에 판매 가능(AVAILABLE) 좌석이 하나라도 있는지
	 */
	public static SaleStatus of(LocalDateTime saleOpenAt, LocalDateTime saleCloseAt, LocalDateTime lastStartAt,
		boolean paused, boolean postponed, boolean hasAvailableSeat, LocalDateTime now) {
		if (lastStartAt == null || !now.isBefore(saleCloseAt)) {
			return ENDED;
		}
		if (postponed) {
			return POSTPONED;
		}
		if (!now.isBefore(lastStartAt)) {
			return ENDED;
		}
		if (paused) {
			return PAUSED;
		}
		if (now.isBefore(saleOpenAt)) {
			return UPCOMING;
		}
		if (!hasAvailableSeat) {
			return SOLD_OUT;
		}
		return ON_SALE;
	}
}
