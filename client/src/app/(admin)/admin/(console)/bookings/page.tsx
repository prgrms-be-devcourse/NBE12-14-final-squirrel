"use client";

import Link from "next/link";
import { useState } from "react";
import { useApi } from "@/lib/api";
import { BOOKING_BADGE, BOOKING_LABEL, dateTimeText, won } from "@/lib/format";
import type { AdminBookingSummary, BookingStatus, Page } from "@/lib/types";
import { ConsoleTitle, Table } from "@/components/console";
import { Empty, ErrorBox, Loading, Pagination } from "@/components/ui";

// 전체 예매 목록 (ADM-08). 문의·분쟁에 응대할 때 예매를 찾는다. 상태를 비우면 만료까지 모든 상태다.
const STATUSES: { value: BookingStatus; label: string }[] = [
  { value: "PENDING", label: "결제 대기" },
  { value: "PAID", label: "예매 완료" },
  { value: "PARTIAL_CANCELED", label: "부분 취소" },
  { value: "CANCELED", label: "전체 취소" },
  { value: "EXPIRED", label: "기한 만료" },
];

type Search = { title: string; from: string; to: string };
const EMPTY: Search = { title: "", from: "", to: "" };

export default function AdminBookingsPage() {
  const [statuses, setStatuses] = useState<BookingStatus[]>([]);
  const [draft, setDraft] = useState<Search>(EMPTY);
  const [search, setSearch] = useState<Search>(EMPTY);
  const [page, setPage] = useState(0);
  const { data, error, loading, refreshing, reload } = useApi<Page<AdminBookingSummary>>(
    "/api/v1/admin/bookings",
    { status: statuses, ...search, page, size: 20 },
    { keepPrevious: true },
  );

  return (
    <>
      <ConsoleTitle title="예매 조회" sub="모든 예매를 최신 예매순으로 봅니다" />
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
          <input className="input" value={draft.title} maxLength={100} onChange={(e) => setDraft({ ...draft, title: e.target.value })} />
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
          <span className="text-xs text-muted">상태 (비우면 전체)</span>
          {STATUSES.map((s) => (
            <button
              key={s.value}
              type="button"
              className="chip"
              aria-pressed={statuses.includes(s.value)}
              onClick={() => {
                setPage(0);
                setStatuses((c) => (c.includes(s.value) ? c.filter((x) => x !== s.value) : [...c, s.value]));
              }}
            >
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
          <Table head={["예매번호", "상태", "공연 · 회차", "주문자", "매수", "결제 금액", "예매 시각"]}>
            {data.content.map((b) => (
              <tr key={b.bookingId}>
                <td className="px-5 py-3 whitespace-nowrap">
                  <Link href={`/admin/bookings/${b.bookingId}`} className="font-medium hover:underline">
                    {b.bookingNo}
                  </Link>
                </td>
                <td className="px-5 py-3">
                  <span className={BOOKING_BADGE[b.status]}>{BOOKING_LABEL[b.status]}</span>
                </td>
                <td className="max-w-64 px-5 py-3">
                  <span className="block truncate">{b.performanceTitle}</span>
                  <span className="block text-xs text-muted">{dateTimeText(b.scheduleStartAt)}</span>
                </td>
                <td className="px-5 py-3">
                  {b.ordererName}
                  <span className="block text-xs text-muted">예매자 {b.userId} · 사업체 {b.businessId}</span>
                </td>
                <td className="px-5 py-3">{b.seatCount}매</td>
                <td className="px-5 py-3 whitespace-nowrap">{won(b.totalAmount)}</td>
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
