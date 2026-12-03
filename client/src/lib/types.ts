// 응답 모양은 doc/api-spec.md 를 그대로 따른다. 명세가 바뀌면 여기를 먼저 고친다.

export type ApiEnvelope<T> = {
  success: boolean;
  code: string;
  message: string;
  data: T;
};

export type Page<T> = {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
};

export type AccountType = "USER" | "SELLER" | "ADMIN";

export type LoginResult = { accountType: AccountType; role: string | null };

export type Genre = "CONCERT" | "MUSICAL" | "PLAY" | "CLASSIC" | "ETC";
export type SaleStatus = "POSTPONED" | "PAUSED" | "UPCOMING" | "ON_SALE" | "SOLD_OUT" | "ENDED";
export type ReceiveType = "ONSITE" | "DELIVERY" | "BOTH";

export type Term = {
  termId: number;
  type: "SERVICE" | "PRIVACY" | "WITHDRAW";
  version: string;
  content: string;
  required: boolean;
};

export type UserMe = {
  userId: number;
  email: string;
  name: string;
  nickname: string;
  phone: string;
  profileImg: string | null;
  createdAt: string;
};

// 가입 전 이메일 인증. (AUTH-17·18)
export type EmailVerificationSent = { expiresAt: string; resendAvailableAt: string };
export type EmailVerificationConfirmed = { verifiedUntil: string };

// 비밀번호 찾기. (AUTH-19~22)
export type PasswordResetSent = { email: string; expiresAt: string; resendAvailableAt: string };
export type PasswordResetValidity = { valid: boolean; accountType: AccountType | null };

export type PerformanceSummary = {
  performanceId: number;
  title: string;
  genre: Genre;
  posterUrl: string | null;
  ageLimit: number;
  venueName: string | null;
  region: string | null;
  firstStartAt: string | null;
  lastStartAt: string | null;
  saleOpenAt: string;
  saleStatus: SaleStatus;
};

export type CancelRule = {
  daysFrom: number;
  daysTo: number | null;
  feeRate: number;
  cancelable: boolean;
};

// 회차 연기 안내. newStartAt·freeCancelUntil 은 일정 미정이면 null 이다
export type Postponement = {
  oldStartAt: string;
  newStartAt: string | null;
  reason: string;
  freeCancelUntil: string | null;
};

export type PerformanceDetail = {
  performanceId: number;
  title: string;
  genre: Genre;
  ageLimit: number;
  runningTime: number;
  castInfo: string | null;
  posterUrl: string | null;
  images: { url: string; sortOrder: number }[];
  notice: string | null;
  guide: string | null;
  venue: { venueId: number; name: string; address: string; region: string } | null;
  sale: {
    saleOpenAt: string;
    saleCloseAt: string;
    maxPerPerson: number;
    receiveType: ReceiveType;
    bookingFee: number;
  };
  schedules: {
    scheduleId: number;
    startAt: string;
    status: string;
    saleStatus: SaleStatus;
    pauseReason: string | null;
    // 일정 미정이면 늘, 날짜를 바꾼 연기면 무료 취소 마감 전까지 온다
    postponement: Postponement | null;
  }[];
  grades: { gradeId: number; name: string; price: number }[];
  cancelPolicy: CancelRule[];
  commonGuide: { bookingGuide: string | null; refundGuide: string | null } | null;
  seller: {
    companyName: string;
    representativeName: string;
    businessNumber: string;
    contactPhone: string;
    contactEmail: string;
  } | null;
};

export type Zone = {
  zoneId: number;
  name: string;
  floor: string;
  grade: string | null;
  price: number | null;
  remaining: number;
  total: number;
};

export type ZoneSummary = { scheduleId: number; layoutKey: string | null; zones: Zone[] };

export type SeatStatus = "AVAILABLE" | "HELD" | "SOLD" | "BLOCKED" | "RESERVED";

export type Seat = {
  seatId: number;
  row: string;
  number: string;
  sortOrder: number;
  status: SeatStatus;
};

export type ZoneSeats = { zoneId: number; name: string; seats: Seat[] };

// 판매자 보류석 (SLR-30). 판매 좌석을 만들지 않은 회차는 좌석 수가 null 이다.
export type SellerScheduleZone = {
  zoneId: number;
  name: string;
  floor: string | null;
  grade: string | null;
  price: number | null;
  total: number;
  availableSeats: number | null;
  reservedSeats: number | null;
};

export type SellerScheduleZones = {
  scheduleId: number;
  layoutKey: string | null;
  seatsGenerated: boolean;
  zones: SellerScheduleZone[];
};

// 보류 지정·해제 결과 (SLR-32·33). 좌석으로 보내면 앞의 둘, 구역으로 보내면 zones 만 온다.
export type SeatReservationChanged = {
  scheduleId: number;
  changedSeatIds?: number[];
  skipped?: { seatId: number; status: SeatStatus }[];
  zones?: { zoneId: number; changedSeats: number }[];
};

export type BookingStatus = "PENDING" | "PAID" | "PARTIAL_CANCELED" | "CANCELED" | "EXPIRED";

export type BookingSeat = {
  bookingSeatId: number;
  zoneName: string;
  rowLabel: string;
  seatNumber: string;
  gradeName: string;
  price: number;
  bookingFee: number;
};

export type BookingCreated = {
  bookingId: number;
  bookingNo: string;
  status: BookingStatus;
  expiresAt: string;
  seats: BookingSeat[];
  ticketAmount: number;
  bookingFeeAmount: number;
  totalAmount: number;
};

export type PaymentReady = {
  paymentId: number;
  orderId: string;
  orderName: string;
  amount: number;
  status: string;
  expiresAt: string;
};

export type PaymentConfirmed = {
  bookingId: number;
  bookingNo: string;
  bookingStatus: BookingStatus;
  paymentId: number;
  paymentStatus: string;
  method: string;
  amount: number;
  approvedAt: string;
};

export type BookingSummary = {
  bookingId: number;
  bookingNo: string;
  status: BookingStatus;
  // 승인 결과를 모르는 결제가 있어 서버가 확인하는 중. 이때는 다시 결제하게 하면 안 된다.
  paymentConfirming: boolean;
  performanceTitle: string;
  posterUrl: string | null;
  scheduleStartAt: string;
  scheduleStatus: ScheduleStatus;
  seatCount: number;
  totalAmount: number;
  createdAt: string;
};

export type BookingDetail = {
  bookingId: number;
  bookingNo: string;
  status: BookingStatus;
  paymentConfirming: boolean;
  performance: { performanceId: number; title: string; posterUrl: string | null };
  schedule: { scheduleId: number; startAt: string; status: ScheduleStatus };
  receiveType: "ONSITE" | "DELIVERY";
  orderer: { name: string; phone: string; email: string };
  delivery: {
    recipientName: string;
    recipientPhone: string;
    recipientAddress: string;
    carrier: string | null;
    trackingNo: string | null;
  } | null;
  seats: (BookingSeat & {
    active: boolean;
    canceledAt: string | null;
    cancelFee: number | null;
  })[];
  ticketAmount: number;
  bookingFeeAmount: number;
  totalAmount: number;
  refundedAmount: number;
  payment: {
    paymentId: number;
    method: string;
    amount: number;
    status: string;
    approvedAt: string;
  } | null;
  cancelPolicy: CancelRule[];
  cancelable: boolean;
  // 취소할 수 없으면 null
  currentFeeRate: number | null;
  // 공연 연기로 지금 수수료 없이 취소할 수 있을 때만 있다. until 이 null 이면 일정 확정 전까지
  postponeFreeCancel: { until: string | null } | null;
  expiresAt: string | null;
  createdAt: string;
  canceledAt: string | null;
};

export type CancelResult = {
  bookingId: number;
  bookingStatus: BookingStatus;
  canceledSeatIds: number[];
  cancelFeeTotal: number;
  // 토스 환불이 실패해도 좌석 취소는 끝나고 status 가 FAILED 로 온다.
  refund: { refundId: number; amount: number; status: "REQUESTED" | "PROCESSING" | "DONE" | "FAILED" };
};

export type SellerPerformanceSummary = {
  performanceId: number;
  title: string;
  status: "DRAFT" | "PUBLISHED" | "CANCELED";
  posterUrl: string | null;
  venueName: string | null;
  scheduleCount: number;
  createdAt: string;
};

export type CancelPolicySummary = {
  cancelPolicyId: number;
  name: string;
  isDefault: boolean;
  editable: boolean;
};

export type BusinessStatus = "PENDING" | "APPROVED" | "REJECTED" | "SUSPENDED";

export type BusinessSummary = {
  businessId: number;
  companyName: string;
  representativeName: string;
  businessNumber: string;
  status: BusinessStatus;
  createdAt: string;
  reviewedAt: string | null;
};

// ---------- 판매자 ----------

export type VenueStatus = "ACTIVE" | "INACTIVE";

export type VenueDeactivationMode = "BLOCK_NEW" | "CANCEL_ALL";

export type AdminVenue = VenueItem & { status: VenueStatus; updatedAt: string };

export type VenueImpact = {
  venueId: number;
  name: string;
  status: VenueStatus;
  upcomingScheduleCount: number;
  refundTargetBookingCount: number;
  pendingBookingCount: number;
  draftPerformanceCount: number;
  performances: {
    performanceId: number;
    title: string;
    status: PerformanceStatus;
    businessId: number;
    businessName: string;
    upcomingScheduleCount: number;
    refundTargetBookingCount: number;
  }[];
};

export type VenueDeactivated = {
  canceledScheduleCount: number;
  canceledPerformanceCount: number;
  refundRequestedCount: number;
  mode: VenueDeactivationMode;
  name: string;
};

export type VenueItem = {
  venueId: number;
  name: string;
  address: string;
  region: string;
  totalSeats: number;
  layoutKey: string;
};

export type PerformanceStatus = "DRAFT" | "PUBLISHED" | "CANCELED";
export type ScheduleStatus = "ON_SALE" | "PAUSED" | "POSTPONED" | "CANCELED";

export type SellerSchedule = {
  scheduleId: number;
  startAt: string;
  status: ScheduleStatus;
  seatsGeneratedAt: string | null;
  // 일시 중지 회차의 중지 사유. 판매자 응답에만 있다
  pauseReason: string | null;
  // 가장 최근 연기. 연기한 적이 없으면 null
  postponement: (Postponement & { postponementId: number; createdAt: string }) | null;
};

// 회차 판매 일시 중지·재개(SLR-26·27) 결과
export type ScheduleSaleChanged = {
  performanceId: number;
  changedScheduleIds: number[];
  skipped: { scheduleId: number; reason: ScheduleSkipReason }[];
};

export type ScheduleSkipReason = "CANCELED" | "POSTPONED" | "STARTED" | "ALREADY_PAUSED" | "ALREADY_ON_SALE";

export type SellerPerformanceDetail = {
  performanceId: number;
  status: PerformanceStatus;
  venue: { venueId: number; name: string; layoutKey: string | null; status: VenueStatus };
  title: string;
  genre: Genre;
  ageLimit: number;
  runningTime: number;
  castInfo: string | null;
  posterUrl: string | null;
  notice: string | null;
  guide: string | null;
  images: { url: string; sortOrder: number }[];
  cancelPolicyId: number;
  saleOpenAt: string | null;
  saleCloseAt: string | null;
  maxPerPerson: number | null;
  receiveType: ReceiveType | null;
  bookingFee: number | null;
  schedules: SellerSchedule[];
  createdAt: string;
  updatedAt: string;
};

export type PerformanceForm = {
  venueId: number;
  cancelPolicyId: number;
  title: string;
  genre: Genre;
  ageLimit: number;
  runningTime: number;
  castInfo: string | null;
  posterUrl: string;
  notice: string | null;
  guide: string | null;
  saleOpenAt: string | null;
  saleCloseAt: string | null;
  maxPerPerson: number | null;
  receiveType: ReceiveType | null;
  bookingFee: number | null;
  images: { url: string; sortOrder: number }[];
};

export type Grade = { gradeId: number; name: string; price: number };

export type ZoneAssignmentStatus = "ASSIGNED" | "INTENTIONALLY_UNSOLD" | "UNSET";

export type ZoneAssignment = {
  zoneId: number;
  name: string;
  floor: string;
  sortOrder: number;
  seatCount: number;
  assignmentStatus: ZoneAssignmentStatus;
  gradeId: number | null;
};

export type GradesResponse = { locked: boolean; grades: Grade[]; zones: ZoneAssignment[] };

export type SalesSchedule = {
  scheduleId: number;
  startAt: string;
  status: ScheduleStatus;
  seatsGenerated: boolean;
  totalSeats: number;
  soldSeats: number | null;
  heldSeats: number | null;
  availableSeats: number | null;
  reservedSeats: number | null;
  blockedSeats: number | null;
};

// 등급·가격별로 묶은 표. 금액은 수수료를 뺀 표값이고 예매할 때 저장한 값이다. (SLR-18)
export type TicketGroup = { gradeName: string; price: number; count: number; amount: number };

export type ScheduleBooking = {
  bookingId: number;
  bookingNo: string;
  status: BookingStatus;
  ordererName: string;
  ordererPhone: string;
  receiveType: "ONSITE" | "DELIVERY";
  delivery: {
    recipientName: string;
    recipientPhone: string;
    recipientAddress: string;
    carrier: string | null;
    trackingNo: string | null;
    shippedAt: string | null;
  } | null;
  tickets: TicketGroup[];
  canceledTickets: TicketGroup[];
  seatCount: number;
  canceledSeatCount: number;
  ticketAmount: number;
  createdAt: string;
};

// 배송 대상(SLR-40). 발송 전이면 택배사·송장번호·발송 일시가 모두 null 이다.
export type DeliveryTarget = {
  bookingId: number;
  bookingNo: string;
  scheduleId: number;
  scheduleStartAt: string;
  recipientName: string;
  recipientPhone: string;
  recipientAddress: string;
  seatCount: number;
  carrier: string | null;
  trackingNo: string | null;
  shippedAt: string | null;
};

export type ShipmentItem = { bookingNo: string; carrier: string; trackingNo: string };

// 송장 일괄 입력 결과(SLR-42). row 는 보낸 items 에서의 위치(0부터)
export type ShipmentResult = {
  total: number;
  succeeded: number;
  failed: { row: number; bookingNo: string; code: string; message: string }[];
};

export type PolicyDetail = {
  cancelPolicyId: number;
  name: string;
  isDefault: boolean;
  editable: boolean;
  rules: CancelRule[];
};

// ---------- 관리자 ----------

export type BusinessDetail = BusinessSummary & {
  contactPhone: string;
  contactEmail: string;
  rejectReason: string | null;
  reviewedBy: number | null;
  termsAgreedAt: string;
  owner: { memberId: number; email: string; phone: string; status: string } | null;
};

export type RefundStatus = "REQUESTED" | "PROCESSING" | "DONE" | "FAILED";

export type RefundItem = {
  refundId: number;
  bookingId: number;
  bookingNo: string;
  paymentId: number;
  amount: number;
  reasonType: "USER_CANCEL" | "PERFORMANCE_CANCEL" | "POSTPONE_CANCEL" | "SYSTEM" | "ADMIN";
  reasonDetail: string | null;
  status: RefundStatus;
  retryCount: number;
  failReason: string | null;
  requestedAt: string;
  // 마지막으로 토스에 보낸 시각. 토스 장애 시간과 맞춰 볼 때 쓴다.
  lastAttemptedAt: string | null;
};

// 환불 다시 처리(ADM-06) 응답. 토스가 또 실패해도 200 이라서 status 로 성공 여부를 가려야 한다.
export type RefundRetryResult = {
  refundId: number;
  status: RefundStatus;
  retryCount: number;
  failReason: string | null;
  completedAt: string | null;
};

// 내 사업체 예매 검색(SLR-17). 회차별 목록과 같은 모양에 공연·회차를 더했다.
export type SellerBookingSummary = ScheduleBooking & {
  performanceId: number;
  performanceTitle: string;
  scheduleId: number;
  scheduleStartAt: string;
};

// 내 사업체 변경 이력(SLR-43). before·after 는 대상마다 모양이 다른 JSON 객체다.
export type SellerAuditLog = {
  auditLogId: number;
  actorType: "SELLER" | "ADMIN" | "SYSTEM";
  actorId: number | null;
  targetType: string;
  targetId: number;
  action: string;
  before: Record<string, unknown> | null;
  after: Record<string, unknown> | null;
  createdAt: string;
};

// 관리자 전체 예매 (ADM-07·08). 상세는 예매자 상세와 같은 모양에 예매자·사업체 번호를 더했다.
export type AdminBookingSummary = {
  bookingId: number;
  bookingNo: string;
  status: BookingStatus;
  userId: number;
  ordererName: string;
  businessId: number;
  performanceId: number;
  performanceTitle: string;
  scheduleStartAt: string;
  seatCount: number;
  totalAmount: number;
  createdAt: string;
};

export type AdminBookingDetail = { userId: number; businessId: number; booking: BookingDetail };

// 공통 안내(ADM-17·18). 아직 넣지 않은 유형은 content 가 null 이다.
export type GuideType = "BOOKING_GUIDE" | "REFUND_GUIDE";
export type CommonGuide = {
  type: GuideType;
  typeName: string;
  content: string | null;
  updatedBy: number | null;
  updatedAt: string | null;
};

// ---------- 문의 ----------

export type InquiryStatus = "WAITING" | "ANSWERED";
// 유형 코드는 서버의 유형 목록 API 가 계정 종류별로 준다. 화면에 고정해 두지 않는다.
export type InquiryCategory = { code: string; name: string };
export type InquiryBooking = { bookingId: number; bookingNo: string; performanceTitle: string };

export type UserInquirySummary = {
  inquiryId: number;
  category: InquiryCategory;
  title: string;
  status: InquiryStatus;
  bookingNo: string | null;
  createdAt: string;
  answeredAt: string | null;
};

export type UserInquiryDetail = {
  inquiryId: number;
  category: InquiryCategory;
  title: string;
  content: string;
  imageUrls: string[];
  status: InquiryStatus;
  booking: InquiryBooking | null;
  answer: string | null;
  answeredAt: string | null;
  createdAt: string;
  updatedAt: string;
};

export type SellerInquirySummary = Omit<UserInquirySummary, "bookingNo"> & { authorId: number; authorName: string };
export type SellerInquiryDetail = Omit<UserInquiryDetail, "booking"> & { authorId: number; authorName: string };

export type InquiryHistory = {
  action: "CREATED" | "UPDATED" | "DELETED" | "ANSWERED";
  actorType: AccountType;
  actorId: number;
  title: string;
  content: string;
  imageUrls: string[];
  answer: string | null;
  createdAt: string;
};

export type AdminInquirySummary = {
  inquiryId: number;
  authorType: "USER" | "SELLER";
  authorName: string;
  authorEmail: string;
  category: string;
  categoryName: string;
  title: string;
  status: InquiryStatus;
  createdAt: string;
  answeredAt: string | null;
  deletedAt: string | null;
};

export type AdminInquiryDetail = AdminInquirySummary & {
  authorId: number;
  businessId: number | null;
  content: string;
  imageUrls: string[];
  booking: InquiryBooking | null;
  answer: string | null;
  answeredBy: number | null;
  updatedAt: string;
  histories: InquiryHistory[];
};

// ---------- 판매자 계정 ----------

export type SellerMember = {
  memberId: number;
  email: string;
  name: string;
  phone: string;
  role: "OWNER" | "STAFF";
  status: "ACTIVE" | "INACTIVE";
  createdAt: string;
};

export type SellerInvited = { invitationId: number; email: string; expiresAt: string };
export type SellerInvitationValidity = { valid: boolean; email: string | null; companyName: string | null };
export type SellerInvitationAccepted = { memberId: number; email: string; companyName: string; reactivated: boolean };

// 회차 대기열. 입장(ADMITTED)해야 구역·좌석 조회와 좌석 점유를 할 수 있다. (doc/queue-design.md)
export type QueueStatus = {
  status: "WAITING" | "ADMITTED" | "NONE";
  position: number | null;
  waitingCount: number | null;
  expiresAt: string | null;
  // 판매가 일시 중지되어 새로 입장시키지 않는 중이다
  paused: boolean;
  // 대기 중일 때 다음 상태 확인까지 기다릴 시간(ms). 순번이 뒤일수록 길다. 없으면 2.5초로 한다.
  nextPollMs?: number | null;
};

// 관리자 회원 관리 (ADM-19~22)
export type UserStatus = "ACTIVE" | "SUSPENDED";

export type AdminUser = {
  userId: number;
  email: string;
  name: string;
  nickname: string;
  status: UserStatus;
  createdAt: string;
  suspendedAt: string | null;
  suspendReason: string | null;
};

export type UserSuspendImpact = {
  userId: number;
  email: string;
  name: string;
  nickname: string;
  status: UserStatus;
  refundTargets: {
    bookingId: number;
    bookingNo: string;
    performanceTitle: string;
    scheduleStartAt: string;
    seatCount: number;
    refundAmount: number;
  }[];
  refundTotal: number;
  // 결제 제한 시각이 남은 결제 대기 예매. 시각이 지나야 정지할 수 있다
  pendingBookings: { bookingId: number; expiresAt: string }[];
  // 취소된 회차의 환불을 기다리는 예매. 환불이 끝나야 정지할 수 있다
  scheduleCancelRefundBookings: { bookingId: number; refundStatus: RefundStatus | null }[];
  shippedBookings: { bookingId: number; performanceTitle: string; scheduleStartAt: string }[];
};

export type UserSuspended = {
  userId: number;
  // 환불이 하나라도 끝나지 않으면 정지하지 않고 ACTIVE 로 온다
  status: UserStatus;
  refunds: { bookingId: number; refundId: number | null; amount: number | null; refundStatus: RefundStatus }[];
  shippedBookingIds: number[];
};

export type UserUnsuspended = { userId: number; status: UserStatus };
