import { carrierName } from "@/lib/delivery";
import { RECEIVE_LABEL } from "@/lib/console";
import { dateTimeText, GENRE_LABEL, won } from "@/lib/format";
import type { Genre, ReceiveType } from "@/lib/types";

// 변경 이력(SLR-43)의 대상·행동·값은 서버가 코드 그대로 준다. 화면에서 읽을 수 있게 바꾼다.
// 목록에 없는 코드는 그대로 보여 준다. (서버가 새 코드를 추가해도 화면이 깨지지 않게)

const TARGET_LABEL: Record<string, string> = {
  PERFORMANCE: "공연",
  SCHEDULE: "회차",
  SEAT_GRADE: "좌석 등급",
  CANCEL_POLICY: "취소 규정",
  SELLER_MEMBER: "담당자",
  SELLER_INVITATION: "담당자 초대",
  SELLER_BUSINESS: "사업체",
  VENUE: "공연장",
  USER: "회원",
  BOOKING: "예매",
  PAYMENT: "결제",
  REFUND: "환불",
  COMMON_GUIDE: "공통 안내",
};

const ACTION_LABEL: Record<string, string> = {
  CREATE: "등록",
  UPDATE: "수정",
  DELETE: "삭제",
  PUBLISH: "공개",
  CANCEL: "취소",
  PAUSE: "판매 일시 중지",
  RESUME: "판매 재개",
  POSTPONE: "연기",
  POSTPONE_CONFIRM: "연기 일정 확정",
  SEAT_GENERATE: "판매 좌석 생성",
  SEAT_RESERVE: "좌석 보류",
  SEAT_RELEASE: "좌석 보류 해제",
  ZONE_ASSIGN: "구역 등급 배정",
  INVITE: "초대",
  APPROVE: "승인",
  REJECT: "반려",
  SUSPEND: "정지",
  UNSUSPEND: "정지 해제",
  ACTIVATE: "사용 재개",
  DEACTIVATE: "사용 중지",
  REACTIVATE: "복구",
  SHIP: "송장 입력",
  RETRY: "재처리",
  AUTO_REFUND: "자동 환불",
};

const KEY_LABEL: Record<string, string> = {
  ageLimit: "관람 연령",
  availableSeats: "판매 좌석 수",
  blockedSeats: "미판매 좌석 수",
  bookingFee: "예매 수수료",
  canceledScheduleIds: "취소된 회차",
  cancelPolicyId: "취소 규정 번호",
  carrier: "택배사",
  castInfo: "출연진",
  content: "내용",
  expiresAt: "만료 시각",
  failReason: "실패 사유",
  freeCancelUntil: "무료 취소 마감",
  genre: "장르",
  guide: "예매 안내",
  images: "상세 이미지",
  maxPerPerson: "1인 최대 매수",
  mode: "중지 방식",
  name: "이름",
  notice: "공지",
  performanceId: "공연 번호",
  phone: "휴대폰",
  posterUrl: "포스터",
  price: "가격",
  reason: "사유",
  receiveType: "수령 방법",
  retryCount: "재시도 횟수",
  rules: "취소 수수료 구간",
  runningTime: "관람 시간(분)",
  saleCloseAt: "판매 종료",
  saleOpenAt: "판매 오픈",
  seats: "좌석",
  seatsGenerated: "좌석 생성 여부",
  startAt: "공연 일시",
  status: "상태",
  title: "제목",
  totalSeats: "전체 좌석 수",
  trackingNo: "송장번호",
  type: "종류",
  venueId: "공연장 번호",
  zones: "구역",
};

// 상태 값은 대상마다 뜻이 달라서(공연장은 "사용 중지", 담당자는 "비활성") 대상을 같이 본다.
const STATUS_LABEL: Record<string, string> = {
  DRAFT: "작성 중",
  PUBLISHED: "공개",
  CANCELED: "취소",
  ON_SALE: "판매 중",
  PAUSED: "일시 중지",
  POSTPONED: "일정 미정",
  PENDING: "승인 대기",
  APPROVED: "승인",
  REJECTED: "반려",
  SUSPENDED: "정지",
  ACTIVE: "사용 중",
  INACTIVE: "비활성",
  REQUESTED: "요청됨",
  PROCESSING: "처리 중",
  DONE: "완료",
  FAILED: "실패",
  AVAILABLE: "판매 가능",
  RESERVED: "보류",
  HELD: "점유 중",
  SOLD: "판매됨",
  BLOCKED: "판매 안 함",
};

const MODE_LABEL: Record<string, string> = { BLOCK_NEW: "새 일정만 막기", CANCEL_ALL: "전부 취소" };
const GUIDE_LABEL: Record<string, string> = { BOOKING_GUIDE: "예매 안내", REFUND_GUIDE: "환불 안내" };
const ASSIGN_LABEL: Record<string, string> = { INTENTIONALLY_UNSOLD: "판매 안 함", UNSET: "미설정" };

export const auditTargetLabel = (type: string) => TARGET_LABEL[type] ?? type;
export const auditActionLabel = (action: string) => ACTION_LABEL[action] ?? action;

type Row = Record<string, unknown>;
const isRow = (v: unknown): v is Row => typeof v === "object" && v !== null && !Array.isArray(v);

function rangeText(rule: Row): string {
  const from = Number(rule.daysFrom);
  if (rule.daysTo === null) return `${from}일 전까지`;
  const to = Number(rule.daysTo);
  if (from === to) return from === 0 ? "공연 당일" : `${from}일 전`;
  return `${to}일 전 ~ ${from}일 전`;
}

function listText(key: string, items: unknown[]): string {
  if (key === "images") return `${items.length}장`;
  if (key === "canceledScheduleIds") return `${items.length}개 (번호 ${items.join(", ")})`;
  return items
    .map((item) => {
      if (!isRow(item)) return String(item);
      if (key === "rules") return `${rangeText(item)}: ${item.cancelable === false ? "취소 불가" : `수수료 ${item.feeRate}%`}`;
      if (key === "seats") return `${item.zone} ${item.row} ${item.number}번`;
      if (key === "zones") {
        if ("count" in item) return `${item.zoneName} ${item.count}석`;
        const status = String(item.assignmentStatus);
        return `${item.zoneName}: ${status === "ASSIGNED" ? String(item.gradeName) : (ASSIGN_LABEL[status] ?? status)}`;
      }
      return JSON.stringify(item);
    })
    .join(" / ");
}

function valueText(key: string, value: unknown, targetType: string): string {
  if (value === null || value === undefined) return "-";
  if (Array.isArray(value)) return listText(key, value);
  if (isRow(value)) return JSON.stringify(value);
  if (typeof value === "boolean") return value ? "예" : "아니오";
  if (typeof value === "number") return key === "price" || key === "bookingFee" ? won(value) : String(value);
  const text = String(value);
  if (key === "status") return targetType === "VENUE" && text === "INACTIVE" ? "사용 중지" : (STATUS_LABEL[text] ?? text);
  if (key === "genre") return GENRE_LABEL[text as Genre] ?? text;
  if (key === "receiveType") return RECEIVE_LABEL[text as ReceiveType] ?? text;
  if (key === "mode") return MODE_LABEL[text] ?? text;
  if (key === "type") return GUIDE_LABEL[text] ?? text;
  if (key === "carrier") return carrierName(text);
  if (/(At|Until)$/.test(key)) return dateTimeText(text);
  return text;
}

// 키-값을 줄마다 하나씩 보여 준다. 대상마다 모양이 다른 JSON 이다. (doc/api-spec.md SLR-43)
export function auditValueText(value: Record<string, unknown> | null, targetType: string): string {
  if (value === null) return "-";
  return Object.entries(value)
    .map(([key, v]) => `${KEY_LABEL[key] ?? key}: ${valueText(key, v, targetType)}`)
    .join("\n");
}
