package com.squirrel.tickting.domain.booking.service;

import com.squirrel.tickting.domain.audit.service.AuditLogCommand;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.domain.audit.type.ActorType;
import com.squirrel.tickting.domain.booking.dto.BookingRequest;
import com.squirrel.tickting.domain.booking.dto.SellerBookingResponse;
import com.squirrel.tickting.domain.booking.dto.BookingProperties;
import com.squirrel.tickting.domain.booking.infra.entity.Booking;
import com.squirrel.tickting.domain.booking.infra.repository.BookingQueryRepository;
import com.squirrel.tickting.domain.booking.infra.repository.BookingRepository;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.booking.type.ReceiveMethod;
import com.squirrel.tickting.domain.performance.infra.repository.PerformanceRepository;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.BookingExceptionCode;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import com.squirrel.tickting.global.exception.code.PerformanceExceptionCode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 판매자의 발송 처리(SLR-40~42). 배송 테이블 없이 예매의 택배사·송장번호·발송 일시에 저장한다.
 * 락은 걸지 않는다. 취소와 겹치면 상태 조건부 UPDATE 가 막고, 송장을 동시에 넣으면 나중 값이 남는다.
 * 남의 공연은 없는 공연과 같은 404 로 예매를 읽기 전에 막는다. 단건은 예매를 사업체 번호로 찾아 확인한다.
 * 송장 저장과 감사 로그는 한 트랜잭션이라 로그를 남기지 못하면 송장도 되돌린다. 값이 그대로인 예매는 남기지 않는다.
 */
@Service
@RequiredArgsConstructor
public class SellerDeliveryService {

	/** 송장 한 건의 변경 전후. 감사 로그에 쓴다. 처음 넣는 것이면 변경 전 두 값이 null 이다. */
	private record TrackingChange(Long bookingId, Long performanceId, String previousCarrier, String previousTrackingNo,
		String carrier, String trackingNo) {

		boolean isChanged() {
			return !carrier.equals(previousCarrier) || !trackingNo.equals(previousTrackingNo);
		}
	}

	private static final Set<BookingStatus> SHIPPABLE = Set.of(BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);

	private final BookingRepository bookingRepository;
	private final BookingQueryRepository bookingQueryRepository;
	private final PerformanceRepository performanceRepository;
	private final AuditLogService auditLogService;
	private final BookingProperties properties;

	/** 배송 대상 목록. scheduleId 가 null 이면 모든 회차다. 다른 공연의 회차 번호면 조건에 걸려 빈 목록이다. */
	@Transactional(readOnly = true)
	public List<SellerBookingResponse.DeliveryTarget> getTargets(Long businessId, Long performanceId, Long scheduleId,
		boolean shipped) {
		ensureMyPerformance(businessId, performanceId);
		return bookingRepository.findDeliveryTargets(performanceId, businessId, scheduleId == null,
				scheduleId == null ? 0 : scheduleId, shipped)
			.stream()
			.map(SellerBookingResponse.DeliveryTarget::from)
			.toList();
	}

	/** 송장 한 건. 남의 예매는 없는 예매와 같은 404 이고, 그 뒤에 배송 예매인지와 상태를 본다. */
	@Transactional
	public SellerBookingResponse.Summary ship(Long businessId, Long actorId, Long bookingId,
		BookingRequest.Tracking request) {
		if (!isCarrier(request.carrier())) {
			throw invalid("carrier: 지원하지 않는 택배사입니다.");
		}
		Booking booking = find(businessId, bookingId);
		BookingExceptionCode rejection = rejection(booking.getReceiveType(), booking.getStatus());
		if (rejection != null) {
			throw new BusinessException(rejection);
		}
		// UPDATE 가 덮어쓰기 전에 읽어 둔다
		TrackingChange change = new TrackingChange(bookingId, booking.getPerformanceId(), booking.getCarrier(),
			booking.getTrackingNo(), request.carrier(), request.trackingNo());
		int updated = bookingRepository.ship(bookingId, businessId, request.carrier(), request.trackingNo(),
			LocalDateTime.now());
		if (updated == 0) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_SHIPPABLE);
		}
		saveHistory(businessId, actorId, change);
		// UPDATE 가 영속성 컨텍스트를 비워서, 다시 읽으면 바뀐 값이다
		return SellerBookingResponse.Summary.from(find(businessId, bookingId));
	}

	/** 일괄 입력에서 요청만 보고 하는 검사. 파일이 잘못된 것이라 전체를 거절한다. DB 를 읽기 전에 한다. */
	private void validate(BookingRequest.TrackingBulk request) {
		int maxSize = properties.delivery().bulkMaxSize();
		if (request.items().size() > maxSize) {
			throw invalid("items: 한 번에 " + maxSize + "건까지 올릴 수 있습니다.");
		}
		Set<String> bookingNos = new HashSet<>();
		for (int row = 0; row < request.items().size(); row++) {
			BookingRequest.TrackingRow item = request.items().get(row);
			if (!isCarrier(item.carrier())) {
				throw invalid("items[" + row + "].carrier: 지원하지 않는 택배사입니다.");
			}
			if (!bookingNos.add(item.bookingNo())) {
				throw invalid("items[" + row + "].bookingNo: 같은 예매 번호가 두 번 들어 있습니다.");
			}
		}
	}

	/**
	 * 송장 일괄 입력. 조회 한 번으로 행마다 가능 여부를 보고, 가능한 행만 UPDATE 한 번으로 반영한다.
	 * 상태 때문에 안 되는 행은 그 행만 실패로 돌려준다. 요청만 보는 검사를 공연 조회보다 먼저 한다. 로그는 바뀐 예매마다 한 줄이다.
	 * shortcut: 로그를 한 줄씩 저장해 상한(1,000건)이면 INSERT 가 1,000번이다, 일괄 입력이 느리면 묶어서 저장한다.
	 */
	@Transactional
	public SellerBookingResponse.ShipmentResult shipAll(Long businessId, Long actorId, Long performanceId,
		BookingRequest.TrackingBulk request) {
		validate(request);
		ensureMyPerformance(businessId, performanceId);
		List<BookingRequest.TrackingRow> items = request.items();
		List<BookingRepository.ShipmentCandidateRow> candidates = bookingRepository.findShipmentCandidates(
			performanceId, businessId, items.stream().map(BookingRequest.TrackingRow::bookingNo).toArray(String[]::new));

		List<BookingExceptionCode> rejections = new ArrayList<>();
		List<BookingRequest.TrackingRow> accepted = new ArrayList<>();
		for (int row = 0; row < items.size(); row++) {
			BookingRepository.ShipmentCandidateRow candidate = candidates.get(row);
			BookingExceptionCode rejection = candidate.getStatus() == null ? BookingExceptionCode.BOOKING_NOT_FOUND
				: rejection(candidate.getReceiveType(), candidate.getStatus());
			rejections.add(rejection);
			if (rejection == null) {
				accepted.add(items.get(row));
			}
		}

		Set<String> shipped = accepted.isEmpty() ? Set.of() : new HashSet<>(bookingRepository.shipAll(performanceId,
			businessId,
			accepted.stream().map(BookingRequest.TrackingRow::bookingNo).toArray(String[]::new),
			accepted.stream().map(BookingRequest.TrackingRow::carrier).toArray(String[]::new),
			accepted.stream().map(BookingRequest.TrackingRow::trackingNo).toArray(String[]::new),
			LocalDateTime.now()));

		List<SellerBookingResponse.ShipmentFailure> failed = new ArrayList<>();
		List<TrackingChange> changes = new ArrayList<>();
		for (int row = 0; row < items.size(); row++) {
			BookingRequest.TrackingRow item = items.get(row);
			String bookingNo = item.bookingNo();
			if (shipped.contains(bookingNo)) {
				BookingRepository.ShipmentCandidateRow previous = candidates.get(row);
				changes.add(new TrackingChange(previous.getBookingId(), performanceId, previous.getCarrier(),
					previous.getTrackingNo(), item.carrier(), item.trackingNo()));
				continue;
			}
			// 조회 때는 가능했는데 UPDATE 에서 빠졌으면 그사이 취소된 것이다
			BookingExceptionCode code = rejections.get(row) == null ? BookingExceptionCode.BOOKING_NOT_SHIPPABLE
				: rejections.get(row);
			failed.add(SellerBookingResponse.ShipmentFailure.of(row, bookingNo, code));
		}
		changes.forEach(change -> saveHistory(businessId, actorId, change));
		return new SellerBookingResponse.ShipmentResult(items.size(), shipped.size(), failed);
	}

	/** 남의 공연은 없는 공연과 같은 404 다. */
	private void ensureMyPerformance(Long businessId, Long performanceId) {
		performanceRepository.findByIdAndBusinessId(performanceId, businessId)
			.orElseThrow(() -> new BusinessException(PerformanceExceptionCode.PERFORMANCE_NOT_FOUND));
	}

	private void saveHistory(Long businessId, Long actorId, TrackingChange change) {
		if (!change.isChanged()) {
			return;
		}
		auditLogService.saveHistory(AuditLogCommand.builder()
			.actorType(ActorType.SELLER)
			.actorId(actorId)
			.businessId(businessId)
			.targetType("BOOKING")
			.targetId(change.bookingId())
			.action("SHIP")
			.before(trackingValues(change.performanceId(), change.previousCarrier(), change.previousTrackingNo()))
			.after(trackingValues(change.performanceId(), change.carrier(), change.trackingNo()))
			.build());
	}

	/** 처음 넣는 송장은 변경 전 값이 null 이라 Map.of 를 쓰지 않는다. */
	private static Map<String, Object> trackingValues(Long performanceId, String carrier, String trackingNo) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("performanceId", performanceId);
		values.put("carrier", carrier);
		values.put("trackingNo", trackingNo);
		return values;
	}

	/** 발송할 수 없는 이유. 보낼 수 있으면 null. UPDATE 의 WHERE 조건과 같아야 한다. */
	private static BookingExceptionCode rejection(ReceiveMethod receiveType, BookingStatus status) {
		if (receiveType != ReceiveMethod.DELIVERY) {
			return BookingExceptionCode.NOT_DELIVERY_BOOKING;
		}
		return SHIPPABLE.contains(status) ? null : BookingExceptionCode.BOOKING_NOT_SHIPPABLE;
	}

	private Booking find(Long businessId, Long bookingId) {
		return bookingQueryRepository.findByIdAndBusinessId(bookingId, businessId)
			.orElseThrow(() -> new BusinessException(BookingExceptionCode.BOOKING_NOT_FOUND));
	}

	private boolean isCarrier(String code) {
		return properties.delivery().carriers().stream().anyMatch(carrier -> carrier.code().equals(code));
	}

	private static BusinessException invalid(String message) {
		return new BusinessException(CommonExceptionCode.INVALID_INPUT, message);
	}
}
