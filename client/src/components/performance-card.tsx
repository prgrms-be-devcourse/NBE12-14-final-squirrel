import Link from "next/link";
import { GENRE_LABEL, SALE_LABEL, dateText, timeText } from "@/lib/format";
import type { PerformanceSummary, SaleStatus } from "@/lib/types";
import { Poster } from "@/components/ui";

const SALE_BADGE: Record<SaleStatus, string> = {
  ON_SALE: "badge badge-accent",
  UPCOMING: "badge badge-warn",
  PAUSED: "badge badge-warn",
  POSTPONED: "badge badge-warn",
  SOLD_OUT: "badge",
  ENDED: "badge",
};

// "2026.12.06 (일)" → "26.12.06". 카드는 좁아서 요일을 빼고 연도를 두 자리로 줄인다
const shortDate = (iso: string) => dateText(iso).slice(2, 10);

function shortPeriod(first: string | null, last: string | null): string {
  if (!first) return "일정 미정";
  const a = shortDate(first);
  const b = last ? shortDate(last) : a;
  return a === b ? a : `${a} ~ ${b}`;
}

export function PerformanceCard({ p }: { p: PerformanceSummary }) {
  const postponed = p.saleStatus === "POSTPONED";
  const upcoming = p.saleStatus === "UPCOMING";
  const dim = postponed || p.saleStatus === "ENDED" || p.saleStatus === "SOLD_OUT" || p.saleStatus === "PAUSED";
  return (
    <Link href={`/performances/${p.performanceId}`} className="group block">
      <div
        className={`overflow-hidden rounded-xl ring-1 ring-line transition-opacity duration-150 ${dim ? "opacity-60 group-hover:opacity-100" : ""}`}
      >
        <Poster title={p.title} genre={p.genre} url={p.posterUrl} className="!rounded-none" />
      </div>
      {/* 오픈 예정은 예매자가 가장 먼저 찾는 값이 오픈 시각이라 제목 위에 둔다. 진한 강조색은 경고처럼 보여서 상세의 회차 시간과 같은 연한 빨강을 쓴다 */}
      {upcoming && (
        <p className="mt-3 text-[15px] font-bold text-[#e5674f]">
          {dateText(p.saleOpenAt).slice(5).replace(" ", "")} {timeText(p.saleOpenAt)} 오픈
        </p>
      )}
      <h3
        className={`${upcoming ? "mt-1" : "mt-3"} line-clamp-2 leading-snug font-semibold decoration-accent underline-offset-4 group-hover:underline`}
      >
        {p.title}
      </h3>
      <p className="mt-1.5 truncate text-sm text-muted">{p.venueName ?? "장소 미정"}</p>
      <p className="text-sm text-muted">{postponed ? "일정 미정" : shortPeriod(p.firstStartAt, p.lastStartAt)}</p>
      <div className="mt-2 flex flex-wrap gap-1">
        <span className={SALE_BADGE[p.saleStatus]}>{SALE_LABEL[p.saleStatus]}</span>
        <span className="badge">{GENRE_LABEL[p.genre]}</span>
      </div>
    </Link>
  );
}
