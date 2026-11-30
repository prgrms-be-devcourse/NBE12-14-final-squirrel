package com.squirrel.tickting.domain.booking.facade;

import com.squirrel.tickting.domain.audit.service.AuditLogCommand;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.domain.audit.type.ActorType;
import com.squirrel.tickting.domain.booking.dto.BookingRequest;
import com.squirrel.tickting.domain.booking.dto.SellerBookingResponse;
import com.squirrel.tickting.domain.booking.service.SellerDeliveryService;
import com.squirrel.tickting.domain.performance.service.SellerPerformanceService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 발송 처리(SLR-40~42). 공연 도메인(내 공연인가), 예매 도메인(발송), 감사 로그를 엮는다.
 * "남의 공연이면 예매를 읽기 전에 404"라는 다른 도메인의 확인이 먼저 필요해서 공연 확인을 파사드에서 한다.
 * 공연의 사업체는 바뀌지 않고 예매 쿼리도 사업체 번호로 거르므로, 공연 확인은 트랜잭션 밖에서 한다.
 * 송장 저장과 감사 로그는 한 트랜잭션이라 로그를 남기지 못하면 송장도 되돌린다. 값이 그대로인 예매는 남기지 않는다.
 */
@Component
@RequiredArgsConstructor
public class SellerDeliveryFacade {

	private final SellerPerformanceService sellerPerformanceService;
	private final SellerDeliveryService sellerDeliveryService;
	private final AuditLogService auditLogService;
	private final TransactionTemplate transactionTemplate;

	public List<SellerBookingResponse.DeliveryTarget> getTargets(Long businessId, Long performanceId, Long scheduleId,
		boolean shipped) {
		sellerPerformanceService.getMinePerformance(businessId, performanceId);
		return sellerDeliveryService.getTargets(businessId, performanceId, scheduleId, shipped);
	}

	public SellerBookingResponse.Summary ship(Long businessId, Long actorId, Long bookingId,
		BookingRequest.Tracking request) {
		return transactionTemplate.execute(status -> {
			SellerDeliveryService.Shipment shipment = sellerDeliveryService.ship(businessId, bookingId, request);
			saveHistory(businessId, actorId, shipment.change());
			return shipment.response();
		});
	}

	/**
	 * 요청만 보는 검사를 공연 조회보다 먼저 한다. 로그는 바뀐 예매마다 한 줄이다.
	 * shortcut: 로그를 한 줄씩 저장해 상한(1,000건)이면 INSERT 가 1,000번이다, 일괄 입력이 느리면 묶어서 저장한다.
	 */
	public SellerBookingResponse.ShipmentResult shipAll(Long businessId, Long actorId, Long performanceId,
		BookingRequest.TrackingBulk request) {
		sellerDeliveryService.validate(request);
		sellerPerformanceService.getMinePerformance(businessId, performanceId);
		return transactionTemplate.execute(status -> {
			SellerDeliveryService.BulkShipment shipment = sellerDeliveryService.shipAll(businessId, performanceId,
				request);
			shipment.changes().forEach(change -> saveHistory(businessId, actorId, change));
			return shipment.response();
		});
	}

	private void saveHistory(Long businessId, Long actorId, SellerDeliveryService.TrackingChange change) {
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
}
