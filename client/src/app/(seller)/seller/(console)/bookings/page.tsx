"use client";

import Link from "next/link";
import { useState } from "react";
import { useApi } from "@/lib/api";
import { carrierName } from "@/lib/delivery";
import { BOOKING_BADGE, BOOKING_LABEL, dateTimeText, gradeLabel, won } from "@/lib/format";
import type { BookingStatus, Page, SellerBookingSummary, TicketGroup } from "@/lib/types";
import { ConsoleTitle, Table } from "@/components/console";
import { Empty, ErrorBox, Loading, Pagination } from "@/components/ui";

// 내 사업체 예매 검색 (SLR-23). 공연을 하나씩 열지 않고 모든 공연의 예매를 한곳에서 찾는다.
// 상태를 고르지 않으면 서버가 남은 표가 있는 예매(예매 완료·부분 취소)만 준다.
const STATUSES: { value: BookingStatus; label: string }[] = [
  { value: "PAID", label: "예매 완료" },
  { value: "PARTIAL_CANCELED", label: "부분 취소" },
  { value: "CANCELED", label: "전체 취소" },
  { value: "PENDING", label: "결제 대기" },
  { value: "EXPIRED", label: "기한 만료" },
];

type Search = { title: string; from: string; to: string };
const EMPTY: Search = { title: "", from: "", to: "" };

const groupText = (groups: TicketGroup[]) => groups.map((g) => `${gradeLabel(g.gradeName)} ${g.count}매`).join(", ");

export default function SellerBookingsPage() {
  const [statuses, setStatuses] = useState<BookingStatus[]>([]);
  const [draft, setDraft] = useState<Search>(EMPTY);
  const [search, setSearch] = useState<Search>(EMPTY);
  const [page, setPage] = useState(0);
  const { data, error, loading, refreshing, reload } = useApi<Page<SellerBookingSummary>>(
    "/api/v1/seller/bookings",
    { status: statuses, ...search, page, size: 20 },
    { keepPrevious: true },
  );

  function toggleStatus(value: BookingStatus) {
    setPage(0);
    setStatuses((current) => (current.includes(value) ? current.filter((s) => s !== value) : [...current, value]));
  }

  return (
    <>
      <ConsoleTitle title="예매 조회" sub="우리 회사 모든 공연의 예매를 찾습니다. 금액은 수수료를 뺀 표값입니다" />

      <form
        className="card mb-5 flex flex-wrap items-end gap-3 p-4"
        onSubmit={(e) => {
          e.preventDefault();
          setPage(0);
          setSearch({ ...draft, title: draft.title.trim() });
        }}
      >
        <label className="block min-w-0 flex-1 basis-56">
          <span className="label">공연 제목</span>
          <input
            className="input"
            placeholder="일부만 입력해도 찾습니다"
            value={draft.title}
            maxLength={100}
            onChange={(e) => setDraft({ ...draft, title: e.target.value })}
          />
        </label>
        <label className="block">
          <span className="label">예매일 시작</span>
          <input className="input w-40" type="date" value={draft.from} max={draft.to || undefined} onChange={(e) => setDraft({ ...draft, from: e.target.value })} />
        </label>
        <label className="block">
          <span className="label">예매일 끝</span>
          <input className="input w-40" type="date" value={draft.to} min={draft.from || undefined} onChange={(e) => setDraft({ ...draft, to: e.target.value })} />
        </label>
        <button type="submit" className="btn btn-primary">
          검색
        </button>
        <div className="flex basis-full flex-wrap items-center gap-2">
          <span className="text-xs text-muted">상태 (여러 개 선택, 비우면 남은 표 있음)</span>
          {STATUSES.map((s) => (
            <button key={s.value} type="button" className="chip" aria-pressed={statuses.includes(s.value)} onClick={() => toggleStatus(s.value)}>
              {s.label}
            </button>
          ))}
        </div>
      </form>

      {loading && <Loading />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty>조건에 맞는 예매가 없습니다</Empty>}
      {data && data.content.length > 0 && (
        <div className={refreshing ? "refreshing" : ""}>
          <p className="mb-2 text-sm text-secondary">{data.totalElements.toLocaleString("ko-KR")}건</p>
          <Table head={["예매번호", "상태", "공연 · 회차", "주문자", "표", "표 금액", "수령", "예매 시각"]}>
            {data.content.map((b) => (
              <tr key={b.bookingId}>
                <td className="px-5 py-3 font-medium whitespace-nowrap">
                  <Link href={`/seller/bookings/${b.bookingId}`} className="hover:underline">
                    {b.bookingNo}
                  </Link>
                </td>
                <td className="px-5 py-3">
                  <span className={BOOKING_BADGE[b.status]}>{BOOKING_LABEL[b.status]}</span>
                </td>
                <td className="max-w-64 px-5 py-3">
                  <Link href={`/seller/performances/${b.performanceId}`} className="block truncate hover:underline">
                    {b.performanceTitle}
                  </Link>
                  <span className="block text-xs text-muted">{dateTimeText(b.scheduleStartAt)}</span>
                </td>
                <td className="px-5 py-3">
                  {b.ordererName}
                  <span className="block text-xs text-muted">{b.ordererPhone}</span>
                </td>
                <td className="px-5 py-3">
                  {b.tickets.length > 0 ? groupText(b.tickets) : "-"}
                  {b.canceledSeatCount > 0 && <span className="block text-xs text-muted">취소 {groupText(b.canceledTickets)}</span>}
                </td>
                <td className="px-5 py-3 whitespace-nowrap">{won(b.ticketAmount)}</td>
                <td className="px-5 py-3">
                  {b.receiveType === "DELIVERY" ? "배송" : "현장"}
                  {b.delivery && (
                    <span className="block text-xs text-muted">
                      {b.delivery.carrier ? `${carrierName(b.delivery.carrier)} ${b.delivery.trackingNo}` : "발송 전"}
                    </span>
                  )}
                </td>
                <td className="px-5 py-3 whitespace-nowrap text-muted">{dateTimeText(b.createdAt)}</td>
              </tr>
            ))}
          </Table>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </div>
      )}
    </>
  );
}
