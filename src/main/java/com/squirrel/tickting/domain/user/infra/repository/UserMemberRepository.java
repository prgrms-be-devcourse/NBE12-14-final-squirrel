package com.squirrel.tickting.domain.user.infra.repository;

import com.squirrel.tickting.domain.user.infra.entity.UserMember;
import com.squirrel.tickting.domain.user.type.UserStatus;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserMemberRepository extends JpaRepository<UserMember, Long> {

	Optional<UserMember> findByEmailAndDeletedAtIsNull(String email);

	Optional<UserMember> findByIdAndDeletedAtIsNull(Long id);

	boolean existsByEmailAndDeletedAtIsNull(String email);

	/**
	 * 비밀번호 재설정. 탈퇴하지 않은 회원만 바꾸는 조건부 UPDATE 다. 엔티티를 읽어 고치면 같은 순간의 탈퇴(비밀번호를 지움)를 덮어써서
	 * 탈퇴한 회원에게 진짜 비밀번호가 남을 수 있어서 DB 에서 조건을 걸어 바꾼다. 바뀐 행 수를 돌려준다. (0 이면 그 사이 탈퇴한 회원)
	 * 해시 계산(수십 ms)을 마친 뒤에 부르고 DB 연결은 이 UPDATE 하나 동안만 쥐려고 호출하는 서비스는 트랜잭션을 열지 않는다.
	 */
	@Transactional
	@Modifying
	@Query("""
		UPDATE UserMember u
		SET u.password = :password, u.updatedAt = :now
		WHERE u.id = :id AND u.deletedAt IS NULL
		""")
	int updatePassword(@Param("id") Long id, @Param("password") String password, @Param("now") LocalDateTime now);

	/**
	 * 로그인한 상태의 비밀번호 변경. 확인에 쓴 해시가 그대로일 때만 바꾸는 조건부 UPDATE 다. 같은 계정을 동시에 바꾸면 한 요청만 1행을 얻는다.
	 * 0 이면 그 사이 다른 변경·재설정이나 탈퇴가 먼저 된 것이다. (트랜잭션은 이 UPDATE 하나 동안만 연다)
	 */
	@Transactional
	@Modifying
	@Query("""
		UPDATE UserMember u
		SET u.password = :newPassword, u.updatedAt = :now
		WHERE u.id = :id AND u.password = :oldPassword AND u.deletedAt IS NULL
		""")
	int updatePasswordIfUnchanged(@Param("id") Long id, @Param("oldPassword") String oldPassword,
		@Param("newPassword") String newPassword, @Param("now") LocalDateTime now);

	/**
	 * 정지. 사용 중인 회원만 바꾸는 조건부 UPDATE 다. 두 관리자가 동시에 정지해도 한 요청만 1행을 얻고, 0 이면 이미 정지됐거나 그 사이 탈퇴한 것이다.
	 * 상태와 사유·시각을 한 문장으로 바꿔야 CHECK(ck_user_member_suspension)를 지킨다.
	 */
	@Modifying
	@Query("""
		UPDATE UserMember u
		SET u.status = com.squirrel.tickting.domain.user.type.UserStatus.SUSPENDED,
		    u.suspendedAt = :now, u.suspendReason = :reason, u.updatedAt = :now
		WHERE u.id = :id AND u.status = com.squirrel.tickting.domain.user.type.UserStatus.ACTIVE AND u.deletedAt IS NULL
		""")
	int suspend(@Param("id") Long id, @Param("reason") String reason, @Param("now") LocalDateTime now);

	/** 정지 해제. 정지된 회원만 바꾸는 조건부 UPDATE 이고, 0 이면 정지 상태가 아니거나 탈퇴한 것이다. */
	@Modifying
	@Query("""
		UPDATE UserMember u
		SET u.status = com.squirrel.tickting.domain.user.type.UserStatus.ACTIVE,
		    u.suspendedAt = NULL, u.suspendReason = NULL, u.updatedAt = :now
		WHERE u.id = :id AND u.status = com.squirrel.tickting.domain.user.type.UserStatus.SUSPENDED AND u.deletedAt IS NULL
		""")
	int unsuspend(@Param("id") Long id, @Param("now") LocalDateTime now);

	/**
	 * 관리자 회원 목록. 탈퇴한 회원은 뺀다. 정렬은 가입 순서(id)의 역순으로 고정한다. (id 는 가입할 때 늘어나서 최근 가입이 먼저고, 순서가 겹치지 않는다)
	 * 조건 조합마다 메서드를 나눈 이유: ":x IS NULL OR ..." 로 합치면 PostgreSQL 이 조건마다 맞는 인덱스를 고르지 못한다.
	 * 검색 조건이 없으면 PK 를 거꾸로 읽는다. 읽을 컬럼은 비밀번호·휴대폰을 뺀 목록 항목만 가져온다.
	 */
	@Query(value = """
		SELECT new com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository$UserListRow(
		       u.id, u.email, u.name, u.nickname, u.status, u.createdAt, u.suspendedAt, u.suspendReason)
		FROM UserMember u
		WHERE u.deletedAt IS NULL
		ORDER BY u.id DESC
		""",
		countQuery = "SELECT COUNT(u) FROM UserMember u WHERE u.deletedAt IS NULL")
	Page<UserListRow> findList(Pageable pageable);

	/**
	 * 상태로 거른 목록. 상태 전용 인덱스가 없어 PK 를 거꾸로 읽으며 조건을 거른다. 정지 회원은 드물어서 한 페이지를 채우려고
	 * 많이 읽을 수 있고, 회원이 크게 늘면 (status, id DESC) 인덱스가 필요하다. (doc/seller-progress.md "DB 관련 TODO")
	 */
	@Query(value = """
		SELECT new com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository$UserListRow(
		       u.id, u.email, u.name, u.nickname, u.status, u.createdAt, u.suspendedAt, u.suspendReason)
		FROM UserMember u
		WHERE u.status = :status AND u.deletedAt IS NULL
		ORDER BY u.id DESC
		""",
		countQuery = "SELECT COUNT(u) FROM UserMember u WHERE u.status = :status AND u.deletedAt IS NULL")
	Page<UserListRow> findListByStatus(@Param("status") UserStatus status, Pageable pageable);

	/**
	 * 이메일이 정확히 같은 회원. uq_user_email (email) WHERE deleted_at IS NULL 을 그대로 탄다. 이메일은 소문자로 저장되어 호출하는 쪽이 소문자로 넘긴다.
	 * 결과가 최대 1행이라 정렬은 의미가 없지만 같은 모양의 응답을 위해 Page 로 받는다.
	 */
	@Query(value = """
		SELECT new com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository$UserListRow(
		       u.id, u.email, u.name, u.nickname, u.status, u.createdAt, u.suspendedAt, u.suspendReason)
		FROM UserMember u
		WHERE u.email = :email AND u.deletedAt IS NULL
		ORDER BY u.id DESC
		""",
		countQuery = "SELECT COUNT(u) FROM UserMember u WHERE u.email = :email AND u.deletedAt IS NULL")
	Page<UserListRow> findListByEmail(@Param("email") String email, Pageable pageable);

	/** 이메일과 상태를 모두 준 경우. uq_user_email 로 한 행을 찾고 상태는 그 행에서 거른다. */
	@Query(value = """
		SELECT new com.squirrel.tickting.domain.user.infra.repository.UserMemberRepository$UserListRow(
		       u.id, u.email, u.name, u.nickname, u.status, u.createdAt, u.suspendedAt, u.suspendReason)
		FROM UserMember u
		WHERE u.email = :email AND u.deletedAt IS NULL AND u.status = :status
		ORDER BY u.id DESC
		""",
		countQuery = """
			SELECT COUNT(u) FROM UserMember u
			WHERE u.email = :email AND u.deletedAt IS NULL AND u.status = :status
			""")
	Page<UserListRow> findListByEmailAndStatus(@Param("email") String email, @Param("status") UserStatus status,
		Pageable pageable);

	// ---------------------------------------------------------------------------------------------
	// record 프로젝션 (SELECT new ...). 엔티티 대신 목록에 필요한 컬럼만 읽는다. (SELECT new 의 인자 순서가 필드 순서와 같아야 한다)

	record UserListRow(Long id, String email, String name, String nickname, UserStatus status,
					   LocalDateTime createdAt, LocalDateTime suspendedAt, String suspendReason) {
	}
}
