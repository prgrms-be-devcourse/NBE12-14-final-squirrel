"use client";

import Link from "next/link";
import { useApi } from "@/lib/api";
import { carrierName } from "@/lib/delivery";
import { BOOKING_BADGE, BOOKING_LABEL, dateTimeText, gradeLabel, won } from "@/lib/format";
import { useRouteParams } from "@/lib/route-params";
import type { SellerBookingSummary, TicketGroup } from "@/lib/types";
import { ConsoleTitle, Panel } from "@/components/console";
import { ErrorBox, Loading } from "@/components/ui";

const groupText = (groups: TicketGroup[]) => groups.map((g) => `${gradeLabel(g.gradeName)} ${g.count}매`).join(", ");

// 내 사업체 예매 상세 (SLR-18). 남의 사업체 예매는 서버가 404 로 답한다.
export default function SellerBookingDetailPage() {
  const { id } = useRouteParams<{ id: string }>("/seller/bookings/[id]");
  const { data: b, error, loading, reload } = useApi<SellerBookingSummary>(`/api/v1/seller/bookings/${id}`);

  if (loading) return <Loading />;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!b) return null;

  return (
    <>
      <ConsoleTitle
        title={b.bookingNo}
        sub={`${b.performanceTitle} · ${dateTimeText(b.scheduleStartAt)}`}
        back={{ href: "/seller/bookings", label: "예매 조회" }}
        actions={<span className={BOOKING_BADGE[b.status]}>{BOOKING_LABEL[b.status]}</span>}
      />
      <div className="grid gap-6 xl:grid-cols-2">
        <Panel title="표·금액">
          <dl className="grid grid-cols-[96px_1fr] gap-x-4 gap-y-2 text-sm">
            <dt className="text-muted">표</dt>
            <dd>{b.tickets.length > 0 ? groupText(b.tickets) : "-"}</dd>
            {b.canceledSeatCount > 0 && (
              <>
                <dt className="text-muted">취소한 표</dt>
                <dd>{groupText(b.canceledTickets)}</dd>
              </>
            )}
            <dt className="text-muted">표 금액</dt>
            <dd className="font-medium">{won(b.ticketAmount)}</dd>
          </dl>
        </Panel>
        <Panel title="주문자·수령">
          <dl className="grid grid-cols-[96px_1fr] gap-x-4 gap-y-2 text-sm">
            <dt className="text-muted">주문자</dt>
            <dd>
              {b.ordererName} · {b.ordererPhone}
            </dd>
            <dt className="text-muted">수령</dt>
            <dd>
              {b.receiveType === "DELIVERY" ? "배송" : "현장 수령"}
              {b.delivery && (
                <span className="block text-xs text-muted">
                  {b.delivery.recipientName} · {b.delivery.recipientPhone} · {b.delivery.recipientAddress}
                  <br />
                  {b.delivery.trackingNo ? `${carrierName(b.delivery.carrier ?? "")} ${b.delivery.trackingNo}` : "발송 전"}
                  {b.delivery.shippedAt && ` · ${dateTimeText(b.delivery.shippedAt)}`}
                </span>
              )}
            </dd>
          </dl>
        </Panel>
        <Panel title="일시">
          <dl className="grid grid-cols-[96px_1fr] gap-x-4 gap-y-2 text-sm">
            <dt className="text-muted">예매</dt>
            <dd>{dateTimeText(b.createdAt)}</dd>
            <dt className="text-muted">공연</dt>
            <dd>
              <Link href={`/seller/performances/${b.performanceId}`} className="underline underline-offset-4">
                {b.performanceTitle}
              </Link>
            </dd>
          </dl>
        </Panel>
      </div>
    </>
  );
}
