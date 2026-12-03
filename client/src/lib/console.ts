import type { BusinessStatus, PerformanceStatus, ScheduleStatus, UserStatus } from "@/lib/types";

// 판매자·관리자 화면에서 같이 쓰는 라벨과 배지

export const PERFORMANCE_LABEL: Record<PerformanceStatus, string> = {
  DRAFT: "작성 중",
  PUBLISHED: "공개",
  CANCELED: "취소",
};

export const PERFORMANCE_BADGE: Record<PerformanceStatus, string> = {
  DRAFT: "badge badge-warn",
  PUBLISHED: "badge badge-ok",
  CANCELED: "badge",
};

export const SCHEDULE_LABEL: Record<ScheduleStatus, string> = {
  ON_SALE: "판매 중",
  PAUSED: "일시 중지",
  POSTPONED: "연기",
  CANCELED: "취소",
};

export const SCHEDULE_BADGE: Record<ScheduleStatus, string> = {
  ON_SALE: "badge badge-ok",
  PAUSED: "badge badge-warn",
  POSTPONED: "badge badge-warn",
  CANCELED: "badge",
};

export const BUSINESS_LABEL: Record<BusinessStatus | "ALL", string> = {
  PENDING: "승인 대기",
  APPROVED: "승인",
  REJECTED: "반려",
  SUSPENDED: "정지",
  ALL: "전체",
};

export const USER_LABEL: Record<UserStatus | "ALL", string> = {
  ALL: "전체",
  ACTIVE: "사용 중",
  SUSPENDED: "정지",
};

export const USER_BADGE: Record<UserStatus, string> = {
  ACTIVE: "badge badge-ok",
  SUSPENDED: "badge badge-warn",
};

export const BUSINESS_BADGE: Record<BusinessStatus, string> = {
  PENDING: "badge badge-warn",
  APPROVED: "badge badge-ok",
  REJECTED: "badge badge-accent",
  SUSPENDED: "badge",
};

export const RECEIVE_LABEL = { ONSITE: "현장 수령", DELIVERY: "배송", BOTH: "현장 수령 또는 배송" } as const;

// <input type="datetime-local"> 값(yyyy-MM-ddTHH:mm)과 서버 값(yyyy-MM-ddTHH:mm:ss)을 오간다
export const toInputDateTime = (value: string | null): string => (value ? value.slice(0, 16) : "");
export const toServerDateTime = (value: string): string | null => (value ? `${value}:00` : null);

export const PAYMENT_LABEL: Record<string, string> = {
  READY: "결제 준비",
  PROCESSING: "승인 중",
  DONE: "결제 완료",
  FAILED: "실패",
  PARTIAL_CANCELED: "일부 환불",
  CANCELED: "전액 환불",
};

export const MEMBER_LABEL: Record<string, string> = { ACTIVE: "사용 중", INACTIVE: "비활성" };

// 환불 실패 사유는 "토스코드: 한글 설명"으로 온다. 코드는 사람이 읽을 이름이 아니라 설명만 보여 준다.
export const failReasonText = (reason: string | null) => reason?.replace(/^[A-Z][A-Z_]+: /, "") ?? null;
