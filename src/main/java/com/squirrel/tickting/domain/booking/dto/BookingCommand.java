package com.squirrel.tickting.domain.booking.dto;

import com.squirrel.tickting.domain.booking.type.ReceiveMethod;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 예매 서비스 안쪽에서 주고받는 값. 요청·응답과 달리 API 로 나가지 않는다.
 * 파사드가 서비스에 넘기는 입력({@link Create}), 취소 계산 결과({@link CancelPlan}), 조회 범위({@link Scope})를 모았다.
 */
public class BookingCommand {

	private BookingCommand() {
	}

	/**
	 * 예매를 만들 때 필요한 값. 공연·공연장·회원 도메인의 값을 파사드가 읽어 이 모양으로 바꿔 넘긴다.
	 * 예매 서비스가 다른 도메인의 엔티티를 몰라도 되게 하려는 것이다.
	 *
	 * @param bookingFee  좌석 1장당 예매 수수료(원). 공연에 수수료가 없으면 0
	 * @param cancelRules 예매 시점의 취소 규정 구간. 그대로 복사해 저장한다
	 * @param expiresAt   결제 제한 시각
	 */
	public record Create(
		Long userId,
		Long scheduleId,
		Long performanceId,
		Long businessId,
		ReceiveMethod receiveMethod,
		String ordererName,
		String ordererPhone,
		String ordererEmail,
		int bookingFee,
		List<SeatLine> seats,
		List<CancelRule> cancelRules,
		LocalDate today,
		LocalDateTime expiresAt
	) {

		/** 예매 좌석 한 줄. 구역·열·번호·등급·가격은 예매 시점의 값을 복사한다. */
		public record SeatLine(
			Long scheduleSeatId,
			String zoneName,
			String rowLabel,
			String seatNumber,
			String gradeName,
			int price
		) {
		}

		/** 취소 규정 구간. 공연 daysFrom 일 전 이상 ~ daysTo 일 전 이하(비어 있으면 제한 없음) 구간의 수수료율이다. */
		public record CancelRule(
			Integer daysFrom,
			Integer daysTo,
			Integer feeRate,
			boolean cancelable
		) {
		}
	}

	/**
	 * 예매 취소에서 무엇을 얼마에 취소할지 계산한 결과. 환불 금액이 정해져야 환불 행을 만들 수 있고, 환불 번호가 있어야
	 * 좌석에 환불 번호를 적을 수 있어서, 계산(planCancel)과 반영(applyCancel) 사이에 파사드가 환불을 만든다.
	 *
	 * @param refundAmount  이번에 돌려줄 금액 = Σ(좌석 가격 − 취소 수수료) + Σ(예매 수수료)
	 * @param fullyCanceled 이번 취소로 남는 활성 좌석이 없으면 true (예매·결제가 전체 취소가 된다)
	 * @param postponed     공연 연기에 따른 무료 취소면 true (환불 사유가 달라진다)
	 */
	public record CancelPlan(
		Long bookingId,
		int feeRate,
		List<Line> lines,
		int cancelFeeTotal,
		int refundAmount,
		boolean fullyCanceled,
		boolean postponed
	) {

		/** 취소할 좌석 한 장. 판매 좌석 번호는 끝난 회차의 좌석을 지웠으면 비어 있다. */
		public record Line(
			Long bookingSeatId,
			Long scheduleSeatId,
			int cancelFee
		) {
		}

		public List<Long> bookingSeatIds() {
			return lines.stream().map(Line::bookingSeatId).toList();
		}
	}

	/**
	 * 예매 조회에서 "누구의 예매까지 볼 수 있는가". 컨트롤러가 토큰(로그인 정보)으로만 만들고, 요청 값으로는 만들지 않는다.
	 * 요청으로 사업체 번호 등을 받으면 값을 바꿔서 남의 예매를 볼 수 있기 때문이다.
	 * sealed 라서 서비스의 switch 가 모든 경우를 다뤄야 컴파일된다. 범위가 늘어도 거르는 조건을 빠뜨릴 수 없다.
	 */
	public sealed interface Scope {

		/** 예매자: 내가 한 예매만 */
		record OfUser(Long userId) implements Scope {
		}

		/** 판매자: 내 사업체 공연의 예매만. 대표·담당자가 같은 범위를 본다 */
		record OfBusiness(Long businessId) implements Scope {
		}

		/** 관리자: 전체 */
		record All() implements Scope {
		}
	}
}
