package com.squirrel.tickting.domain.booking.service;

import com.squirrel.tickting.domain.booking.dto.BookingCommand;
import com.squirrel.tickting.domain.booking.dto.BookingCommand.Scope;
import com.squirrel.tickting.domain.booking.dto.BookingRequest;
import com.squirrel.tickting.domain.booking.dto.BookingResponse;
import com.squirrel.tickting.domain.booking.infra.entity.Booking;
import com.squirrel.tickting.domain.booking.infra.entity.BookingSeat;
import com.squirrel.tickting.domain.booking.infra.repository.BookingQueryRepository;
import com.squirrel.tickting.domain.booking.infra.repository.BookingRepository;
import com.squirrel.tickting.domain.booking.infra.repository.BookingSeatRepository;
import com.squirrel.tickting.domain.booking.type.BookingStatus;
import com.squirrel.tickting.domain.booking.type.ReceiveMethod;
import com.squirrel.tickting.domain.performance.infra.entity.PerformanceSchedule;
import com.squirrel.tickting.domain.performance.type.ScheduleStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.BookingExceptionCode;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 결제 전까지의 예매(생성, 결제 연동, 만료)와 예매 조회(예매자·판매자·관리자 목록·상세).
 * 다른 도메인(결제·공연·회원)이 빌려 쓰는 조회도 여기 있다. 결제 뒤의 취소는 {@link BookingCancelService}가 맡는다.
 * 목록·상세는 역할마다 API 주소와 응답 모양은 다르고 찾는 방법만 여기서 한 번 쓴다.
 * 누구의 예매까지 보이는지는 컨트롤러가 토큰으로 만든 BookingCommand.Scope 로 정한다. 남의 예매는 없는 예매와 같은 404 다.
 */
@Service
@RequiredArgsConstructor
public class BookingService {

	/** 전체 취소·만료는 좌석을 돌려줬으므로 뺀다. */
	private static final List<BookingStatus> OCCUPYING_STATUSES =
		List.of(BookingStatus.PENDING, BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);
	private static final List<BookingStatus> PAID_STATUSES =
		List.of(BookingStatus.PAID, BookingStatus.PARTIAL_CANCELED);

	private static final String BOOKING_NO_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
	private static final int BOOKING_NO_RANDOM_LENGTH = 7;
	private static final DateTimeFormatter BOOKING_NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
	private static final SecureRandom RANDOM = new SecureRandom();

	/** 예매자 목록에 보이는 상태. 만료(EXPIRED)는 돈이 나가지 않은 무효 예매라 내역에서 빼고, 골라도 400 이다. */
	private static final Set<BookingStatus> USER_VISIBLE = EnumSet.of(BookingStatus.PENDING, BookingStatus.PAID,
		BookingStatus.PARTIAL_CANCELED, BookingStatus.CANCELED);

	/** 판매자가 상태를 고르지 않았을 때: 남은 표가 있는 예매. 현장 확인·배송·응대에 남은 표가 없는 예매는 필요 없다. */
	private static final Set<BookingStatus> SELLER_DEFAULT = EnumSet.of(BookingStatus.PAID,
		BookingStatus.PARTIAL_CANCELED);

	/** 날짜를 비웠을 때의 구간. null 을 넘기지 않으려고 서비스가 생기기 전과 아주 먼 뒤로 채운다. */
	private static final LocalDate MIN_DATE = LocalDate.of(2000, 1, 1);
	private static final LocalDate MAX_DATE = LocalDate.of(9999, 12, 31);

	private final BookingRepository bookingRepository;
	private final BookingSeatRepository bookingSeatRepository;
	private final ObjectMapper objectMapper;
	private final BookingQueryRepository bookingQueryRepository;
	private final CancelPolicyCalculator cancelPolicyCalculator;

	/** 분산락(사용자·공연) 안에서 불러야 동시에 들어온 두 요청이 같은 값을 보고 함께 통과하지 않는다. */
	@Transactional(readOnly = true)
	public long countActiveSeats(Long userId, Long performanceId) {
		return bookingSeatRepository.countActiveByUserAndPerformance(userId, performanceId);
	}

	/** 결제 제한 시각이 지났어도 만료 처리 전의 결제 대기 예매는 센다. (줄이지 못하는 쪽이 안전하다) */
	@Transactional(readOnly = true)
	public boolean existsOccupying(Long performanceId) {
		return bookingRepository.existsByPerformanceIdAndStatusIn(performanceId, OCCUPYING_STATUSES);
	}

	/** existsOccupying 과 달리 전체 취소도 센다. 취소한 예매의 내역에도 지금 일시가 보이기 때문이다. */
	@Transactional(readOnly = true)
	public boolean existsNotExpired(Long scheduleId) {
		return bookingRepository.existsByScheduleIdAndStatusNot(scheduleId, BookingStatus.EXPIRED);
	}

	@Transactional(readOnly = true)
	public long countRefundTargets(Collection<Long> scheduleIds) {
		return bookingRepository.countByScheduleIdInAndStatusIn(scheduleIds, PAID_STATUSES);
	}

	@Transactional(readOnly = true)
	public List<BookingRepository.PerformanceBookingCount> countByPerformance(Collection<Long> scheduleIds) {
		return bookingRepository.countByPerformance(scheduleIds);
	}

	/** 없거나 남의 예매면 같은 404 다. 제한 시각이 지난 예매는 스케줄러가 정리하기 전이라도 여기서 막는다. */
	@Transactional
	public Booking getPayable(Long userId, Long bookingId, LocalDateTime now) {
		Booking booking = bookingRepository.findByIdAndUserId(bookingId, userId)
			.orElseThrow(() -> new BusinessException(BookingExceptionCode.BOOKING_NOT_FOUND));
		if (booking.getStatus() != BookingStatus.PENDING || !booking.getExpiresAt().isAfter(now)) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_PAYABLE);
		}
		return booking;
	}

	/**
	 * 판매자가 취소·중지·연기한 회차에는 돈이 들어오면 안 된다. 중지와 연기가 겹치면 연기를 먼저 알린다. (연기 전에 만든 예매는 재개해도 결제할 수 없다)
	 * 회차와 연기 이력을 지연 로딩으로 읽어서 호출한 쪽의 트랜잭션 안에서 부른다.
	 */
	@Transactional(readOnly = true)
	public void validateSchedulePayable(Booking booking) {
		PerformanceSchedule schedule = booking.getSchedule();
		if (schedule.getStatus() == ScheduleStatus.CANCELED) {
			throw new BusinessException(BookingExceptionCode.BOOKING_NOT_PAYABLE, "취소된 회차라 결제할 수 없습니다.");
		}
		boolean bookedBeforePostponement = schedule.findLatestPostponement()
			.filter(latest -> latest.isAnnouncedAfter(booking.getCreatedAt()))
			.isPresent();
		if (schedule.getStatus() == ScheduleStatus.POSTPONED || bookedBeforePostponement) {
			throw new BusinessException(BookingExceptionCode.SCHEDULE_POSTPONED,
				"공연 일정이 바뀌어 결제할 수 없습니다. 바뀐 일정을 확인한 뒤 다시 예매해 주세요.");
		}
		if (schedule.getStatus() == ScheduleStatus.PAUSED) {
			throw new BusinessException(BookingExceptionCode.SCHEDULE_SALE_PAUSED, "판매가 일시 중지된 회차라 결제할 수 없습니다.");
		}
	}

	@Transactional(readOnly = true)
	public Optional<Booking> findMine(Long userId, Long bookingId) {
		return bookingRepository.findByIdAndUserId(bookingId, userId);
	}

	@Transactional(readOnly = true)
	public List<Long> findActiveScheduleSeatIds(Long bookingId) {
		return bookingSeatRepository.findActiveScheduleSeatIds(List.of(bookingId));
	}

	@Transactional
	public void extendExpiry(Booking booking, LocalDateTime expiresAt) {
		booking.extendExpiry(expiresAt);
	}

	/**
	 * PAID 로 못 바꾸면 토스에서는 결제됐는데 예매가 어긋난 것이다.
	 * 호출한 쪽의 트랜잭션을 되돌려 결제를 PROCESSING 으로 남기고 스케줄러가 확정하게 한다.
	 */
	@Transactional
	public Booking markPaid(Long bookingId, LocalDateTime now) {
		if (bookingRepository.markPaid(bookingId, now) != 1) {
			throw new IllegalStateException("결제 대기 예매가 아니어서 결제 완료로 바꾸지 못했다. 예매 번호: " + bookingId);
		}
		return bookingRepository.findById(bookingId).orElseThrow();
	}

	@Transactional
	public void applyReceiveInfo(Booking booking, ReceiveMethod receiveType, String recipientName,
		String recipientPhone, String recipientAddress) {
		booking.changeReceiveInfo(receiveType, recipientName, recipientPhone, recipientAddress);
	}

	@Transactional(readOnly = true)
	public long countSeats(Long bookingId) {
		return bookingSeatRepository.countByBookingId(bookingId);
	}

	/**
	 * 예매 행은 트랜잭션이 끝날 때까지 잠기고, 다른 서버는 잠긴 행을 건너뛴다.
	 * 좌석 도메인 상태(HELD)는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려줘서 파사드가 같은 트랜잭션에서 되돌린다.
	 * @param excludedBookingIds 결제 결과를 아직 모르는 예매는 만료하지 않는다
	 */
	@Transactional
	public List<Long> expireOverdue(LocalDateTime now, int batchSize, Collection<Long> excludedBookingIds) {
		List<Long> bookingIds = excludedBookingIds.isEmpty()
			? bookingRepository.lockOverdueIds(now, batchSize)
			: bookingRepository.lockOverdueIdsExcluding(now, excludedBookingIds, batchSize);
		if (bookingIds.isEmpty()) {
			return List.of();
		}
		bookingRepository.markExpired(bookingIds, now);
		List<Long> scheduleSeatIds = bookingSeatRepository.findActiveScheduleSeatIds(bookingIds);
		bookingSeatRepository.deactivateByBookingIds(bookingIds);
		return scheduleSeatIds;
	}

	@Transactional(readOnly = true)
	public Booking getById(Long bookingId) {
		return bookingRepository.findById(bookingId)
			.orElseThrow(() -> new IllegalStateException("예매가 없다. 예매 번호: " + bookingId));
	}

	/** 좌석 도메인 상태는 바꾸지 않고 되돌릴 판매 좌석 번호만 돌려준다. 결제 대기가 아니면 아무것도 하지 않는다. */
	@Transactional
	public List<Long> expire(Long bookingId, LocalDateTime now) {
		if (bookingRepository.markExpired(List.of(bookingId), now) == 0) {
			return List.of();
		}
		List<Long> scheduleSeatIds = bookingSeatRepository.findActiveScheduleSeatIds(List.of(bookingId));
		bookingSeatRepository.deactivateByBookingIds(List.of(bookingId));
		return scheduleSeatIds;
	}

	/** 만료(EXPIRED) 예매만 바꾼다. 좌석은 만료될 때 이미 풀려서 다시 건드리지 않는다. */
	@Transactional
	public void cancelExpired(Long bookingId, LocalDateTime now) {
		bookingRepository.markExpiredAsCanceled(bookingId, now);
	}

	/** 좌석 점유와 같은 트랜잭션에서 불러야 "점유는 됐는데 예매는 없는" 좌석이 생기지 않는다. 예매번호 중복·활성 좌석 중복은 DB UNIQUE 인덱스가 막는다. */
	@Transactional
	public BookingResponse.Created create(BookingCommand.Create command) {
		int ticketAmount = command.seats().stream().mapToInt(BookingCommand.Create.SeatLine::price).sum();
		int bookingFeeAmount = command.bookingFee() * command.seats().size();

		Booking booking = bookingRepository.save(Booking.builder()
			.bookingNo(nextBookingNo(command.today()))
			.userId(command.userId())
			.scheduleId(command.scheduleId())
			.performanceId(command.performanceId())
			.businessId(command.businessId())
			.status(BookingStatus.PENDING)
			.receiveType(command.receiveMethod())
			.ordererName(command.ordererName())
			.ordererPhone(command.ordererPhone())
			.ordererEmail(command.ordererEmail())
			.ticketAmount(ticketAmount)
			.bookingFeeAmount(bookingFeeAmount)
			.totalAmount(ticketAmount + bookingFeeAmount)
			.cancelPolicySnapshot(objectMapper.writeValueAsString(command.cancelRules()))
			.expiresAt(command.expiresAt())
			.build());

		List<BookingSeat> seats = bookingSeatRepository.saveAll(command.seats().stream()
			.map(line -> BookingSeat.builder()
				.bookingId(booking.getId())
				.scheduleSeatId(line.scheduleSeatId())
				.zoneName(line.zoneName())
				.rowLabel(line.rowLabel())
				.seatNumber(line.seatNumber())
				.gradeName(line.gradeName())
				.price(line.price())
				.bookingFee(command.bookingFee())
				.active(true)
				.build())
			.toList());
		return BookingResponse.Created.from(booking, seats);
	}

	/**
	 * 사용자에게 보이는 예매번호. 날짜(yyyyMMdd) + 영문 대문자·숫자 7자리다. (예: 20261109KCZB03R)
	 * 순서대로 늘어나는 번호는 예매 건수를 짐작하게 하고 남의 번호를 추측하기 쉬워서 무작위로 만든다.
	 * 겹치면 UNIQUE 인덱스(uq_booking_no)가 막는다. 겹칠 확률이 아주 낮아서 다시 만드는 코드는 두지 않는다.
	 */
	private static String nextBookingNo(LocalDate today) {
		StringBuilder number = new StringBuilder(BOOKING_NO_DATE.format(today));
		for (int i = 0; i < BOOKING_NO_RANDOM_LENGTH; i++) {
			number.append(BOOKING_NO_CHARS.charAt(RANDOM.nextInt(BOOKING_NO_CHARS.length())));
		}
		return number.toString();
	}

	// ---------- 조회: 예매자·판매자·관리자 ----------

	/**
	 * 예매 목록. 정렬은 최신 예매순으로 고정하고, pageable 은 페이지 번호와 크기만 쓴다.
	 * 시작 날짜가 끝 날짜보다 늦거나 예매자가 볼 수 없는 상태를 고르면 400 이다.
	 */
	@Transactional(readOnly = true)
	public <T> Page<T> search(Scope scope, BookingRequest.Search request, Pageable pageable,
		Function<Booking, T> toItem) {
		Collection<BookingStatus> statuses = statuses(scope, request.status());
		LocalDate fromDate = request.from() == null ? MIN_DATE : request.from();
		LocalDate toDate = request.to() == null ? MAX_DATE : request.to();
		if (fromDate.isAfter(toDate)) {
			throw new BusinessException(CommonExceptionCode.INVALID_INPUT);
		}
		LocalDateTime from = fromDate.atStartOfDay();
		LocalDateTime to = toDate.plusDays(1).atStartOfDay();
		String title = titlePattern(request.title());
		Pageable page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());

		Page<Booking> bookings = switch (scope) {
			case Scope.OfUser user ->
				bookingQueryRepository.searchOfUser(user.userId(), statuses, from, to, title, page);
			case Scope.OfBusiness business ->
				bookingQueryRepository.searchOfBusiness(business.businessId(), statuses, from, to, title, page);
			case Scope.All all -> title.isEmpty() && statuses.size() == BookingStatus.values().length
				? bookingQueryRepository.searchAllByPeriod(from, to, page)
				: bookingQueryRepository.searchAll(statuses, from, to, title, page);
		};
		return bookings.map(toItem);
	}

	/** 예매 하나. 상태와 상관없이 찾는다. (결제 화면이 결제 대기 예매를 읽는다) */
	@Transactional(readOnly = true)
	public <T> T getDetail(Scope scope, Long bookingId, Function<Booking, T> toDetail) {
		return toDetail.apply(find(scope, bookingId));
	}

	/**
	 * 결제·환불·취소 규정까지 담은 예매 하나. 예매자 상세와 관리자 상세가 쓴다.
	 * 취소 가능 여부·지금 수수료율은 예매 취소와 같은 계산기에서 받아, 화면에 보인 수수료와 실제 환불이 어긋나지 않는다.
	 */
	@Transactional(readOnly = true)
	public <T> T getFullDetail(Scope scope, Long bookingId,
		BiFunction<Booking, BookingResponse.Detail, T> toDetail) {
		Booking booking = find(scope, bookingId);
		CancelPolicyCalculator.Quote quote = cancelPolicyCalculator.quote(booking, LocalDateTime.now());
		BookingResponse.Detail detail = BookingResponse.Detail.from(booking, readCancelPolicy(booking), quote);
		return toDetail.apply(booking, detail);
	}

	private Booking find(Scope scope, Long bookingId) {
		return (switch (scope) {
			case Scope.OfUser user -> bookingQueryRepository.findByIdAndUserId(bookingId, user.userId());
			case Scope.OfBusiness business ->
				bookingQueryRepository.findByIdAndBusinessId(bookingId, business.businessId());
			case Scope.All all -> bookingQueryRepository.findById(bookingId);
		}).orElseThrow(() -> new BusinessException(BookingExceptionCode.BOOKING_NOT_FOUND));
	}

	/** 고른 상태가 없으면 역할별 기본 상태. 예매자는 보이는 상태 밖을 고르면 400 이다. */
	private static Collection<BookingStatus> statuses(Scope scope, List<BookingStatus> requested) {
		boolean empty = requested == null || requested.isEmpty();
		return switch (scope) {
			case Scope.OfUser user -> {
				if (empty) {
					yield USER_VISIBLE;
				}
				if (!USER_VISIBLE.containsAll(requested)) {
					throw new BusinessException(CommonExceptionCode.INVALID_INPUT);
				}
				yield EnumSet.copyOf(requested);
			}
			case Scope.OfBusiness business -> empty ? SELLER_DEFAULT : EnumSet.copyOf(requested);
			case Scope.All all -> empty ? EnumSet.allOf(BookingStatus.class) : EnumSet.copyOf(requested);
		};
	}

	/** 제목 부분 일치용 LIKE 패턴. 사용자가 넣은 %·_ 가 와일드카드로 쓰이지 않게 '!' 로 이스케이프한다. 비우면 빈 문자열. */
	private static String titlePattern(String title) {
		if (title == null || title.isBlank()) {
			return "";
		}
		String escaped = title.strip().toLowerCase(Locale.ROOT)
			.replace("!", "!!")
			.replace("%", "!%")
			.replace("_", "!_");
		return "%" + escaped + "%";
	}

	/** 예매할 때 복사해 둔 취소 규정 구간. 공연에서 먼 구간부터(daysFrom 큰 순) 돌려준다. */
	private List<BookingResponse.CancelRule> readCancelPolicy(Booking booking) {
		BookingResponse.CancelRule[] rules =
			objectMapper.readValue(booking.getCancelPolicySnapshot(), BookingResponse.CancelRule[].class);
		return Arrays.stream(rules)
			.sorted(Comparator.comparing(BookingResponse.CancelRule::daysFrom).reversed())
			.toList();
	}
}
