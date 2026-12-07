"use client";

import { Clock } from "lucide-react";
import { useRouter } from "next/navigation";
import { ANONYMOUS, loadTossPayments, type TossPaymentsWidgets } from "@tosspayments/tosspayments-sdk";
import { useEffect, useRef, useState } from "react";
import { useRouteParams } from "@/lib/route-params";
import { loginHrefHere } from "@/lib/auth";
import { ApiError, PUBLIC_DETAIL_STALE_MS, api, errorText, useApi } from "@/lib/api";
import { clearBooking, useCachedBooking } from "@/lib/booking-cache";
import { gradeLabel, scheduleText, timeText, won } from "@/lib/format";
import type { BookingDetail, BookingStatus, PaymentConfirmed, PaymentReady, PerformanceDetail } from "@/lib/types";
import { SALE_PAUSED_CODE, SCHEDULE_POSTPONED_CODE, SalePausedModal } from "@/components/sale-paused-modal";
import { BookingSteps } from "@/components/booking-steps";
import { Ticket } from "@/components/ticket";
import { ErrorBox, Loading } from "@/components/ui";

// 결제창을 여는 클라이언트 키다. 브라우저에 내려가도 되는 키라 NEXT_PUBLIC_ 을 쓴다. (시크릿 키는 Spring 만 읽는다)
const TOSS_CLIENT_KEY = process.env.NEXT_PUBLIC_TOSS_CLIENT_KEY;
// 운영에서는 토스 결제창만 쓴다. 키가 없을 때 임시 승인으로 넘어가면 안 되므로 결제를 막는다.
const IS_PRODUCTION = process.env.NODE_ENV === "production";

// 결제 화면이 그리는 예매 정보. 예매를 만든 직후의 응답(BKG-01)이나 예매 상세(BKG-05)에서 만든다.
type PayView = {
  bookingId: number;
  bookingNo: string;
  status: BookingStatus;
  performanceId: number;
  scheduleId: number;
  title: string;
  startAt: string;
  seats: { id: number; zoneName: string; rowLabel: string; seatNumber: string; gradeName: string; price: number }[];
  ticketAmount: number;
  bookingFeeAmount: number;
  totalAmount: number;
  expiresAt: string | null;
  // 승인 결과를 모르는 결제가 있어 서버가 확인하는 중. 예매를 만든 직후에는 결제를 시도한 적이 없어서 false 다.
  confirming: boolean;
};

function fromDetail(b: BookingDetail): PayView {
  return {
    bookingId: b.bookingId,
    bookingNo: b.bookingNo,
    status: b.status,
    performanceId: b.performance.performanceId,
    scheduleId: b.schedule.scheduleId,
    title: b.performance.title,
    startAt: b.schedule.startAt,
    seats: b.seats.map((s) => ({
      id: s.bookingSeatId,
      zoneName: s.zoneName,
      rowLabel: s.rowLabel,
      seatNumber: s.seatNumber,
      gradeName: s.gradeName,
      price: s.price,
    })),
    ticketAmount: b.ticketAmount,
    bookingFeeAmount: b.bookingFeeAmount,
    totalAmount: b.totalAmount,
    expiresAt: b.expiresAt,
    confirming: b.paymentConfirming,
  };
}

// 토스를 거치지 않는 임시 승인에서만 쓰는 가짜 결제 키다. 서버가 결제 구현을 mock 으로 켠 로컬에서만 받아 준다.
const testPaymentKey = () => `test_${Date.now()}`;

function isTossError(error: unknown): error is { code: string; message: string } {
  return (
    typeof error === "object" &&
    error !== null &&
    typeof (error as { code?: unknown }).code === "string" &&
    typeof (error as { message?: unknown }).message === "string"
  );
}

function useNow(intervalMs: number): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), intervalMs);
    return () => window.clearInterval(timer);
  }, [intervalMs]);
  return now;
}

// 결제는 두 단계다. 1) 주문 확인: 좌석·금액을 보고 수령 방법을 정한다. 2) 결제: 확인 뒤 버튼을 눌러야 결제 수단이 나온다.
type Step = "review" | "pay";

export default function PayPage() {
  const { id } = useRouteParams<{ id: string }>("/bookings/[id]/pay");
  const router = useRouter();

  // 예매 정보는 예매를 만들 때 받아 둔 값을 먼저 쓴다. 없을 때(다른 탭, 새 창)만 예매 상세를 부른다.
  const cache = useCachedBooking(id);
  const detail = useApi<BookingDetail>(cache.state === "none" ? `/api/v1/bookings/${id}` : null);
  const view: PayView | null = cache.booking
    ? {
        bookingId: cache.booking.bookingId,
        bookingNo: cache.booking.bookingNo,
        status: cache.booking.status,
        performanceId: cache.booking.performanceId,
        scheduleId: cache.booking.scheduleId,
        title: cache.booking.performanceTitle,
        startAt: cache.booking.scheduleStartAt,
        seats: cache.booking.seats.map((s) => ({
          id: s.bookingSeatId,
          zoneName: s.zoneName,
          rowLabel: s.rowLabel,
          seatNumber: s.seatNumber,
          gradeName: s.gradeName,
          price: s.price,
        })),
        ticketAmount: cache.booking.ticketAmount,
        bookingFeeAmount: cache.booking.bookingFeeAmount,
        totalAmount: cache.booking.totalAmount,
        expiresAt: cache.booking.expiresAt,
        confirming: false,
      }
    : detail.data
      ? fromDetail(detail.data)
      : null;
  const performance = useApi<PerformanceDetail>(view ? `/api/v1/performances/${view.performanceId}` : null, undefined, {
    staleMs: PUBLIC_DETAIL_STALE_MS,
  });
  // 중지·연기된 회차의 결제 화면에 들어왔거나, 결제를 눌러 서버가 거절하면 알린다. 막는 것은 서버다.
  // 날짜만 바꾼 연기는 이 화면이 연기 전에 만든 예매인지 알 수 없어서 결제를 눌렀을 때 서버가 알려 준다.
  const [rejected, setRejected] = useState<string | null>(null);
  const schedule = performance.data?.schedules.find((s) => s.scheduleId === view?.scheduleId);
  const postponed = rejected === SCHEDULE_POSTPONED_CODE || schedule?.status === "POSTPONED";
  const paused = !postponed && (rejected === SALE_PAUSED_CODE || schedule?.status === "PAUSED");
  const blocked = paused || postponed;

  const now = useNow(1000);
  const [step, setStep] = useState<Step>("review");
  const [receive, setReceive] = useState<"ONSITE" | "DELIVERY">("ONSITE");
  const [recipient, setRecipient] = useState({ name: "", phone: "", address: "" });
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  const useToss = Boolean(TOSS_CLIENT_KEY);
  const payUnavailable = IS_PRODUCTION && !useToss;
  const widgetsRef = useRef<TossPaymentsWidgets | null>(null);
  const [widgetState, setWidgetState] = useState<"loading" | "ready" | "error">("loading");

  const pending = view?.status === "PENDING";
  const totalAmount = view?.totalAmount;

  // 결제 수단 위젯은 결제 단계에 들어갔을 때만 만든다. 주문 확인으로 돌아가면 지운다.
  useEffect(() => {
    if (step !== "pay" || !useToss || !pending || totalAmount === undefined || !TOSS_CLIENT_KEY) return;
    let cancelled = false;
    const destroyers: (() => Promise<void>)[] = [];

    (async () => {
      try {
        const toss = await loadTossPayments(TOSS_CLIENT_KEY);
        // 회원 번호를 토스에 보내지 않으려고 비회원 키를 쓴다. 결제 소유자는 서버가 주문 번호로 확인한다.
        const widgets = toss.widgets({ customerKey: ANONYMOUS });
        await widgets.setAmount({ currency: "KRW", value: totalAmount });
        const [methods, agreement] = await Promise.all([
          widgets.renderPaymentMethods({ selector: "#toss-methods" }),
          widgets.renderAgreement({ selector: "#toss-agreement" }),
        ]);
        destroyers.push(methods.destroy, agreement.destroy);
        if (cancelled) {
          destroyers.forEach((destroy) => void destroy());
          return;
        }
        widgetsRef.current = widgets;
        setWidgetState("ready");
      } catch {
        if (!cancelled) setWidgetState("error");
      }
    })();

    return () => {
      cancelled = true;
      widgetsRef.current = null;
      destroyers.forEach((destroy) => void destroy());
    };
  }, [step, useToss, pending, totalAmount]);

  // 화면을 그리는 도중에 이동하면 React 가 경고한다. 로그인이 풀렸으면 그린 뒤에 이동한다.
  const unauthorized = detail.error?.status === 401;
  useEffect(() => {
    if (unauthorized) router.push(loginHrefHere());
  }, [unauthorized, router]);

  if (cache.state === "unknown" || (cache.state === "none" && detail.loading)) return <Loading />;
  if (!view) {
    return detail.error ? <ErrorBox error={detail.error} onRetry={detail.reload} /> : null;
  }
  const b = view;

  const allowed = performance.data?.sale.receiveType ?? "ONSITE";
  const receiveType = allowed === "BOTH" ? receive : allowed;
  const remainingMs = b.expiresAt ? new Date(b.expiresAt).getTime() - now : 0;
  const expired = b.status === "EXPIRED" || (b.status === "PENDING" && remainingMs <= 0);
  const minutes = Math.max(0, Math.floor(remainingMs / 60000));
  const seconds = Math.max(0, Math.floor((remainingMs % 60000) / 1000));

  // 확인을 마치고 결제 단계로 간다. 배송이면 받는 사람 정보가 비어 있지 않은지 먼저 본다.
  function goPay() {
    if (receiveType === "DELIVERY" && (!recipient.name.trim() || !recipient.phone.trim() || !recipient.address.trim())) {
      setMessage("받는 사람, 연락처, 주소를 모두 입력해 주세요");
      return;
    }
    setMessage(null);
    setWidgetState("loading");
    setStep("pay");
  }

  function backToReview() {
    setMessage(null);
    setStep("review");
  }

  async function pay() {
    if (payUnavailable) {
      setMessage("지금은 결제를 사용할 수 없습니다. 잠시 뒤 다시 시도해 주세요");
      return;
    }
    setBusy(true);
    setMessage(null);
    try {
      const ready = await api<PaymentReady>(`/api/v1/bookings/${b.bookingId}/payments`, {
        method: "POST",
        body:
          receiveType === "DELIVERY"
            ? {
                receiveType,
                recipientName: recipient.name,
                recipientPhone: recipient.phone,
                recipientAddress: recipient.address,
              }
            : { receiveType },
      });
      const widgets = widgetsRef.current;
      if (widgets) {
        // 금액은 서버가 계산한 값이 기준이다. 화면에 렌더한 금액과 다르면 서버 값으로 다시 맞춘다.
        if (ready.amount !== b.totalAmount) await widgets.setAmount({ currency: "KRW", value: ready.amount });
        // 성공하면 successUrl 로 이동하고 거기서 승인한다. 승인 API 는 서버가 토스를 부른다.
        // 이동하면 이 줄 아래는 실행되지 않고, 구매자가 창을 닫으면 아래 catch 로 온다.
        await widgets.requestPayment({
          orderId: ready.orderId,
          orderName: ready.orderName,
          successUrl: `${window.location.origin}/bookings/${b.bookingId}/pay/success`,
          failUrl: `${window.location.origin}/bookings/${b.bookingId}/pay/fail`,
        });
        return;
      }
      // 토스 클라이언트 키가 없는 로컬에서만 쓰는 임시 승인이다. 토스를 거치지 않는다.
      await api<PaymentConfirmed>("/api/v1/payments/confirm", {
        method: "POST",
        body: { paymentKey: testPaymentKey(), orderId: ready.orderId, amount: ready.amount },
      });
      clearBooking(b.bookingId);
      router.push("/bookings");
    } catch (error) {
      if (error instanceof ApiError && (error.code === SALE_PAUSED_CODE || error.code === SCHEDULE_POSTPONED_CODE))
        setRejected(error.code);
      else if (error instanceof ApiError) setMessage(errorText(error, "결제에 실패했습니다"));
      else if (isTossError(error)) {
        // 구매자가 결제창을 닫은 경우도 여기로 온다. 실패가 아니라 취소라서 안내만 한다.
        setMessage(error.code.includes("CANCEL") ? "결제를 취소했습니다" : error.message);
      } else setMessage("결제에 실패했습니다");
    } finally {
      setBusy(false);
    }
  }

  // 확인하는 동안에는 결제 제한 시각이 지나도 좌석이 풀리지 않아서, 만료나 결제 화면 대신 확인 중이라고 알린다.
  if (b.confirming) {
    return (
      <div className="card mx-auto max-w-lg space-y-2 p-6 text-center">
        <p className="font-medium">결제 결과를 확인하고 있습니다</p>
        <p className="text-sm text-secondary">
          결제가 확인되면 예매가 완료되고, 결제되지 않은 것으로 확인되면 예매가 만료되고 좌석이 풀립니다.
        </p>
        <button type="button" className="btn mt-2" onClick={() => router.push(`/bookings/${b.bookingId}`)}>
          예매 상세 보기
        </button>
      </div>
    );
  }

  if (b.status !== "PENDING" && !expired) {
    return (
      <div className="card mx-auto max-w-lg p-6 text-center">
        <p className="font-medium">이미 처리된 예매입니다</p>
        <button type="button" className="btn mt-4" onClick={() => router.push("/bookings")}>
          내 예매 보기
        </button>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-2xl space-y-6">
      {/* 좌석 선택 화면과 같은 예매 단계 표시. 이 화면 안의 주문 확인 → 결제는 제목으로 구분한다 */}
      <div className="flex flex-wrap items-center justify-between gap-x-6 gap-y-3">
        <h1 className="text-3xl leading-tight font-bold">{step === "review" ? "주문 확인" : "결제"}</h1>
        <BookingSteps current={1} />
      </div>

      {step === "review" ? (
        <Ticket
          head={
            <>
              <p className="text-xs text-muted">예매번호 {b.bookingNo}</p>
              <h2 className="mt-2 text-xl leading-snug font-semibold">{b.title}</h2>
              {b.startAt && <p className="mt-1 text-sm text-secondary">{scheduleText(b.startAt, schedule?.status)}</p>}
            </>
          }
          stub={
            <dl className="space-y-2 text-sm">
              <div className="flex justify-between">
                <dt className="text-secondary">티켓 금액</dt>
                <dd>{won(b.ticketAmount)}</dd>
              </div>
              <div className="flex justify-between">
                <dt className="text-secondary">예매 수수료</dt>
                <dd>{won(b.bookingFeeAmount)}</dd>
              </div>
              <div className="flex items-baseline justify-between border-t border-line pt-3">
                <dt>결제 금액</dt>
                <dd className="text-3xl font-semibold">{won(b.totalAmount)}</dd>
              </div>
            </dl>
          }
        >
          <ul className="divide-y divide-line text-sm">
            {b.seats.map((s) => (
              <li key={s.id} className="flex justify-between py-2">
                <span>
                  {s.zoneName} {s.rowLabel} {s.seatNumber}번
                  <span className="ml-2 text-muted">{gradeLabel(s.gradeName)}</span>
                </span>
                <span>{won(s.price)}</span>
              </li>
            ))}
          </ul>
        </Ticket>
      ) : (
        <section className="card space-y-2 p-5 text-sm">
          <p className="text-xs text-muted">예매번호 {b.bookingNo}</p>
          <p className="font-medium">{b.title}</p>
          {b.startAt && <p className="text-secondary">{scheduleText(b.startAt, schedule?.status)}</p>}
          <p className="text-secondary">
            좌석 {b.seats.length}석 · {receiveType === "DELIVERY" ? "배송" : "현장 수령"}
          </p>
          <p className="flex items-baseline justify-between border-t border-line pt-3">
            <span>결제 금액</span>
            <span className="text-2xl font-semibold">{won(b.totalAmount)}</span>
          </p>
        </section>
      )}

      {expired ? (
        <div className="rounded-xl border border-accent/30 bg-accent-soft p-5 text-sm text-accent-strong">
          <p>좌석 점유 시간이 지났습니다. 처음부터 다시 선택해 주세요.</p>
          <button type="button" className="btn mt-3" onClick={() => router.push(`/performances/${b.performanceId}`)}>
            공연으로 돌아가기
          </button>
        </div>
      ) : (
        <>
          {/* 시간이 지나면 좌석이 풀리므로 눈에 띄게 둔다 */}
          <p className="flex items-center justify-center gap-2 rounded-xl bg-accent-soft px-4 py-3 text-sm text-accent-strong">
            <Clock size={16} strokeWidth={2} />
            남은 결제 시간
            <span className="font-bold tabular-nums">
              {minutes}:{String(seconds).padStart(2, "0")}
            </span>
            <span className="hidden text-xs opacity-80 sm:inline">· 시간이 지나면 선택한 좌석이 풀립니다</span>
          </p>

          {/* 결제창이 열려 있는 동안에는 띄우지 않는다. 승인은 서버가 막고 성공 화면이 알린다 */}
          {paused && !busy && (
            <SalePausedModal href={`/performances/${b.performanceId}`}>
              지금은 결제할 수 없습니다.
              {b.expiresAt &&
                ` 선택한 좌석은 ${timeText(b.expiresAt)}까지 유지되며, 그 안에 재개되면 내 예매에서 결제할 수 있습니다`}
              {schedule?.postponement && ". 일정이 바뀌기 전에 만든 예매는 재개되어도 결제할 수 없습니다"}
            </SalePausedModal>
          )}
          {postponed && !busy && (
            <SalePausedModal href={`/performances/${b.performanceId}`} title="공연 일정이 바뀌었습니다">
              결제할 수 없습니다. 바뀐 일정을 확인한 뒤 다시 예매해 주세요
            </SalePausedModal>
          )}

          {step === "review" && (
            <>
              <section className="card space-y-4 p-6">
                <h2 className="font-semibold">수령 방법</h2>
                {allowed === "BOTH" ? (
                  <div className="flex gap-2">
                    {(["ONSITE", "DELIVERY"] as const).map((type) => (
                      <button
                        key={type}
                        type="button"
                        onClick={() => setReceive(type)}
                        className={`btn ${receive === type ? "btn-dark" : ""}`}
                      >
                        {type === "ONSITE" ? "현장 수령" : "배송"}
                      </button>
                    ))}
                  </div>
                ) : (
                  <p className="text-sm">{allowed === "ONSITE" ? "현장 수령" : "배송"}</p>
                )}
                {receiveType === "DELIVERY" && (
                  <div className="grid gap-3 sm:grid-cols-2">
                    <div>
                      <label className="label" htmlFor="rname">
                        받는 사람
                      </label>
                      <input
                        id="rname"
                        className="input"
                        value={recipient.name}
                        onChange={(e) => setRecipient({ ...recipient, name: e.target.value })}
                      />
                    </div>
                    <div>
                      <label className="label" htmlFor="rphone">
                        연락처
                      </label>
                      <input
                        id="rphone"
                        className="input"
                        inputMode="tel"
                        value={recipient.phone}
                        onChange={(e) => setRecipient({ ...recipient, phone: e.target.value })}
                      />
                    </div>
                    <div className="sm:col-span-2">
                      <label className="label" htmlFor="raddr">
                        주소
                      </label>
                      <input
                        id="raddr"
                        className="input"
                        value={recipient.address}
                        onChange={(e) => setRecipient({ ...recipient, address: e.target.value })}
                      />
                    </div>
                  </div>
                )}
              </section>

              {message && (
                <p role="alert" className="text-sm text-accent-strong">
                  {message}
                </p>
              )}
              <button type="button" className="btn btn-primary btn-lg w-full" disabled={blocked} onClick={goPay}>
                결제 진행하기
              </button>
              <p className="text-center text-xs text-muted">내용을 확인한 뒤 누르면 결제 수단을 고를 수 있습니다</p>
            </>
          )}

          {step === "pay" && (
            <>
              {useToss && (
                <section className="card overflow-hidden p-2">
                  <div id="toss-methods" />
                  <div id="toss-agreement" />
                  {widgetState === "loading" && <p className="p-4 text-center text-sm text-muted">결제 수단을 불러오는 중</p>}
                  {widgetState === "error" && (
                    <p className="p-4 text-center text-sm text-accent-strong">결제창을 불러오지 못했습니다. 새로고침해 주세요</p>
                  )}
                </section>
              )}

              {message && (
                <p role="alert" className="text-sm text-accent-strong">
                  {message}
                </p>
              )}
              <button
                type="button"
                className="btn btn-primary btn-lg w-full"
                disabled={busy || blocked || payUnavailable || (useToss && widgetState !== "ready")}
                onClick={pay}
              >
                {busy ? "결제 처리 중" : `${won(b.totalAmount)} 결제하기`}
              </button>
              <button type="button" className="btn w-full" disabled={busy} onClick={backToReview}>
                주문 확인으로 돌아가기
              </button>
              {!useToss && (
                <p className="text-center text-xs text-muted">
                  {payUnavailable
                    ? "결제 수단을 불러올 수 없어 지금은 결제할 수 없습니다"
                    : "토스 클라이언트 키가 없어 테스트 결제로 승인합니다"}
                </p>
              )}
            </>
          )}
        </>
      )}
    </div>
  );
}
