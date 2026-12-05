package com.squirrel.tickting.domain.inquiry.service;

import com.squirrel.tickting.domain.booking.infra.repository.BookingRepository;
import com.squirrel.tickting.domain.inquiry.dto.SellerInquiryRequest;
import com.squirrel.tickting.domain.inquiry.dto.SellerInquiryResponse;
import com.squirrel.tickting.domain.inquiry.dto.UserInquiryRequest;
import com.squirrel.tickting.domain.inquiry.dto.UserInquiryResponse;
import com.squirrel.tickting.domain.inquiry.infra.entity.Inquiry;
import com.squirrel.tickting.domain.inquiry.infra.entity.InquiryHistory;
import com.squirrel.tickting.domain.inquiry.infra.repository.InquiryHistoryRepository;
import com.squirrel.tickting.domain.inquiry.infra.repository.InquiryRepository;
import com.squirrel.tickting.domain.inquiry.type.InquiryAction;
import com.squirrel.tickting.domain.inquiry.type.InquiryCategory;
import com.squirrel.tickting.domain.inquiry.type.InquiryStatus;
import com.squirrel.tickting.domain.seller.infra.entity.SellerMember;
import com.squirrel.tickting.domain.seller.infra.repository.SellerMemberRepository;
import com.squirrel.tickting.domain.user.infra.entity.UserMember;
import com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.BookingExceptionCode;
import com.squirrel.tickting.global.exception.code.InquiryExceptionCode;
import com.squirrel.tickting.global.exception.code.SellerExceptionCode;
import com.squirrel.tickting.global.exception.code.UserExceptionCode;
import com.squirrel.tickting.global.security.AccountType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.BiFunction;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 문의와 이력은 같은 도메인이라 한 트랜잭션으로 저장한다. "내 것인가"는 작성자 종류 + 번호를 조회 조건에 넣어서 거른다. */
@Service
@RequiredArgsConstructor
public class InquiryService {

	/** 같은 시각이면 번호가 큰 쪽이 먼저라 페이지를 넘겨도 순서가 바뀌지 않는다. */
	private static final Sort LATEST = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));

	private static final List<AccountType> AUTHOR_TYPES = List.of(AccountType.USER, AccountType.SELLER);

	private final InquiryRepository inquiryRepository;
	private final InquiryHistoryRepository inquiryHistoryRepository;
	private final BookingRepository bookingRepository;
	private final UserMemberRepository userMemberRepository;
	private final SellerMemberRepository sellerMemberRepository;

	public List<UserInquiryResponse.Category> getCategories(AccountType accountType) {
		return InquiryCategory.allowedFor(accountType).stream().map(UserInquiryResponse.Category::from).toList();
	}

	/**
	 * 예매를 골랐다면 내 예매여야 한다. 상태는 따지지 않는다. 취소·만료된 예매에 대한 문의가 오히려 많기 때문이다.
	 * 작성자 이름·이메일은 문의에 복사해 둔다. 탈퇴한 회원은 404 다.
	 */
	@Transactional
	public UserInquiryResponse.Created createForUser(Long userId, UserInquiryRequest.Create request) {
		ensureMyBooking(userId, request.bookingId());
		UserMember user = userMemberRepository.findByIdAndDeletedAtIsNull(userId)
			.orElseThrow(() -> new BusinessException(UserExceptionCode.USER_NOT_FOUND));
		Inquiry inquiry = create(Inquiry.builder()
			.authorType(AccountType.USER)
			.authorId(userId)
			.authorName(user.getName())
			.authorEmail(user.getEmail())
			.category(request.category())
			.bookingId(request.bookingId())
			.title(request.title().strip())
			.content(request.content().strip())
			.imageUrls(toImageUrls(request.images())));
		return UserInquiryResponse.Created.from(inquiry);
	}

	/** 같은 사업체의 대표·담당자가 함께 보도록 사업체 번호를 남기고 예매는 연결하지 않는다. 작성자 이름·이메일은 문의에 복사해 둔다. */
	@Transactional
	public UserInquiryResponse.Created createForSeller(Long memberId, Long businessId,
		SellerInquiryRequest.Create request) {
		SellerMember member = sellerMemberRepository.findByIdAndBusinessIdAndDeletedAtIsNull(memberId, businessId)
			.orElseThrow(() -> new BusinessException(SellerExceptionCode.MEMBER_NOT_FOUND));
		Inquiry inquiry = create(Inquiry.builder()
			.authorType(AccountType.SELLER)
			.authorId(memberId)
			.businessId(businessId)
			.authorName(member.getName())
			.authorEmail(member.getEmail())
			.category(request.category())
			.title(request.title().strip())
			.content(request.content().strip())
			.imageUrls(toImageUrls(request.images())));
		return UserInquiryResponse.Created.from(inquiry);
	}

	@Transactional(readOnly = true)
	public Page<UserInquiryResponse.Summary> getMyInquiries(Long userId, Pageable pageable) {
		return inquiryRepository.findByAuthorIdAndAuthorTypeAndDeletedAtIsNull(userId, AccountType.USER, latest(pageable))
			.map(UserInquiryResponse.Summary::from);
	}

	@Transactional(readOnly = true)
	public UserInquiryResponse.Detail getMyInquiry(Long userId, Long inquiryId) {
		return UserInquiryResponse.Detail.from(findMine(AccountType.USER, userId, inquiryId));
	}

	/** 대표·담당자 누가 썼든 같은 사업체면 모두 보인다. 항목은 문의 행의 값(작성 때 복사한 이름 포함)만 써서 목록·개수 쿼리 두 번으로 끝난다. */
	@Transactional(readOnly = true)
	public Page<SellerInquiryResponse.Summary> getBusinessInquiries(Long businessId, Pageable pageable) {
		return inquiryRepository.findByBusinessIdAndDeletedAtIsNull(businessId, latest(pageable))
			.map(SellerInquiryResponse.Summary::from);
	}

	@Transactional(readOnly = true)
	public SellerInquiryResponse.Detail getBusinessInquiry(Long businessId, Long inquiryId) {
		Inquiry inquiry = inquiryRepository.findByIdAndBusinessIdAndDeletedAtIsNull(inquiryId, businessId)
			.orElseThrow(() -> new BusinessException(InquiryExceptionCode.INQUIRY_NOT_FOUND));
		return SellerInquiryResponse.Detail.from(inquiry);
	}

	/** 수정도 작성과 같이, 예매를 골랐다면 내 예매여야 한다. 답변 대기인지는 update 가 확인한다. */
	@Transactional
	public UserInquiryResponse.Detail updateForUser(Long userId, Long inquiryId, UserInquiryRequest.Update request) {
		ensureMyBooking(userId, request.bookingId());
		Inquiry changed = update(AccountType.USER, userId, inquiryId, request.category(), request.bookingId(),
			request.title(), request.content(), request.images());
		return UserInquiryResponse.Detail.from(changed);
	}

	/** 남의 예매·없는 예매는 같은 404 로 답해서 번호가 있는지 알려주지 않는다. */
	private void ensureMyBooking(Long userId, Long bookingId) {
		if (bookingId != null) {
			bookingRepository.findByIdAndUserId(bookingId, userId)
				.orElseThrow(() -> new BusinessException(BookingExceptionCode.BOOKING_NOT_FOUND));
		}
	}

	/** 소프트 삭제. 지우기 직전 내용을 삭제 이력(DELETED)으로 남긴다. */
	@Transactional
	public void deleteForUser(Long userId, Long inquiryId) {
		delete(AccountType.USER, userId, inquiryId);
	}

	/** 보기는 사업체 단위, 고치기는 작성자 본인이라 같은 사업체라도 다른 계정이 쓴 문의는 404 다. */
	@Transactional
	public SellerInquiryResponse.Detail updateForSeller(Long memberId, Long inquiryId,
		SellerInquiryRequest.Update request) {
		Inquiry changed = update(AccountType.SELLER, memberId, inquiryId, request.category(), null, request.title(),
			request.content(), request.images());
		return SellerInquiryResponse.Detail.from(changed);
	}

	@Transactional
	public void deleteForSeller(Long memberId, Long inquiryId) {
		delete(AccountType.SELLER, memberId, inquiryId);
	}

	/** 목록 항목은 문의 행의 값(작성 때 복사한 이름·이메일 포함)만 써서 연관을 읽지 않는다. 그래서 쿼리는 목록·개수 두 번이다. deleted 면 삭제된 문의만 준다. */
	@Transactional(readOnly = true)
	public Page<Inquiry> searchForAdmin(AccountType authorType, InquiryStatus status, boolean deleted,
		Pageable pageable) {
		List<AccountType> authorTypes = authorType == null ? AUTHOR_TYPES : List.of(authorType);
		List<InquiryStatus> statuses = status == null ? List.of(InquiryStatus.values()) : List.of(status);
		Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), LATEST);
		return deleted
			? inquiryRepository.findByAuthorTypeInAndStatusInAndDeletedAtIsNotNull(authorTypes, statuses, sorted)
			: inquiryRepository.findByAuthorTypeInAndStatusInAndDeletedAtIsNull(authorTypes, statuses, sorted);
	}

	/** 삭제된 문의도 준다(분쟁 확인용). 응답에 예매(읽기 전용 연관)를 꺼내므로 호출한 쪽이 넘긴 변환을 트랜잭션 안에서 부른다. (서비스가 관리자 DTO 를 몰라도 되게) */
	@Transactional(readOnly = true)
	public <T> T getForAdmin(Long inquiryId, BiFunction<Inquiry, List<InquiryHistory>, T> mapper) {
		Inquiry inquiry = inquiryRepository.findById(inquiryId)
			.orElseThrow(() -> new BusinessException(InquiryExceptionCode.INQUIRY_NOT_FOUND));
		return mapper.apply(inquiry, inquiryHistoryRepository.findByInquiryIdOrderByIdAsc(inquiryId));
	}

	/** 답변은 하나뿐이라 고치거나 지울 수 없다. 상태를 먼저 확인한 뒤 같은 조건의 UPDATE 로 한 번 더 막고, 그 사이 작성자가 고치거나 지웠거나 다른 관리자가 먼저 답했으면 409 다. 답변 이력(ANSWERED)에는 그 순간의 문의 내용과 답변을 함께 남긴다. */
	@Transactional
	public <T> T answer(Long adminId, Long inquiryId, String answer,
		BiFunction<Inquiry, List<InquiryHistory>, T> mapper) {
		Inquiry inquiry = inquiryRepository.findByIdAndDeletedAtIsNull(inquiryId)
			.orElseThrow(() -> new BusinessException(InquiryExceptionCode.INQUIRY_NOT_FOUND));
		if (inquiry.getStatus() != InquiryStatus.WAITING) {
			throw new BusinessException(InquiryExceptionCode.INQUIRY_NOT_ANSWERABLE);
		}

		if (inquiryRepository.answerIfWaiting(inquiryId, answer.strip(), adminId, LocalDateTime.now()) == 0) {
			throw new BusinessException(InquiryExceptionCode.INQUIRY_NOT_ANSWERABLE);
		}

		// 조건부 UPDATE 가 영속성 컨텍스트를 비워서 답변이 달린 값을 다시 읽는다
		Inquiry answered = inquiryRepository.findById(inquiryId).orElseThrow();
		recordHistory(answered, AccountType.ADMIN, adminId, InquiryAction.ANSWERED);
		return mapper.apply(answered, inquiryHistoryRepository.findByInquiryIdOrderByIdAsc(inquiryId));
	}

	/** 작성자마다 다른 값(사업체, 예매)은 호출한 쪽이 builder 에 채워 넘겨서, 작성 규칙은 여기 한 곳에만 둔다. */
	private Inquiry create(Inquiry.InquiryBuilder draft) {
		Inquiry inquiry = draft.status(InquiryStatus.WAITING).build();
		ensureCategoryAllowed(inquiry.getAuthorType(), inquiry.getCategory());

		inquiryRepository.save(inquiry);
		recordHistory(inquiry, inquiry.getAuthorType(), inquiry.getAuthorId(), InquiryAction.CREATED);
		return inquiry;
	}

	/** 상태를 먼저 확인한 뒤 같은 조건의 UPDATE 로 한 번 더 막는다. 그 사이 답변(또는 삭제)이 먼저 끝나면 바뀐 행이 0이라 409 다. */
	private Inquiry update(AccountType authorType, Long authorId, Long inquiryId, InquiryCategory category,
		Long bookingId, String title, String content, List<UserInquiryRequest.Image> images) {
		ensureCategoryAllowed(authorType, category);
		ensureWaiting(findMine(authorType, authorId, inquiryId));

		int updated = inquiryRepository.updateIfWaiting(inquiryId, category, bookingId, title.strip(), content.strip(),
			toImageUrls(images), LocalDateTime.now());
		if (updated == 0) {
			throw new BusinessException(InquiryExceptionCode.INQUIRY_ALREADY_ANSWERED);
		}

		// 조건부 UPDATE 가 영속성 컨텍스트를 비워서 바뀐 값을 다시 읽는다
		Inquiry changed = findMine(authorType, authorId, inquiryId);
		recordHistory(changed, authorType, authorId, InquiryAction.UPDATED);
		return changed;
	}

	private void delete(AccountType authorType, Long authorId, Long inquiryId) {
		Inquiry inquiry = findMine(authorType, authorId, inquiryId);
		ensureWaiting(inquiry);

		if (inquiryRepository.deleteIfWaiting(inquiryId, LocalDateTime.now()) == 0) {
			// 동시에 지운 요청이나 답변이 먼저 끝났다
			throw new BusinessException(InquiryExceptionCode.INQUIRY_ALREADY_ANSWERED);
		}
		recordHistory(inquiry, authorType, authorId, InquiryAction.DELETED);
	}

	/** 화면만 막으면 API 를 직접 부르는 요청이 다른 계정의 유형(예: 예매자가 정산)으로 쓸 수 있어서 서버에서도 막는다. */
	private void ensureCategoryAllowed(AccountType authorType, InquiryCategory category) {
		if (!category.isAllowedFor(authorType)) {
			throw new BusinessException(InquiryExceptionCode.CATEGORY_NOT_ALLOWED);
		}
	}

	/** 작성자 종류를 함께 거르는 이유는 예매자와 판매자 번호가 겹칠 수 있어서다. */
	private Inquiry findMine(AccountType authorType, Long authorId, Long inquiryId) {
		return inquiryRepository
			.findByIdAndAuthorTypeAndAuthorIdAndDeletedAtIsNull(inquiryId, authorType, authorId)
			.orElseThrow(() -> new BusinessException(InquiryExceptionCode.INQUIRY_NOT_FOUND));
	}

	/** 클라이언트가 보낸 정렬은 쓰지 않고 페이지 번호와 크기만 쓴다. */
	private Pageable latest(Pageable pageable) {
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), LATEST);
	}

	/** 답변이 끝난 문의는 그 답변이 어떤 내용에 대한 것인지가 흐려지지 않게 고치거나 지울 수 없다. */
	private void ensureWaiting(Inquiry inquiry) {
		if (inquiry.getStatus() != InquiryStatus.WAITING) {
			throw new BusinessException(InquiryExceptionCode.INQUIRY_ALREADY_ANSWERED);
		}
	}

	private List<String> toImageUrls(List<UserInquiryRequest.Image> images) {
		return images == null ? List.of() : images.stream().map(UserInquiryRequest.Image::url).toList();
	}

	private void recordHistory(Inquiry inquiry, AccountType actorType, Long actorId, InquiryAction action) {
		inquiryHistoryRepository.save(InquiryHistory.builder()
			.inquiryId(inquiry.getId())
			.actorType(actorType)
			.actorId(actorId)
			.action(action)
			.title(inquiry.getTitle())
			.content(inquiry.getContent())
			.imageUrls(inquiry.getImageUrls())
			.answer(inquiry.getAnswer())
			.build());
	}
}
