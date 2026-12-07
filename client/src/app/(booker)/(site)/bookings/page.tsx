"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { useApi } from "@/lib/api";
import { loginHrefHere } from "@/lib/auth";
import {
  BOOKING_BADGE,
  BOOKING_LABEL,
  PAYMENT_CONFIRMING_BADGE,
  PAYMENT_CONFIRMING_LABEL,
  scheduleText,
  won,
} from "@/lib/format";
import type { BookingStatus, BookingSummary, Page } from "@/lib/types";
import { Empty, ErrorBox, ListSkeleton, PageTitle, Pagination, Poster } from "@/components/ui";

const FILTERS: { value: BookingStatus | ""; label: string }[] = [
  { value: "", label: "전체" },
  { value: "PENDING", label: "결제 대기" },
  { value: "PAID", label: "예매 완료" },
  { value: "PARTIAL_CANCELED", label: "부분 취소" },
  { value: "CANCELED", label: "취소" },
];

// 검색 조건은 "검색"을 눌렀을 때만 바꾼다. 글자를 칠 때마다 부르면 한 글자마다 요청이 나간다.
type Search = { title: string; from: string; to: string };
const EMPTY: Search = { title: "", from: "", to: "" };

export default function BookingsPage() {
  const router = useRouter();
  const [status, setStatus] = useState<BookingStatus | "">("");
  const [page, setPage] = useState(0);
  const [draft, setDraft] = useState<Search>(EMPTY);
  const [search, setSearch] = useState<Search>(EMPTY);
  const { data, error, loading, refreshing, reload } = useApi<Page<BookingSummary>>(
    "/api/v1/bookings",
    { status, ...search, page, size: 10 },
    { keepPrevious: true },
  );

  // 화면을 그리는 도중에 이동하면 React 가 경고한다. 로그인이 풀렸으면 그린 뒤에 이동한다.
  const unauthorized = error?.status === 401;
  useEffect(() => {
    if (unauthorized) router.push(loginHrefHere());
  }, [unauthorized, router]);
  if (unauthorized) return null;

  return (
    <>
      <PageTitle title="내 예매" />
      <form
        className="mb-4 flex flex-wrap items-end gap-2"
        onSubmit={(e) => {
          e.preventDefault();
          setPage(0);
          setSearch({ ...draft, title: draft.title.trim() });
        }}
      >
        <input
          className="input min-w-0 flex-1 basis-48 rounded-full"
          placeholder="공연 제목"
          aria-label="공연 제목"
          value={draft.title}
          maxLength={100}
          onChange={(e) => setDraft({ ...draft, title: e.target.value })}
        />
        {/* 폰에서는 두 날짜가 한 줄에 반씩 들어가게 묶는다 */}
        <div className="flex w-full items-center gap-2 sm:w-auto">
          <input
            className="input min-w-0 flex-1 sm:w-40 sm:flex-none"
            type="date"
            aria-label="예매한 날짜 시작"
            value={draft.from}
            max={draft.to || undefined}
            onChange={(e) => setDraft({ ...draft, from: e.target.value })}
          />
          <span className="text-muted">~</span>
          <input
            className="input min-w-0 flex-1 sm:w-40 sm:flex-none"
            type="date"
            aria-label="예매한 날짜 끝"
            value={draft.to}
            min={draft.from || undefined}
            onChange={(e) => setDraft({ ...draft, to: e.target.value })}
          />
        </div>
        <button type="submit" className="btn btn-dark">
          검색
        </button>
        {(search.title || search.from || search.to) && (
          <button
            type="button"
            className="btn"
            onClick={() => {
              setDraft(EMPTY);
              setSearch(EMPTY);
              setPage(0);
            }}
          >
            초기화
          </button>
        )}
      </form>

      {/* 폰에서는 줄을 바꾸지 않고 옆으로 밀어 본다. 다섯 개가 두 줄로 넘어가면 "취소"만 혼자 떨어진다 */}
      <div className="no-scrollbar -mx-4 mb-5 flex gap-2 overflow-x-auto px-4 sm:mx-0 sm:flex-wrap sm:px-0">
        {FILTERS.map((f) => (
          <button
            key={f.value || "ALL"}
            type="button"
            className={`btn shrink-0 ${status === f.value ? "btn-dark" : ""}`}
            onClick={() => {
              setStatus(f.value);
              setPage(0);
            }}
          >
            {f.label}
          </button>
        ))}
      </div>

      {loading && <ListSkeleton />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && (
        <Empty
          action={
            // 조건을 걸어 0건이면 공연을 찾으러 갈 게 아니라 조건을 바꿔야 해서 버튼을 두지 않는다
            status === "" && search === EMPTY ? (
              <Link href="/performances" className="btn btn-primary">
                공연 보러 가기
              </Link>
            ) : undefined
          }
        >
          예매 내역이 없습니다
        </Empty>
      )}
      {data && data.content.length > 0 && (
        <>
          <ul className={`space-y-3 ${refreshing ? "refreshing" : ""}`} aria-busy={refreshing}>
            {data.content.map((b) => {
              // 전체 취소된 예매에는 붙이지 않는다. 환불을 기다리거나 결제할 수 없다는 것을 알려야 하는 예매만 표시한다.
              const scheduleCanceled = b.scheduleStatus === "CANCELED" && b.status !== "CANCELED";
              return (
                <li key={b.bookingId}>
                  <Link
                    // 취소된 회차의 결제 대기 예매는 결제할 수 없어 안내가 있는 상세로 보낸다.
                    // 결제 결과를 확인하는 중인 예매도 다시 결제하면 두 번 결제될 수 있어서 상세로 보낸다.
                    href={
                      b.status === "PENDING" && !scheduleCanceled && !b.paymentConfirming
                        ? `/bookings/${b.bookingId}/pay`
                        : `/bookings/${b.bookingId}`
                    }
                    className="card flex gap-4 p-4 transition-colors hover:border-[rgba(25,27,33,0.35)]"
                  >
                    <div className="w-16 shrink-0">
                      <Poster title={b.performanceTitle} url={b.posterUrl} className="!rounded" />
                    </div>
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2">
                        {b.paymentConfirming ? (
                          <span className={PAYMENT_CONFIRMING_BADGE}>{PAYMENT_CONFIRMING_LABEL}</span>
                        ) : (
                          <span className={BOOKING_BADGE[b.status]}>{BOOKING_LABEL[b.status]}</span>
                        )}
                        {scheduleCanceled && <span className="badge badge-accent">회차 취소</span>}
                        <span className="text-xs text-muted">{b.bookingNo}</span>
                      </div>
                      <p className="mt-1 truncate font-medium">{b.performanceTitle}</p>
                      <p className="text-sm text-muted">
                        {scheduleText(b.scheduleStartAt, b.scheduleStatus)} · {b.seatCount}매
                      </p>
                    </div>
                    <p className="self-center text-sm font-medium">{won(b.totalAmount)}</p>
                  </Link>
                </li>
              );
            })}
          </ul>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </>
      )}
    </>
  );
}
