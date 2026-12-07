import type { BookingStatus, Genre, SaleStatus } from "@/lib/types";

const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];

// 서버 시각은 시간대 없이 yyyy-MM-ddTHH:mm:ss 로 내려온다. 그대로 로컬 시각으로 읽는다.
function parse(iso: string): Date {
  return new Date(iso);
}

const pad = (n: number) => String(n).padStart(2, "0");

export function won(amount: number): string {
  return `${amount.toLocaleString("ko-KR")}원`;
}

export function dateText(iso: string): string {
  const d = parse(iso);
  return `${d.getFullYear()}.${pad(d.getMonth() + 1)}.${pad(d.getDate())} (${WEEKDAYS[d.getDay()]})`;
}

export function timeText(iso: string): string {
  const d = parse(iso);
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

export function dateTimeText(iso: string): string {
  return `${dateText(iso)} ${timeText(iso)}`;
}

// 일정 미정으로 연기된 회차의 startAt 은 원래 일시라 그대로 보여 주면 그날 하는 것으로 읽힌다.
export function scheduleText(startAt: string, status?: string): string {
  return status === "POSTPONED" ? `일정 미정 (원래 ${dateTimeText(startAt)})` : dateTimeText(startAt);
}

export function periodText(first: string | null, last: string | null): string {
  if (!first) return "일정 미정";
  if (!last || dateText(first) === dateText(last)) return dateText(first);
  return `${dateText(first)} ~ ${dateText(last)}`;
}

// 서버에 지역 목록 API 가 없어서 공연장 지역을 적어 둔다. (시드의 충무아트센터는 서울, 인스파이어 아레나는 인천)
// 공연장 지역은 정확히 같은 값으로만 걸러지므로, 새 지역의 공연장을 등록하면 여기에도 더해야 한다.
// 메인은 이 중 공연이 있는 지역만 보여 주고, 목록 화면의 지역 선택은 전부 보여 준다.
export const REGIONS = ["서울", "경기", "인천", "부산", "대구", "광주", "대전", "울산", "강원", "경북", "경남", "전북", "제주"];

export const GENRE_LABEL: Record<Genre, string> = {
  CONCERT: "콘서트",
  MUSICAL: "뮤지컬",
  PLAY: "연극",
  CLASSIC: "클래식",
  ETC: "기타",
};

export const SALE_LABEL: Record<SaleStatus, string> = {
  POSTPONED: "연기",
  PAUSED: "판매 일시 중지",
  UPCOMING: "오픈 예정",
  ON_SALE: "예매 중",
  SOLD_OUT: "매진",
  ENDED: "판매 종료",
};

export const BOOKING_BADGE: Record<BookingStatus, string> = {
  PENDING: "badge badge-warn",
  PAID: "badge badge-ok",
  PARTIAL_CANCELED: "badge badge-warn",
  CANCELED: "badge",
  EXPIRED: "badge",
};

export const BOOKING_LABEL: Record<BookingStatus, string> = {
  PENDING: "결제 대기",
  PAID: "예매 완료",
  PARTIAL_CANCELED: "부분 취소",
  CANCELED: "취소",
  EXPIRED: "기한 만료",
};

// 결제 대기 예매 중 승인 결과를 서버가 확인하고 있는 것. 예매 상태는 아니라서 따로 둔다.
export const PAYMENT_CONFIRMING_BADGE = "badge badge-warn";
export const PAYMENT_CONFIRMING_LABEL = "결제 확인 중";

// 포스터가 없을 때 장르별로 쓰는 색. 제목마다 색이 바뀌면 산만해서 장르당 하나로 고정한다.
export const GENRE_COLOR: Record<Genre, string> = {
  CONCERT: "#c2361c",
  MUSICAL: "#245c9c",
  PLAY: "#2b7556",
  CLASSIC: "#8a5a12",
  ETC: "#4b5060",
};

// 서버는 등급을 코드(VIP, R, S ...)로만 준다. 화면 이름과 색은 프론트가 정한다. (api-spec SLR-08)
export const GRADE_LABEL: Record<string, string> = {
  VIP: "VIP석",
  R: "R석",
  S: "S석",
  A: "A석",
  B: "B석",
  C: "C석",
  OP: "OP석",
  VIEW_LIMITED: "시야제한석",
  ALL: "전석",
  STANDING: "스탠딩석",
  VIP_STANDING: "VIP 스탠딩석",
  RESERVED: "지정석",
};

const GRADE_COLOR: Record<string, string> = {
  VIP: "#8a5a12",
  VIP_STANDING: "#8a5a12",
  R: "#c2361c",
  S: "#245c9c",
  A: "#2b7556",
  B: "#6a4a9c",
  C: "#4b5060",
};

// 등급 코드 목록. 새로 만들 수 있는 값은 이 코드뿐이다. (api-spec SLR-08)
export const GRADE_CODES = Object.keys(GRADE_LABEL);

export function gradeLabel(code: string | null | undefined): string {
  if (!code) return "";
  return GRADE_LABEL[code] ?? code;
}

// 서버는 색을 주지 않으므로 등급 코드로 정한다.
export function gradeColor(code: string | null | undefined): string | null {
  if (!code) return null;
  return GRADE_COLOR[code] ?? "#4b5060";
}

// 구역 지도에 칠하는 등급 색. 등급이 바뀌어도 같은 색으로 보이게 코드마다 하나로 고정한다.
const GRADE_MAP_COLOR: Record<string, string> = {
  VIP: "#7b68ee",
  VIP_STANDING: "#7b68ee",
  R: "#1fa81f",
  S: "#17b2ff",
  A: "#f28b5b",
  B: "#c9a227",
  C: "#8d93a5",
};

export function gradeMapColor(code: string | null | undefined): string {
  return (code && GRADE_MAP_COLOR[code]) || "#8d93a5";
}

// 화면에만 하이픈을 넣는다. 저장·전송은 숫자만이다. 모양이 다르면 받은 그대로 둔다.
export function phoneText(phone: string): string {
  return phone.replace(/^(01\d)(\d{3,4})(\d{4})$/, "$1-$2-$3");
}
