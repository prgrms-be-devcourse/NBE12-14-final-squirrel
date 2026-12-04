package com.squirrel.tickting.domain.performance.type;

/**
 * 예매자 공연 목록을 판매 상태로 거르는 값(saleStatus=ON_SALE). 판매 상태(SaleStatus) 중 화면이 거르는 두 가지만 받는다.
 * SaleStatus 를 그대로 받으면 거르지 않는 값(SOLD_OUT 등)도 통과해서, 그 밖의 값은 genre·sort 처럼 400 이 되게 따로 둔다.
 * 거르는 조건은 UserPerformanceRepository.findPublished 의 WHERE 에 있고, SaleStatus.of 와 같은 결과를 내야 한다.
 */
public enum UserPerformanceSaleFilter {

	/** 판매 중이고 남은 좌석이 있음. 매진(SOLD_OUT)은 지금 살 수 없어서 넣지 않는다 */
	ON_SALE,
	/** 판매 오픈 전 */
	UPCOMING
}
