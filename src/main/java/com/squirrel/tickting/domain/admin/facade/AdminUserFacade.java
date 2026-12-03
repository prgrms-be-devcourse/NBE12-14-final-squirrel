package com.squirrel.tickting.domain.admin.facade;

import com.squirrel.tickting.domain.admin.dto.AdminUserRequest;
import com.squirrel.tickting.domain.admin.dto.AdminUserResponse;
import com.squirrel.tickting.domain.audit.service.AuditLogCommand;
import com.squirrel.tickting.domain.audit.service.AuditLogService;
import com.squirrel.tickting.domain.audit.type.ActorType;
import com.squirrel.tickting.domain.auth.mail.EmailSender.SuspensionRefund;
import com.squirrel.tickting.domain.auth.mail.EmailSender.SuspensionShipped;
import com.squirrel.tickting.domain.booking.facade.BookingCancelFacade;
import com.squirrel.tickting.domain.booking.facade.BookingCancelFacade.AdminRefund;
import com.squirrel.tickting.domain.booking.infra.entity.Booking;
import com.squirrel.tickting.domain.booking.service.UserBookingService;
import com.squirrel.tickting.domain.payment.type.RefundStatus;
import com.squirrel.tickting.domain.user.infra.entity.UserMember;
import com.squirrel.tickting.domain.user.service.UserMemberService;
import com.squirrel.tickting.domain.user.type.UserStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.UserExceptionCode;
import com.squirrel.tickting.global.lock.DistributedLockExecutor;
import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.SessionAuthenticator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 관리자의 회원 정지·해제·영향 미리보기(ADM-20~22). 회원·예매·결제(환불)·감사 로그·세션을 엮는다.
 *
 * 정지는 환불이 모두 끝난 뒤에만 한다. 환불은 예매마다 토스를 부르는 일이라 한 트랜잭션으로 묶을 수 없고, 정지를 먼저 하면
 * 환불이 실패했을 때 정지된 회원의 돈이 남는다. 순서는 아래와 같다.
 *   1. 회원 락(user-suspend:{번호}, 기다리지 않는다) 안에서 막는 사유와 환불 대상을 확인한다.
 *   2. 예매마다 전액 환불한다. (BookingCancelFacade.cancelByAdmin: 예매 락 + 트랜잭션, 트랜잭션 밖 토스 호출)
 *   3. 환불이 모두 DONE 이면 막는 사유를 다시 확인하고 한 트랜잭션에서 정지와 감사 로그를 남긴다.
 *   4. 커밋 뒤에 세션을 끊고 메일을 접수한다.
 * 같은 회원의 정지·해제가 겹치면 두 번째 요청은 락을 못 잡아 409 다. 락을 쥔 사이 새 좌석 점유가 끼어드는 것은 막지 않는다.
 * (예매 흐름에 회원 락·쿼리를 더하지 않으려는 선택이고, doc/seller-progress.md "DB 관련 TODO"에 남겼다)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminUserFacade {

	private static final String TARGET_USER = "USER";

	private final UserMemberService userMemberService;
	private final UserBookingService userBookingService;
	private final BookingCancelFacade bookingCancelFacade;
	private final AuditLogService auditLogService;
	private final DistributedLockExecutor lockExecutor;
	private final TransactionTemplate transactionTemplate;
	private final SessionAuthenticator sessionAuthenticator;
	private final UserSuspensionNotifier notifier;

	/** 지금 정지하면 무엇이 환불되고 무엇이 정지를 막는지 보여 준다. 읽기만 한다. */
	public AdminUserResponse.SuspendImpact getImpact(Long userId) {
		return transactionTemplate.execute(status -> {
			UserMember user = userMemberService.getMe(userId);
			LocalDateTime now = LocalDateTime.now();
			List<Booking> candidates = userBookingService.findSuspendCandidates(userId, now);
			List<AdminUserResponse.RefundTarget> targets = candidates.stream()
				.filter(booking -> booking.getShippedAt() == null)
				.map(booking -> new AdminUserResponse.RefundTarget(booking.getId(), booking.getBookingNo(),
					booking.getPerformance().getTitle(), booking.getSchedule().getStartAt(),
					userBookingService.activeSeatCount(booking), userBookingService.remainingPaidAmount(booking)))
				.toList();
			return new AdminUserResponse.SuspendImpact(user.getId(), user.getEmail(), user.getName(),
				user.getNickname(), user.getStatus(), targets,
				targets.stream().mapToInt(AdminUserResponse.RefundTarget::refundAmount).sum(),
				userBookingService.findUnexpiredPending(userId, now).stream()
					.map(booking -> new AdminUserResponse.PendingBooking(booking.getId(), booking.getExpiresAt()))
					.toList(),
				userBookingService.findScheduleCancelRefunding(userId).stream()
					.map(booking -> new AdminUserResponse.ScheduleCancelRefundBooking(booking.getId(),
						userBookingService.scheduleCancelRefundStatus(booking)))
					.toList(),
				shipped(candidates).stream()
					.map(booking -> new AdminUserResponse.ShippedBooking(booking.getId(),
						booking.getPerformance().getTitle(), booking.getSchedule().getStartAt()))
					.toList());
		});
	}

	/**
	 * 회원을 정지한다. 검사 순서: 요청 형식(DB 전) → 회원 404 → 락 409(COMMON004) → 이미 정지 409 → 결제 대기 409 → 취소 회차 환불 중 409
	 * → 환불 확인 없음 409 → 예매별 전액 환불. 환불이 하나라도 DONE 이 아니면 정지하지 않고 status 가 ACTIVE 인 결과를 돌려준다.
	 * 쓰기가 일어나는 락 안에서는 요청 스레드가 환불 수만큼 토스를 기다린다. (회원 한 명의 진행 중 예매 수만큼이다)
	 */
	public AdminUserResponse.Suspended suspend(Long adminId, Long userId, AdminUserRequest.Suspend request,
		HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		userMemberService.getMe(userId);
		SuspendOutcome outcome = lockExecutor.execute(List.of(lockName(userId)), Duration.ZERO,
			() -> suspendLocked(adminId, userId, request));
		if (outcome.suspendedAt() != null) {
			// 끊는 일이 실패해도 정지는 이미 됐다. 로그인과 점유는 상태로 막힌다.
			sessionAuthenticator.revokeAllSessions(AccountType.USER, userId, httpRequest, httpResponse);
			notifier.suspended(userId, outcome.email(), outcome.suspendedAt(), outcome.refundedMail(),
				outcome.shippedMail());
		}
		return outcome.response();
	}

	/** 정지한 시각은 정지했을 때만 값이 있다. */
	private record SuspendOutcome(AdminUserResponse.Suspended response, String email, LocalDateTime suspendedAt,
								  List<SuspensionRefund> refundedMail, List<SuspensionShipped> shippedMail) {
	}

	private record Candidate(Long bookingId, String bookingNo, String performanceTitle, LocalDateTime scheduleStartAt) {
	}

	private record Precheck(String email, List<Candidate> refundables, List<Candidate> shipped) {
	}

	private SuspendOutcome suspendLocked(Long adminId, Long userId, AdminUserRequest.Suspend request) {
		Precheck precheck = transactionTemplate.execute(status -> precheck(userId, request));
		List<Long> shippedIds = precheck.shipped().stream().map(Candidate::bookingId).toList();

		List<AdminUserResponse.Refund> refunds = new ArrayList<>();
		List<SuspensionRefund> refundedMail = new ArrayList<>();
		boolean allDone = true;
		for (Candidate candidate : precheck.refundables()) {
			try {
				Optional<AdminRefund> refund = bookingCancelFacade.cancelByAdmin(candidate.bookingId());
				if (refund.isPresent()) {
					AdminRefund value = refund.get();
					refunds.add(new AdminUserResponse.Refund(candidate.bookingId(), value.refundId(), value.amount(),
						value.status()));
					if (value.status() == RefundStatus.DONE) {
						refundedMail.add(new SuspensionRefund(candidate.bookingNo(), candidate.performanceTitle(),
							candidate.scheduleStartAt(), value.seatCount(), value.amount(), LocalDateTime.now()));
					} else {
						allDone = false;
					}
				}
			} catch (RuntimeException e) {
				// 예매 하나의 실패가 다른 예매의 환불을 막지 않는다. 취소되지 않은 예매라 재호출하면 다시 시도된다.
				log.warn("회원 정지의 환불 대상 예매를 취소하지 못했다. 예매 번호: {}", candidate.bookingId(), e);
				refunds.add(new AdminUserResponse.Refund(candidate.bookingId(), null, null, RefundStatus.FAILED));
				allDone = false;
			}
		}
		if (!allDone) {
			return new SuspendOutcome(new AdminUserResponse.Suspended(userId, UserStatus.ACTIVE, refunds, shippedIds),
				precheck.email(), null, List.of(), List.of());
		}

		List<Long> refundedIds = refunds.stream().map(AdminUserResponse.Refund::bookingId).toList();
		LocalDateTime suspendedAt = transactionTemplate.execute(status -> {
			LocalDateTime now = LocalDateTime.now();
			requireNoBlockers(userId, now);
			requireNoRefundTargets(userId, now);
			userMemberService.suspend(userId, request.reason(), now);
			saveHistory(adminId, userId, "SUSPEND", Map.of("status", UserStatus.ACTIVE),
				Map.of("status", UserStatus.SUSPENDED, "reason", request.reason(), "refundedBookingIds", refundedIds));
			return now;
		});
		List<SuspensionShipped> shippedMail = precheck.shipped().stream()
			.map(candidate -> new SuspensionShipped(candidate.bookingNo(), candidate.performanceTitle(),
				candidate.scheduleStartAt()))
			.toList();
		return new SuspendOutcome(new AdminUserResponse.Suspended(userId, UserStatus.SUSPENDED, refunds, shippedIds),
			precheck.email(), suspendedAt, refundedMail, shippedMail);
	}

	private Precheck precheck(Long userId, AdminUserRequest.Suspend request) {
		UserMember user = userMemberService.getMe(userId);
		if (user.getStatus() == UserStatus.SUSPENDED) {
			throw new BusinessException(UserExceptionCode.ALREADY_SUSPENDED);
		}
		LocalDateTime now = LocalDateTime.now();
		requireNoBlockers(userId, now);
		List<Booking> candidates = userBookingService.findSuspendCandidates(userId, now);
		List<Candidate> refundables = candidates.stream()
			.filter(booking -> booking.getShippedAt() == null)
			.map(AdminUserFacade::candidate)
			.toList();
		if (!refundables.isEmpty() && !Boolean.TRUE.equals(request.refundBookings())) {
			throw new BusinessException(UserExceptionCode.SUSPEND_REFUND_NOT_CONFIRMED);
		}
		return new Precheck(user.getEmail(), refundables, shipped(candidates).stream().map(AdminUserFacade::candidate).toList());
	}

	/** 결제 대기와 취소 회차 환불 중은 정지를 막는다. 결제 대기가 먼저다. (사용자가 기다리면 풀리는 쪽) */
	private void requireNoBlockers(Long userId, LocalDateTime now) {
		if (!userBookingService.findUnexpiredPending(userId, now).isEmpty()) {
			throw new BusinessException(UserExceptionCode.SUSPEND_PENDING_BOOKING);
		}
		if (!userBookingService.findScheduleCancelRefunding(userId).isEmpty()) {
			throw new BusinessException(UserExceptionCode.SUSPEND_SCHEDULE_CANCEL_REFUNDING);
		}
	}

	/** 환불이 끝난 뒤에 환불할 예매가 새로 보이면(락 사이에 점유가 끼어듦) 정지하지 않고 다시 확인하게 한다. */
	private void requireNoRefundTargets(Long userId, LocalDateTime now) {
		if (userBookingService.findSuspendCandidates(userId, now).stream().anyMatch(booking -> booking.getShippedAt() == null)) {
			throw new BusinessException(UserExceptionCode.SUSPEND_REFUND_NOT_CONFIRMED);
		}
	}

	/**
	 * 정지를 푼다. 검사 순서: 요청 형식 → 회원 404 → 락 409 → 정지 상태가 아님 409. 환불한 예매는 되돌리지 않는다.
	 */
	public AdminUserResponse.Unsuspended unsuspend(Long adminId, Long userId, AdminUserRequest.Unsuspend request) {
		userMemberService.getMe(userId);
		String email = lockExecutor.execute(List.of(lockName(userId)), Duration.ZERO,
			() -> transactionTemplate.execute(status -> {
				// 일괄 UPDATE 가 읽어 둔 엔티티를 바꾸지 않으므로, 감사 로그에 쓸 값은 바꾸기 전에 읽는다.
				UserMember user = userMemberService.getMe(userId);
				Map<String, Object> before = new LinkedHashMap<>();
				before.put("status", user.getStatus());
				before.put("suspendedAt", user.getSuspendedAt());
				before.put("suspendReason", user.getSuspendReason());
				userMemberService.unsuspend(userId, LocalDateTime.now());
				saveHistory(adminId, userId, "UNSUSPEND", before,
					Map.of("status", UserStatus.ACTIVE, "reason", request.reason()));
				return user.getEmail();
			}));
		notifier.unsuspended(userId, email);
		return new AdminUserResponse.Unsuspended(userId, UserStatus.ACTIVE);
	}

	private static List<Booking> shipped(List<Booking> candidates) {
		return candidates.stream().filter(booking -> booking.getShippedAt() != null).toList();
	}

	private static Candidate candidate(Booking booking) {
		return new Candidate(booking.getId(), booking.getBookingNo(), booking.getPerformance().getTitle(),
			booking.getSchedule().getStartAt());
	}

	private static String lockName(Long userId) {
		return "user-suspend:" + userId;
	}

	private void saveHistory(Long adminId, Long userId, String action, Object before, Object after) {
		auditLogService.saveHistory(AuditLogCommand.builder()
			.actorType(ActorType.ADMIN)
			.actorId(adminId)
			.targetType(TARGET_USER)
			.targetId(userId)
			.action(action)
			.before(before)
			.after(after)
			.build());
	}
}
