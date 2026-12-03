"use client";

import Link from "next/link";
import { useApi } from "@/lib/api";
import { PAYMENT_LABEL } from "@/lib/console";
import { carrierName } from "@/lib/delivery";
import { BOOKING_BADGE, BOOKING_LABEL, dateTimeText, gradeLabel, scheduleText, won } from "@/lib/format";
import { useRouteParams } from "@/lib/route-params";
import type { AdminBookingDetail } from "@/lib/types";
import { ConsoleTitle, Panel } from "@/components/console";
import { ErrorBox, Loading } from "@/components/ui";

// 예매 상세 (ADM-09). 예매자 상세와 같은 내용에 예매자·사업체 번호를 더해 문의·분쟁 응대에 쓴다.
export default function AdminBookingDetailPage() {
  const { id } = useRouteParams<{ id: string }>("/admin/bookings/[id]");
  const { data, error, loading, reload } = useApi<AdminBookingDetail>(`/api/v1/admin/bookings/${id}`);

  if (loading) return <Loading />;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return null;
  const b = data.booking;

  return (
    <>
      <ConsoleTitle
        title={b.bookingNo}
        sub={`${b.performance.title} · ${scheduleText(b.schedule.startAt, b.schedule.status)}`}
        back={{ href: "/admin/bookings", label: "예매 목록" }}
        actions={<span className={BOOKING_BADGE[b.status]}>{BOOKING_LABEL[b.status]}</span>}
      />
      <div className="grid gap-6 xl:grid-cols-2">
        <Panel title="좌석">
          <ul className="divide-y divide-line text-sm">
            {b.seats.map((s) => (
              <li key={s.bookingSeatId} className="flex justify-between gap-4 py-2">
                <span className={s.active ? "" : "text-muted line-through"}>
                  {s.zoneName} {s.rowLabel} {s.seatNumber}번 <span className="text-muted">{gradeLabel(s.gradeName)}</span>
                </span>
                <span className="text-right">
                  {won(s.price)}
                  {!s.active && (
                    <span className="block text-xs text-muted">
                      {s.canceledAt ? dateTimeText(s.canceledAt) : ""} 취소 · 수수료 {won(s.cancelFee ?? 0)}
                    </span>
                  )}
                </span>
              </li>
            ))}
          </ul>
        </Panel>
        <Panel title="금액">
          <dl className="grid grid-cols-[96px_1fr] gap-x-4 gap-y-2 text-sm">
            <dt className="text-muted">티켓</dt>
            <dd>{won(b.ticketAmount)}</dd>
            <dt className="text-muted">예매 수수료</dt>
            <dd>{won(b.bookingFeeAmount)}</dd>
            <dt className="text-muted">결제 금액</dt>
            <dd className="font-medium">{won(b.totalAmount)}</dd>
            <dt className="text-muted">환불 금액</dt>
            <dd>{won(b.refundedAmount)}</dd>
            <dt className="text-muted">결제</dt>
            <dd>
              {b.payment
                ? `${b.payment.method} · ${PAYMENT_LABEL[b.payment.status] ?? b.payment.status} · ${b.payment.approvedAt ? dateTimeText(b.payment.approvedAt) : "-"}`
                : "없음"}
            </dd>
          </dl>
        </Panel>
        <Panel title="주문자·수령">
          <dl className="grid grid-cols-[96px_1fr] gap-x-4 gap-y-2 text-sm">
            <dt className="text-muted">주문자</dt>
            <dd>
              {b.orderer.name} · {b.orderer.phone} · {b.orderer.email}
            </dd>
            <dt className="text-muted">예매자 번호</dt>
            <dd>{data.userId}</dd>
            <dt className="text-muted">사업체</dt>
            <dd>
              <Link href={`/admin/businesses/${data.businessId}`} className="underline underline-offset-4">
                사업체 {data.businessId}
              </Link>
            </dd>
            <dt className="text-muted">수령</dt>
            <dd>
              {b.receiveType === "DELIVERY" ? "배송" : "현장 수령"}
              {b.delivery && (
                <span className="block text-xs text-muted">
                  {b.delivery.recipientName} · {b.delivery.recipientPhone} · {b.delivery.recipientAddress}
                  <br />
                  {b.delivery.trackingNo ? `${carrierName(b.delivery.carrier ?? "")} ${b.delivery.trackingNo}` : "발송 전"}
                </span>
              )}
            </dd>
          </dl>
        </Panel>
        <Panel title="일시">
          <dl className="grid grid-cols-[96px_1fr] gap-x-4 gap-y-2 text-sm">
            <dt className="text-muted">예매</dt>
            <dd>{dateTimeText(b.createdAt)}</dd>
            {b.expiresAt && (
              <>
                <dt className="text-muted">결제 기한</dt>
                <dd>{dateTimeText(b.expiresAt)}</dd>
              </>
            )}
            {b.canceledAt && (
              <>
                <dt className="text-muted">취소</dt>
                <dd>{dateTimeText(b.canceledAt)}</dd>
              </>
            )}
          </dl>
        </Panel>
      </div>
    </>
  );
}
