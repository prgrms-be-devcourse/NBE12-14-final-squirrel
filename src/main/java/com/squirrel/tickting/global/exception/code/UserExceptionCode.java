package com.squirrel.tickting.global.exception.code;

import com.squirrel.tickting.global.exception.ExceptionCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 예매자 계정 관련 에러 코드. */
@Getter
@RequiredArgsConstructor
public enum UserExceptionCode implements ExceptionCode {

	/** 이미 가입된 이메일 (탈퇴한 회원의 이메일은 다시 쓸 수 있다) */
	EMAIL_DUPLICATED("USER000", HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다."),
	/** 토큰의 회원 번호로 회원을 찾지 못함. 탈퇴한 뒤 액세스 토큰이 만료되기 전(최대 15분)에 호출하면 생긴다 */
	USER_NOT_FOUND("USER002", HttpStatus.NOT_FOUND, "회원 정보를 찾을 수 없습니다."),
	/** 결제 대기 중이거나 아직 시작하지 않은 공연의 결제 완료 예매가 있어서 탈퇴할 수 없음. 취소하거나 공연이 시작된 뒤에 탈퇴한다 */
	ONGOING_BOOKING_EXISTS("USER003", HttpStatus.CONFLICT,
		"진행 중인 예매가 있어 탈퇴할 수 없습니다. 예매를 취소하거나 공연이 시작된 뒤에, 취소된 공연은 환불이 끝난 뒤에 탈퇴해 주세요."),
	/** 관리자가 이용을 제한한 계정이 좌석을 점유하려 함. 로그인과 세션은 정지할 때 이미 막혀서, 정지 직전에 받은 세션의 요청이 여기서 막힌다 */
	USER_SUSPENDED("USER004", HttpStatus.FORBIDDEN, "이용이 제한된 계정입니다."),
	/** 회원 정지: 결제 제한 시각이 남은 결제 대기 예매가 있음. 결제하거나 만료된 뒤(응답의 만료 시각 이후)에 다시 시도한다 */
	SUSPEND_PENDING_BOOKING("USER005", HttpStatus.CONFLICT, "결제 대기 중인 예매가 있어 정지할 수 없습니다. 결제 제한 시간이 지난 뒤 다시 시도해 주세요."),
	/** 회원 정지: 취소된 회차의 환불을 스케줄러가 아직 처리하는 중. 정지가 직접 환불하면 이중 환불이 되어서 환불이 끝난 뒤에 다시 시도한다 */
	SUSPEND_SCHEDULE_CANCEL_REFUNDING("USER006", HttpStatus.CONFLICT, "공연 취소로 환불이 진행 중인 예매가 있어 정지할 수 없습니다. 환불이 끝난 뒤 다시 시도해 주세요."),
	/** 회원 정지: 환불할 예매가 있는데 refundBookings 가 true 가 아님. 정지 직전 재확인에서 새 환불 대상이 생긴 경우도 같다 */
	SUSPEND_REFUND_NOT_CONFIRMED("USER007", HttpStatus.CONFLICT, "환불할 예매가 있습니다. 영향 미리보기를 확인한 뒤 다시 요청해 주세요."),
	/** 회원 정지: 이미 정지된 회원 */
	ALREADY_SUSPENDED("USER008", HttpStatus.CONFLICT, "이미 이용이 제한된 회원입니다."),
	/** 정지 해제: 정지된 회원이 아님 */
	NOT_SUSPENDED("USER009", HttpStatus.CONFLICT, "이용이 제한된 회원이 아닙니다.");

	private final String code;
	private final HttpStatus status;
	private final String message;
}
