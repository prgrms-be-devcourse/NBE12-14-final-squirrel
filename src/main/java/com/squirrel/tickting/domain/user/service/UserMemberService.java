package com.squirrel.tickting.domain.user.service;

import com.squirrel.tickting.domain.user.dto.UserRequest;
import com.squirrel.tickting.domain.user.infra.entity.UserMember;
import com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository;
import com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository.UserListRow;
import com.squirrel.tickting.domain.user.type.UserStatus;
import com.squirrel.tickting.global.exception.BusinessException;
import com.squirrel.tickting.global.exception.code.AuthExceptionCode;
import com.squirrel.tickting.global.exception.code.CommonExceptionCode;
import com.squirrel.tickting.global.exception.code.UserExceptionCode;
import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import com.squirrel.tickting.global.security.PasswordVerifier;
import com.squirrel.tickting.global.util.EmailUtil;
import java.time.LocalDateTime;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 예매자 계정만 다룬다. 약관·토큰처럼 다른 도메인이 얽히는 흐름은 AuthFacade 가 이어 준다.
 */
@Service
@RequiredArgsConstructor
public class UserMemberService {

	private static final int MAX_EMAIL_LENGTH = 255;
	/** shortcut: 골뱅이 앞뒤에 글자가 있는지만 본다. 검색 조건이라 틀린 형식은 어차피 결과가 없고, 가입 검증(@Email)과 똑같이 맞출 필요가 생기면 그때 바꾼다. */
	private static final Pattern SIMPLE_EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+");

	private final UserMemberRepository userMemberRepository;
	private final PasswordEncoder passwordEncoder;
	private final PasswordVerifier passwordVerifier;

	/**
	 * 예매자를 만든다. 이메일 중복이면 BusinessException. 호출한 쪽의 트랜잭션에 참여한다.
	 * 동시 요청이 이 확인을 함께 통과하면 DB 의 UNIQUE 인덱스가 막고, GlobalExceptionHandler 가 같은 에러로 바꿔 준다.
	 */
	@Transactional
	public UserMember create(String rawEmail, String rawPassword, String passwordConfirm, String nickname, String name,
		String phone, LocalDateTime emailVerifiedAt) {
		// DB 조회가 필요 없는 검사라 이메일 중복 확인보다 먼저 한다
		if (!rawPassword.equals(passwordConfirm)) {
			throw new BusinessException(AuthExceptionCode.PASSWORD_CONFIRM_MISMATCH);
		}
		String email = EmailUtil.normalize(rawEmail);

		if (userMemberRepository.existsByEmailAndDeletedAtIsNull(email)) {
			throw new BusinessException(UserExceptionCode.EMAIL_DUPLICATED);
		}

		return userMemberRepository.save(UserMember.builder()
			.email(email)
			.password(passwordEncoder.encode(rawPassword))
			.name(name)
			.nickname(nickname.trim())
			.phone(phone)
			.status(UserStatus.ACTIVE)
			.emailVerifiedAt(emailVerifiedAt)
			.build());
	}

	/**
	 * 이메일·비밀번호 로그인. 어느 쪽이 틀렸는지는 알려 주지 않는다.
	 * 트랜잭션을 걸지 않는다. 걸면 BCrypt 비교(수십 ms, 로그인이 몰리면 수 초) 동안 DB 연결을 쥐고 있어서 풀이 바닥나고 다른 API 까지 멈춘다.
	 * 조회는 쿼리 하나이고 연관을 꺼내지 않아서 트랜잭션이 없어도 결과가 같다. 여기에 쓰기를 넣으려면 그 부분만 트랜잭션으로 묶는다. (트랜잭션 밖에서 바꾼 값은 저장되지 않는다)
	 */
	public CustomUserDetails login(String rawEmail, String rawPassword) {
		UserMember user = userMemberRepository.findByEmailAndDeletedAtIsNull(EmailUtil.normalize(rawEmail))
			.orElse(null);

		if (!passwordVerifier.matches(rawPassword, user == null ? null : user.getPassword())) {
			throw new BusinessException(AuthExceptionCode.INVALID_CREDENTIALS);
		}
		requireActive(user);
		return toAccount(user);
	}

	/**
	 * 로그인한 예매자 본인의 정보. 탈퇴한 회원이면 USER_NOT_FOUND.
	 * 정지(SUSPENDED)된 회원은 막지 않는다. 자기 정보를 읽기만 하는 것이라 위험하지 않고, 로그인과 토큰 재발급에서 이미 막힌다.
	 */
	@Transactional(readOnly = true)
	public UserMember getMe(Long userId) {
		return userMemberRepository.findByIdAndDeletedAtIsNull(userId)
			.orElseThrow(() -> new BusinessException(UserExceptionCode.USER_NOT_FOUND));
	}

	/**
	 * 내 정보 수정. 닉네임·휴대폰·프로필 이미지를 받은 값으로 통째로 바꾼다. 탈퇴한 회원이면 USER_NOT_FOUND.
	 * 바뀐 값은 변경 감지로 저장되고, 수정 일시(updated_at)는 Auditing 이 커밋할 때 채운다.
	 * 정지된 회원도 막지 않는다. 모두 다시 고칠 수 있는 값이고, 로그인과 재발급에서 이미 막힌다.
	 * 지난 예매의 주문자 이름·연락처는 예매할 때 따로 저장한 값이라 바뀌지 않는다.
	 */
	@Transactional
	public UserMember updateMe(Long userId, UserRequest.UpdateMe request) {
		UserMember user = getMe(userId);
		user.updateProfile(request.nickname(), request.phone(), request.profileImg());
		return user;
	}

	/** 탈퇴. 개인정보를 지우고 탈퇴 시각을 남긴다. 이미 탈퇴했으면 USER_NOT_FOUND. 진행 중인 예매 확인은 파사드가 먼저 한다. */
	@Transactional
	public void withdraw(Long userId) {
		getMe(userId).withdraw();
	}

	/**
	 * 가입 전 이메일 인증번호를 보내도 되는 이메일인지 확인한다. 이미 가입한(탈퇴하지 않은) 이메일이면 EMAIL_DUPLICATED.
	 * 가입 API 의 중복 확인과 같은 기준이다. 가입한 이메일로 번호를 보내 봐야 가입할 수 없어서 미리 막는다.
	 */
	@Transactional(readOnly = true)
	public void requireEmailNotTaken(String normalizedEmail) {
		if (userMemberRepository.existsByEmailAndDeletedAtIsNull(normalizedEmail)) {
			throw new BusinessException(UserExceptionCode.EMAIL_DUPLICATED);
		}
	}

	/**
	 * 비밀번호 재설정 메일을 받을 수 있는 회원을 읽는다. 탈퇴했거나 없으면 PASSWORD_RESET_EMAIL_NOT_FOUND.
	 * 정지(SUSPENDED) 회원도 허용한다. 비밀번호만 바꿀 수 있고 로그인 차단은 로그인이 그대로 맡는다.
	 */
	@Transactional(readOnly = true)
	public UserMember getPasswordResetTarget(String rawEmail) {
		return userMemberRepository.findByEmailAndDeletedAtIsNull(EmailUtil.normalize(rawEmail))
			.orElseThrow(() -> new BusinessException(AuthExceptionCode.PASSWORD_RESET_EMAIL_NOT_FOUND,
				"예매자 계정으로 가입된 이메일이 아닙니다."));
	}

	/**
	 * 비밀번호를 새로 정하고, 알림 메일을 보낼 가입 이메일을 돌려준다. 그 사이 탈퇴했으면 PASSWORD_RESET_TOKEN_INVALID.
	 * 트랜잭션을 열지 않는다. 해시 계산(BCrypt)이 오래 걸려서, 열면 그동안 DB 연결을 쥐고 있게 된다. UPDATE 하나만 짧게 트랜잭션이다.
	 */
	public String resetPassword(Long userId, String rawPassword, LocalDateTime now) {
		UserMember user = userMemberRepository.findByIdAndDeletedAtIsNull(userId)
			.orElseThrow(() -> new BusinessException(AuthExceptionCode.PASSWORD_RESET_TOKEN_INVALID));
		if (userMemberRepository.updatePassword(userId, passwordEncoder.encode(rawPassword), now) == 0) {
			throw new BusinessException(AuthExceptionCode.PASSWORD_RESET_TOKEN_INVALID);
		}
		return user.getEmail();
	}

	/**
	 * 로그인한 회원의 비밀번호를 바꾼다. 현재 비밀번호 확인은 파사드가 먼저 하고, 그때 읽은 해시를 넘긴다.
	 * 그 사이 비밀번호가 바뀌었거나 탈퇴했으면 CURRENT_PASSWORD_MISMATCH. 트랜잭션을 열지 않는 이유는 resetPassword 와 같다.
	 */
	public void changePassword(Long userId, String currentHash, String rawPassword, LocalDateTime now) {
		if (userMemberRepository.updatePasswordIfUnchanged(userId, currentHash, passwordEncoder.encode(rawPassword), now) == 0) {
			throw new BusinessException(AuthExceptionCode.CURRENT_PASSWORD_MISMATCH);
		}
	}

	/**
	 * 관리자 회원 목록. 탈퇴한 회원은 뺀다. 이메일은 정확히 같은 것만(소문자로 비교)이고 형식이 맞지 않으면 400 이다.
	 * 이메일·상태가 비어 있으면(null, 빈 문자열) 그 조건은 쓰지 않고, 둘 다 주면 둘 다 맞는 회원만 나온다.
	 * 정렬은 쿼리에 고정되어 있어서 pageable 에는 정렬을 넣지 않는다.
	 */
	@Transactional(readOnly = true)
	public Page<UserListRow> search(String rawEmail, UserStatus status, Pageable pageable) {
		String email = rawEmail == null || rawEmail.isBlank() ? null : EmailUtil.normalize(rawEmail);
		if (email == null) {
			return status == null ? userMemberRepository.findList(pageable)
				: userMemberRepository.findListByStatus(status, pageable);
		}
		if (email.length() > MAX_EMAIL_LENGTH || !SIMPLE_EMAIL.matcher(email).matches()) {
			throw new BusinessException(CommonExceptionCode.INVALID_INPUT);
		}
		return status == null ? userMemberRepository.findListByEmail(email, pageable)
			: userMemberRepository.findListByEmailAndStatus(email, status, pageable);
	}

	/**
	 * 정지한다. 사용 중인 회원만 바뀌는 조건부 UPDATE 라서 이미 정지됐으면 ALREADY_SUSPENDED 다. 호출한 쪽의 트랜잭션에 참여한다.
	 * 일괄 UPDATE 라서 이미 읽어 둔 엔티티에는 반영되지 않는다.
	 */
	@Transactional
	public void suspend(Long userId, String reason, LocalDateTime now) {
		if (userMemberRepository.suspend(userId, reason, now) == 0) {
			throw new BusinessException(UserExceptionCode.ALREADY_SUSPENDED);
		}
	}

	/** 정지를 푼다. 정지된 회원이 아니면 NOT_SUSPENDED 다. 호출한 쪽의 트랜잭션에 참여한다. */
	@Transactional
	public void unsuspend(Long userId, LocalDateTime now) {
		if (userMemberRepository.unsuspend(userId, now) == 0) {
			throw new BusinessException(UserExceptionCode.NOT_SUSPENDED);
		}
	}

	public CustomUserDetails toAccount(UserMember user) {
		return new CustomUserDetails(user.getId(), AccountType.USER, null, null);
	}

	private void requireActive(UserMember user) {
		if (!user.isActive()) {
			throw new BusinessException(AuthExceptionCode.ACCOUNT_DISABLED);
		}
	}
}
