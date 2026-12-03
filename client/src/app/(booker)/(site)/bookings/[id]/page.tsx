"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { useRouteParams } from "@/lib/route-params";
import { loginHrefHere } from "@/lib/auth";
import { ApiError, api, useApi } from "@/lib/api";
import { carrierName } from "@/lib/delivery";
import {
  BOOKING_BADGE,
  BOOKING_LABEL,
  PAYMENT_CONFIRMING_BADGE,
  PAYMENT_CONFIRMING_LABEL,
  dateTimeText,
  gradeLabel,
  won,
  scheduleText,
} from "@/lib/format";
import type { BookingDetail, CancelResult } from "@/lib/types";
import { Ticket } from "@/components/ticket";
import { ErrorBox, Loading } from "@/components/ui";

export default function BookingDetailPage() {
  const { id } = useRouteParams<{ id: string }>("/bookings/[id]");
  const router = useRouter();
  const { data: b, error, loading, reload } = useApi<BookingDetail>(`/api/v1/bookings/${id}`);

  const [selected, setSelected] = useState<number[]>([]);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  // 취소가 끝난 안내는 성공(초록), 실패·환불 지연은 경고(강조색)로 구분한다.
  const [messageOk, setMessageOk] = useState(false);

  // 화면을 그리는 도중에 이동하면 React 가 경고한다. 로그인이 풀렸으면 그린 뒤에 이동한다.
  const unauthorized = error?.status === 401;
  useEffect(() => {
    if (unauthorized) router.push(loginHrefHere());
  }, [unauthorized, router]);

  if (loading) return <Loading />;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!b) return null;

  const activeIds = b.seats.filter((s) => s.active).map((s) => s.bookingSeatId);
  const scheduleCanceled = b.schedule.status === "CANCELED";

  async function cancel(bookingSeatIds?: number[]) {
    if (!b) return;
    const target = bookingSeatIds ?? activeIds;
    const fee = Math.round(
      b.seats.filter((s) => target.includes(s.bookingSeatId)).reduce((sum, s) => sum + s.price, 0) *
        ((b.currentFeeRate ?? 0) / 100),
    );
    if (!window.confirm(`${target.length}매를 취소합니다. 취소 수수료는 약 ${won(fee)}입니다. 진행할까요?`)) {
      return;
    }
    setBusy(true);
    setMessage(null);
    setMessageOk(false);
    try {
      const result = await api<CancelResult>(`/api/v1/bookings/${b.bookingId}/cancel`, {
        method: "POST",
        body: bookingSeatIds ? { bookingSeatIds } : {},
      });
      setSelected([]);
      // 토스 환불이 실패해도 좌석 취소는 끝나 있다. 다시 누르면 "이미 취소된 좌석" 오류가 되므로 취소 버튼 대신 안내만 한다.
      setMessage(
        result.refund.status === "FAILED"
          ? `좌석은 취소했지만 환불 처리에 문제가 있어 ${won(result.refund.amount)} 환불이 지연되고 있습니다. 자동으로 다시 시도하며, 계속 안 되면 문의해 주세요. (수수료 ${won(result.cancelFeeTotal)})`
          : `취소했습니다. 환불 ${won(result.refund.amount)} (수수료 ${won(result.cancelFeeTotal)})`,
      );
      setMessageOk(result.refund.status !== "FAILED");
      reload();
    } catch (e) {
      setMessage(e instanceof ApiError ? e.message : "취소에 실패했습니다");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="mx-auto max-w-2xl space-y-6">
      <Link
        href="/bookings"
        className="inline-flex items-center gap-2 text-sm text-secondary transition-colors duration-150 hover:text-foreground"
      >
        <ArrowLeft size={16} strokeWidth={1.5} />내 예매
      </Link>

      {b.status === "PENDING" &&
        (scheduleCanceled ? (
          <p className="card p-6 text-sm">취소된 회차라 결제할 수 없습니다.</p>
        ) : b.paymentConfirming ? (
          // 토스에서는 이미 결제됐을 수 있어서 결제 버튼을 보여 주지 않는다. 서버의 보정 작업이 결과를 확정한다.
          <div className="card space-y-3 p-6 text-sm">
            <p className="font-medium">결제 결과를 확인하고 있습니다</p>
            <p className="text-secondary">
              결제가 확인되면 예매가 완료되고, 결제되지 않은 것으로 확인되면 예매가 만료되고 좌석이 풀립니다. 확인하는
              동안 좌석은 그대로 유지됩니다.
            </p>
            <button type="button" className="btn" onClick={reload}>
              결과 다시 확인
            </button>
          </div>
        ) : (
          <Link href={`/bookings/${b.bookingId}/pay`} className="btn btn-primary btn-lg w-full">
            결제하러 가기
          </Link>
        ))}

      <Ticket
        head={
          <>
            <div className="flex items-center gap-2">
              {b.paymentConfirming ? (
                <span className={PAYMENT_CONFIRMING_BADGE}>{PAYMENT_CONFIRMING_LABEL}</span>
              ) : (
                <span className={BOOKING_BADGE[b.status]}>{BOOKING_LABEL[b.status]}</span>
              )}
              <span className="text-xs text-muted">{b.bookingNo}</span>
            </div>
            <h1 className="mt-4 text-2xl leading-snug font-semibold">{b.performance.title}</h1>
            <p className="mt-1 flex items-center gap-2 text-sm text-secondary">
              {scheduleCanceled && <span className="badge badge-accent">회차 취소</span>}
              {scheduleText(b.schedule.startAt, b.schedule.status)}
            </p>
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
            {b.refundedAmount > 0 && (
              <div className="flex justify-between text-ok">
                <dt>환불 금액</dt>
                <dd>{won(b.refundedAmount)}</dd>
              </div>
            )}
          </dl>
        }
      >
        <ul className="divide-y divide-line text-sm">
          {b.seats.map((s) => (
            <li key={s.bookingSeatId} className="flex items-center justify-between gap-4 py-2">
              <label className="flex items-center gap-3">
                {b.cancelable && s.active && (
                  <input
                    type="checkbox"
                    checked={selected.includes(s.bookingSeatId)}
                    onChange={(e) =>
                      setSelected(
                        e.target.checked
                          ? [...selected, s.bookingSeatId]
                          : selected.filter((x) => x !== s.bookingSeatId),
                      )
                    }
                  />
                )}
                <span className={s.active ? "" : "text-muted line-through"}>
                  {s.zoneName} {s.rowLabel} {s.seatNumber}번
                  <span className="ml-2 text-muted">{gradeLabel(s.gradeName)}</span>
                </span>
              </label>
              <span className="text-right">
                {won(s.price)}
                {!s.active && (
                  <span className="block text-xs text-muted">취소 수수료 {won(s.cancelFee ?? 0)}</span>
                )}
              </span>
            </li>
          ))}
        </ul>
      </Ticket>

      <section className="card space-y-2 p-6 text-sm">
        <h2 className="mb-2 font-semibold">수령·결제 정보</h2>
        <p>
          <span className="text-muted">수령 </span>
          {b.receiveType === "DELIVERY" ? "배송" : "현장 수령"}
        </p>
        {b.delivery && (
          <>
            <p className="text-muted">
              {b.delivery.recipientName} · {b.delivery.recipientPhone} · {b.delivery.recipientAddress}
            </p>
            {/* 판매자가 송장을 넣으면 보인다 (SLR-41·42) */}
            <p>
              <span className="text-muted">배송 </span>
              {b.delivery.trackingNo
                ? `${carrierName(b.delivery.carrier ?? "")} ${b.delivery.trackingNo}`
                : "발송 준비 중입니다. 판매자가 발송하면 송장번호가 여기에 보입니다"}
            </p>
          </>
        )}
        {b.payment && b.payment.status === "DONE" && (
          <p>
            <span className="text-muted">결제 </span>
            {b.payment.method} {won(b.payment.amount)} · {dateTimeText(b.payment.approvedAt)}
          </p>
        )}
        <p>
          <span className="text-muted">주문자 </span>
          {b.orderer.name} · {b.orderer.email}
        </p>
      </section>

      {(b.status === "PAID" || b.status === "PARTIAL_CANCELED") && (
        <section className="card space-y-4 p-6">
          <h2 className="font-semibold">예매 취소</h2>
          {b.cancelable ? (
            <>
              <p className="text-sm text-muted">
                {b.postponeFreeCancel
                  ? `공연이 연기되어 ${
                      b.postponeFreeCancel.until ? `${dateTimeText(b.postponeFreeCancel.until)}까지` : "일정 확정 전까지"
                    } 수수료 없이 취소할 수 있습니다. 예매 수수료도 환불됩니다.`
                  : `지금 취소하면 티켓 금액의 ${b.currentFeeRate}%가 수수료로 차감됩니다. 예매 수수료는 환불됩니다.`}
              </p>
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  className="btn"
                  disabled={busy || selected.length === 0}
                  onClick={() => cancel(selected)}
                >
                  선택한 좌석 취소 ({selected.length})
                </button>
                <button type="button" className="btn" disabled={busy} onClick={() => cancel()}>
                  전체 취소
                </button>
              </div>
            </>
          ) : (
            <p className="text-sm text-muted">
              {scheduleCanceled
                ? "회차가 취소되어 환불을 처리하고 있습니다. 환불이 끝나면 예매가 취소로 바뀝니다. 카드사에 따라 입금까지 며칠 걸릴 수 있습니다. 하루가 지나도 취소로 바뀌지 않으면 문의해 주세요."
                : "지금은 취소할 수 없습니다. (공연 당일이거나 이미 모두 취소됨)"}
            </p>
          )}
        </section>
      )}

      {message && <p className={`text-sm ${messageOk ? "text-ok" : "text-accent-strong"}`}>{message}</p>}

      <p className="text-center text-sm text-secondary">
        이 예매에 대해 궁금한 점이 있나요?{" "}
        <Link href={`/inquiries/new?bookingId=${b.bookingId}`} className="font-medium underline underline-offset-4">
          문의하기
        </Link>
      </p>
    </div>
  );
}
