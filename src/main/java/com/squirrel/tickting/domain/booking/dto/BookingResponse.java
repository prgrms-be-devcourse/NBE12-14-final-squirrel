package com.squirrel.tickting.domain.booking.dto;

import com.squirrel.tickting.domain.booking.infra.entity.Booking;
import com.squirrel.tickting.domain.booking.infra.entity.BookingSeat;
import com.squirrel.tickting.domain.booking.service.CancelPolicyCalculator;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.booking.type.ReceiveMethod;
import com.squirrel.tickting.domain.payment.infra.entity.Payment;
import com.squirrel.tickting.domain.payment.infra.entity.Refund;
import com.squirrel.tickting.domain.payment.type.PaymentStatus;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.domain.performance.infra.entity.Performance;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceSchedule;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import lombok.Builder;

/**
 * 예매 응답. 예매자 화면(생성·취소 결과, 목록·상세)과 관리자 목록·상세를 한 파일에 둔다.
 * 판매자 응답은 모양이 달라 양이 많아서 {@link SellerBookingResponse}에 따로 있다.
 */
public class BookingResponse {

	private BookingResponse() {
	}

	// ---------- 생성·취소 결과 ----------

	/** 좌석 점유·예매 생성 결과. 좌석 정보는 예매 때 복사해 둔 값이다. */
	public record Created(
		Long bookingId,
		String bookingNo,
		String status,
		LocalDateTime expiresAt,
		List<CreatedSeat> seats,
		Integer ticketAmount,
		Integer bookingFeeAmount,
		Integer totalAmount
	) {

		public static Created from(Booking booking, List<BookingSeat> seats) {
			return new Created(
				booking.getId(),
				booking.getBookingNo(),
				booking.getStatus().name(),
				booking.getExpiresAt(),
				seats.stream().map(CreatedSeat::from).toList(),
				booking.getTicketAmount(),
				booking.getBookingFeeAmount(),
				booking.getTotalAmount());
		}
	}

	/**
	 * 예매 취소 결과. 좌석 취소는 끝났고, 환불은 status 가 FAILED 면 같은 멱등키로 다시 요청해 마무리한다.
	 * 토스 환불이 실패해도 좌석은 이미 취소되어 있어서, 실패 응답을 주면 사용자가 다시 눌러 "이미 취소된 좌석" 에러를 보게 된다.
	 */
	public record Canceled(
		Long bookingId,
		BookingStatus bookingStatus,
		List<Long> canceledSeatIds,
		Integer cancelFeeTotal,
		RefundResult refund
	) {
	}

	public record RefundResult(
		Long refundId,
		Integer amount,
		RefundStatus status
	) {
	}

	public record CreatedSeat(
		Long bookingSeatId,
		String zoneName,
		String rowLabel,
		String seatNumber,
		String gradeName,
		Integer price,
		Integer bookingFee
	) {

		public static CreatedSeat from(BookingSeat seat) {
			return new CreatedSeat(seat.getId(), seat.getZoneName(), seat.getRowLabel(), seat.getSeatNumber(),
				seat.getGradeName(), seat.getPrice(), seat.getBookingFee());
		}
	}

	// ---------- 예매자: 목록·상세 ----------

	/**
	 * 결제 대기 예매에 승인 결과를 모르는(PROCESSING) 결제가 있는가. 토스에서는 이미 돈이 나갔을 수 있어서, "결제 대기"로 보여
	 * 다시 결제하게 하면 두 번 결제된다. 보정 작업이 결제됨을 확인하면 결제 완료, 결제 안 됨을 확인하면 만료로 바뀐다.
	 * 결제 대기가 아니면 결제를 읽지 않는다. 목록에서 끝난 예매마다 결제를 불러오지 않으려는 것이다.
	 */
	private static boolean hasProcessingPayment(Booking booking) {
		return booking.getStatus() == BookingStatus.PENDING && booking.getPayments().stream()
			.anyMatch(payment -> payment.getStatus() == PaymentStatus.PROCESSING);
	}

	/** 내 예매 목록의 한 항목. (API 명세 BKG-04) 매수와 금액은 처음 예매 기준이고, 남은 좌석·환불 금액은 상세에서 본다. */
	@Builder
	@Schema(name = "UserBookingSummary", description = "내 예매 목록 항목")
	public record Summary(
		@Schema(description = "예매 번호 (내부)")
		Long bookingId,
		@Schema(description = "예매 번호 (사용자에게 보이는 번호)", example = "20261125KCZB03R")
		String bookingNo,
		@Schema(description = "예매 상태")
		BookingStatus status,
		@Schema(description = "결제 결과를 확인하는 중이면 true. 화면은 결제 버튼 대신 확인 중 안내를 보여 준다")
		boolean paymentConfirming,
		@Schema(description = "공연 제목. 공연 정보가 없으면 null", example = "가상 콘서트")
		String performanceTitle,
		@Schema(description = "포스터 이미지 주소. 공연 정보가 없으면 null")
		String posterUrl,
		@Schema(description = "회차 일시. 연기되면 바뀐 일시(일정 미정이면 원래 일시). 회차 정보가 없으면 null")
		LocalDateTime scheduleStartAt,
		@Schema(description = "회차 상태. POSTPONED 면 일정 미정이라 화면은 일시 대신 \"일정 미정\"을 보여 준다")
		ScheduleStatus scheduleStatus,
		@Schema(description = "처음 예매한 좌석 수 (취소된 좌석 포함)", example = "2")
		Integer seatCount,
		@Schema(description = "처음 결제 금액 (취소해도 바뀌지 않음)", example = "312000")
		Integer totalAmount,
		@Schema(description = "예매한 일시")
		LocalDateTime createdAt
	) {

		/**
		 * 공연·회차·좌석 수는 예매의 읽기 전용 연관에서 꺼낸다. 지연 로딩이라 트랜잭션 안에서 불러야 한다.
		 * 회차는 연기되면 바뀐 일시가 보이도록 예매 때 복사하지 않고 지금 값을 읽는다. 공연이 취소돼도 예매 내역에는 제목이 남는다.
		 */
		public static Summary from(Booking booking) {
			return Summary.builder()
				.bookingId(booking.getId())
				.bookingNo(booking.getBookingNo())
				.status(booking.getStatus())
				.paymentConfirming(hasProcessingPayment(booking))
				.performanceTitle(booking.getPerformance().getTitle())
				.posterUrl(booking.getPerformance().getPosterUrl())
				.scheduleStartAt(booking.getSchedule().getStartAt())
				.scheduleStatus(booking.getSchedule().getStatus())
				.seatCount(booking.getBookingSeats().size())
				.totalAmount(booking.getTotalAmount())
				.createdAt(booking.getCreatedAt())
				.build();
		}
	}

	/**
	 * 내 예매 상세. (API 명세 BKG-05) 결제 화면도 결제 대기 예매를 이 응답으로 그린다.
	 * 취소 가능 여부·지금 수수료율은 예매 취소(BKG-06)와 같은 계산기에서 받아, 화면에 보인 수수료와 실제 환불이 어긋나지 않는다.
	 */
	@Builder
	@Schema(name = "UserBookingDetail", description = "내 예매 상세")
	public record Detail(
		@Schema(description = "예매 번호 (내부)")
		Long bookingId,
		@Schema(description = "예매 번호 (사용자에게 보이는 번호)", example = "20261125KCZB03R")
		String bookingNo,
		@Schema(description = "예매 상태")
		BookingStatus status,
		@Schema(description = "결제 결과를 확인하는 중이면 true. 이때 expiresAt 이 지나도 좌석은 확인이 끝날 때까지 풀리지 않는다")
		boolean paymentConfirming,
		@Schema(description = "공연")
		PerformanceInfo performance,
		@Schema(description = "회차. 연기되면 바뀐 일시")
		ScheduleInfo schedule,
		@Schema(description = "수령 방법")
		ReceiveMethod receiveType,
		@Schema(description = "주문자")
		Orderer orderer,
		@Schema(description = "배송 정보. 배송(DELIVERY)이 아니면 null")
		Delivery delivery,
		@Schema(description = "예매한 좌석 전부 (취소된 좌석 포함)")
		List<Seat> seats,
		@Schema(description = "티켓 금액 합계", example = "308000")
		Integer ticketAmount,
		@Schema(description = "예매 수수료 합계", example = "4000")
		Integer bookingFeeAmount,
		@Schema(description = "처음 결제 금액 (취소해도 바뀌지 않음)", example = "312000")
		Integer totalAmount,
		@Schema(description = "환불된 금액. 완료된 환불만 더하고 취소한 적이 없으면 0", example = "0")
		Integer refundedAmount,
		@Schema(description = "승인된 결제. 결제 대기·만료된 예매는 null")
		PaymentInfo payment,
		@Schema(description = "예매 당시 취소 규정 구간. 공연에서 먼 구간부터")
		List<CancelRule> cancelPolicy,
		@Schema(description = "지금 취소할 수 있는지. 결제 완료·일부 취소이고 취소 규정상 가능한 기간일 때만 true")
		Boolean cancelable,
		@Schema(description = "지금 취소하면 적용되는 수수료율(%). 취소할 수 없으면 null", example = "10")
		Integer currentFeeRate,
		@Schema(description = "공연 연기로 지금 수수료 없이 취소할 수 있을 때만 있고 그 밖은 null", nullable = true)
		PostponeFreeCancel postponeFreeCancel,
		@Schema(description = "결제 제한 시각. 결제 대기(PENDING)일 때만 있고 나머지는 null")
		LocalDateTime expiresAt,
		@Schema(description = "예매한 일시")
		LocalDateTime createdAt,
		@Schema(description = "전체 취소 일시. 전부 취소됐을 때만 있음")
		LocalDateTime canceledAt
	) {

		/**
		 * 공연·회차·좌석·결제·환불은 예매의 읽기 전용 연관에서 꺼낸다. 지연 로딩이라 트랜잭션 안에서 불러야 한다.
		 *
		 * @param quote 지금 취소하면 어떻게 되는지. 예매 취소(BKG-06)와 같은 계산기에서 받는다
		 */
		public static Detail from(Booking booking, List<CancelRule> cancelPolicy, CancelPolicyCalculator.Quote quote) {
			return Detail.builder()
				.bookingId(booking.getId())
				.bookingNo(booking.getBookingNo())
				.status(booking.getStatus())
				.paymentConfirming(hasProcessingPayment(booking))
				.performance(PerformanceInfo.from(booking.getPerformance()))
				.schedule(ScheduleInfo.from(booking.getSchedule()))
				.receiveType(booking.getReceiveType())
				.orderer(new Orderer(booking.getOrdererName(), booking.getOrdererPhone(), booking.getOrdererEmail()))
				.delivery(booking.getReceiveType() == ReceiveMethod.DELIVERY ? Delivery.from(booking) : null)
				.seats(booking.getBookingSeats().stream().map(Seat::from).toList())
				.ticketAmount(booking.getTicketAmount())
				.bookingFeeAmount(booking.getBookingFeeAmount())
				.totalAmount(booking.getTotalAmount())
				.refundedAmount(refundedAmount(booking))
				.payment(approvedPayment(booking))
				.cancelPolicy(cancelPolicy)
				.cancelable(quote.cancelable())
				.currentFeeRate(quote.feeRate())
				.postponeFreeCancel(quote.freePostponement() == null ? null
					: new PostponeFreeCancel(quote.freePostponement().findDeadline()))
				.expiresAt(booking.getStatus() == BookingStatus.PENDING ? booking.getExpiresAt() : null)
				.createdAt(booking.getCreatedAt())
				.canceledAt(booking.getCanceledAt())
				.build();
		}

		/**
		 * 실제로 돌려준 금액. 완료(DONE)된 환불만 더한다. 요청 중·실패한 환불은 아직 돈이 돌아가지 않았다.
		 * 취소한 적이 없으면 0 이다.
		 */
		private static int refundedAmount(Booking booking) {
			return booking.getRefunds().stream()
				.filter(refund -> refund.getStatus() == RefundStatus.DONE)
				.mapToInt(Refund::getAmount)
				.sum();
		}

		/** 승인된 결제 중 가장 최근 것. 결제 대기·만료된 예매처럼 승인된 결제가 없으면 null 이다. */
		private static PaymentInfo approvedPayment(Booking booking) {
			return booking.getPayments().stream()
				.filter(payment -> payment.getStatus().isApproved())
				.max(Comparator.comparing(Payment::getId))
				.map(PaymentInfo::from)
				.orElse(null);
		}
	}

	@Schema(name = "UserBookingPerformance", description = "예매한 공연")
	public record PerformanceInfo(
		Long performanceId,
		@Schema(example = "가상 콘서트")
		String title,
		String posterUrl
	) {

		static PerformanceInfo from(Performance performance) {
			return new PerformanceInfo(performance.getId(), performance.getTitle(), performance.getPosterUrl());
		}
	}

	@Schema(name = "UserBookingSchedule", description = "예매한 회차. 연기되면 바뀐 일시")
	public record ScheduleInfo(
		Long scheduleId,
		LocalDateTime startAt,
		ScheduleStatus status
	) {

		static ScheduleInfo from(PerformanceSchedule schedule) {
			return new ScheduleInfo(schedule.getId(), schedule.getStartAt(), schedule.getStatus());
		}
	}

	@Schema(name = "UserBookingPostponeFreeCancel", description = "공연 연기에 따른 무료 취소")
	public record PostponeFreeCancel(
		@Schema(description = "무료 취소 마감. 일정 미정이면 null(일정 확정 전까지)", nullable = true)
		LocalDateTime until
	) {
	}

	@Schema(name = "UserBookingOrderer", description = "주문자")
	public record Orderer(
		@Schema(example = "홍길동")
		String name,
		@Schema(example = "01012345678")
		String phone,
		@Schema(example = "user@example.com")
		String email
	) {
	}

	@Schema(name = "UserBookingDelivery", description = "배송 정보. 송장은 발송 전이면 null")
	public record Delivery(
		String recipientName,
		String recipientPhone,
		String recipientAddress,
		String carrier,
		String trackingNo
	) {

		static Delivery from(Booking booking) {
			return new Delivery(booking.getRecipientName(), booking.getRecipientPhone(), booking.getRecipientAddress(),
				booking.getCarrier(), booking.getTrackingNo());
		}
	}

	/** 좌석 정보는 예매할 때 복사해 둔 값이라 공연장·등급이 바뀌어도 예매 당시 그대로 보인다. */
	@Schema(name = "UserBookingSeat", description = "예매한 좌석")
	public record Seat(
		Long bookingSeatId,
		@Schema(example = "F2구역")
		String zoneName,
		@Schema(example = "9열")
		String rowLabel,
		@Schema(example = "6")
		String seatNumber,
		@Schema(example = "R")
		String gradeName,
		@Schema(description = "좌석 가격", example = "154000")
		Integer price,
		@Schema(description = "예매 수수료", example = "2000")
		Integer bookingFee,
		@Schema(description = "취소되지 않은 좌석이면 true")
		boolean active,
		LocalDateTime canceledAt,
		@Schema(description = "이 좌석의 취소 수수료. 취소된 좌석만 있음")
		Integer cancelFee
	) {

		static Seat from(BookingSeat seat) {
			return new Seat(seat.getId(), seat.getZoneName(), seat.getRowLabel(), seat.getSeatNumber(),
				seat.getGradeName(), seat.getPrice(), seat.getBookingFee(), seat.isActive(), seat.getCanceledAt(),
				seat.getCancelFee());
		}
	}

	@Schema(name = "UserBookingPayment", description = "승인된 결제")
	public record PaymentInfo(
		Long paymentId,
		@Schema(example = "카드")
		String method,
		@Schema(example = "312000")
		Integer amount,
		@Schema(description = "결제 상태. 환불되면 PARTIAL_CANCELED·CANCELED")
		PaymentStatus status,
		LocalDateTime approvedAt
	) {

		static PaymentInfo from(Payment payment) {
			return new PaymentInfo(payment.getId(), payment.getMethod(), payment.getAmount(), payment.getStatus(),
				payment.getApprovedAt());
		}
	}

	/** 예매할 때 복사해 둔 취소 규정의 한 구간. 스냅샷 JSON 을 그대로 읽으므로 필드 이름이 스냅샷과 같아야 한다. */
	@Schema(name = "UserBookingCancelRule", description = "취소 규정 구간. daysTo 가 null 이면 제한 없음")
	public record CancelRule(
		Integer daysFrom,
		Integer daysTo,
		Integer feeRate,
		boolean cancelable
	) {
	}

	// ---------- 관리자: 목록·상세 ----------

	/** 관리자 예매 목록 항목. 누가(예매자) 어느 사업체 공연을 예매했는지 함께 보여 문의·분쟁 응대에 쓴다. */
	@Builder
	@Schema(name = "AdminBookingSummary", description = "관리자 예매 목록 항목")
	public record AdminSummary(
		@Schema(description = "예매 번호 (내부)")
		Long bookingId,
		@Schema(description = "예매 번호 (사용자에게 보이는 번호)", example = "20261125KCZB03R")
		String bookingNo,
		@Schema(description = "예매 상태")
		BookingStatus status,
		@Schema(description = "예매자 번호")
		Long userId,
		@Schema(description = "주문자 이름")
		String ordererName,
		@Schema(description = "사업체 번호")
		Long businessId,
		@Schema(description = "공연 번호")
		Long performanceId,
		@Schema(description = "공연 제목", example = "가상 콘서트")
		String performanceTitle,
		@Schema(description = "회차 일시. 연기되면 바뀐 일시")
		LocalDateTime scheduleStartAt,
		@Schema(description = "처음 예매한 좌석 수 (취소된 좌석 포함)", example = "2")
		Integer seatCount,
		@Schema(description = "처음 결제 금액 (취소해도 바뀌지 않음)", example = "312000")
		Integer totalAmount,
		@Schema(description = "예매한 일시")
		LocalDateTime createdAt
	) {

		/** 공연·회차·좌석은 예매의 읽기 전용 연관에서 꺼내므로 트랜잭션 안에서 만든다. */
		public static AdminSummary from(Booking booking) {
			return AdminSummary.builder()
				.bookingId(booking.getId())
				.bookingNo(booking.getBookingNo())
				.status(booking.getStatus())
				.userId(booking.getUserId())
				.ordererName(booking.getOrdererName())
				.businessId(booking.getBusinessId())
				.performanceId(booking.getPerformanceId())
				.performanceTitle(booking.getPerformance().getTitle())
				.scheduleStartAt(booking.getSchedule().getStartAt())
				.seatCount(booking.getBookingSeats().size())
				.totalAmount(booking.getTotalAmount())
				.createdAt(booking.getCreatedAt())
				.build();
		}
	}

	/**
	 * 관리자 예매 상세. 예매 내용은 예매자 상세와 같은 모양(결제·환불·취소 규정 포함)을 그대로 쓰고,
	 * 예매자 화면에는 필요 없는 예매자·사업체 번호만 더한다. 같은 내용을 두 벌로 만들면 한쪽만 고쳐질 수 있어서다.
	 */
	@Schema(name = "AdminBookingDetail", description = "관리자 예매 상세")
	public record AdminDetail(
		@Schema(description = "예매자 번호")
		Long userId,
		@Schema(description = "사업체 번호")
		Long businessId,
		@Schema(description = "예매 내용 (예매자 상세와 같은 모양)")
		Detail booking
	) {

		public static AdminDetail of(Booking booking, Detail detail) {
			return new AdminDetail(booking.getUserId(), booking.getBusinessId(), detail);
		}
	}
}
