"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { PUBLIC_LIST_STALE_MS, useApi } from "@/lib/api";
import { GENRE_LABEL, REGIONS } from "@/lib/format";
import type { Genre, Page, PerformanceSummary } from "@/lib/types";
import { PerformanceCard } from "@/components/performance-card";
import { Empty, ErrorBox, PageTitle, Pagination, PosterGridSkeleton } from "@/components/ui";

const GENRES: Genre[] = ["CONCERT", "MUSICAL", "PLAY", "CLASSIC", "ETC"];
// 서버가 거를 수 있는 판매 상태는 이 둘뿐이다. (PFM-01 saleStatus) 오픈 예정은 곧 열리는 순으로 본다
const SALE_FILTERS = [
  ["", "전체"],
  ["ON_SALE", "예매 중"],
  ["UPCOMING", "오픈 예정"],
] as const;

export default function PerformancesPage() {
  const router = useRouter();
  const searchParams = useSearchParams();
  // 장르·지역·검색어는 주소에 담아 두면 헤더 검색창, 메인의 장르·지역 링크, 뒤로 가기가 그대로 동작한다
  const genre = searchParams.get("genre") ?? "";
  const rawRegion = searchParams.get("region") ?? "";
  const region = REGIONS.includes(rawRegion) ? rawRegion : "";
  const keyword = searchParams.get("keyword") ?? "";
  const rawSale = searchParams.get("saleStatus") ?? "";
  const saleStatus = SALE_FILTERS.some(([value]) => value === rawSale) ? rawSale : "";

  const [page, setPage] = useState(0);

  const { data, error, loading, refreshing, reload } = useApi<Page<PerformanceSummary>>(
    "/api/v1/performances",
    { genre, region, keyword, saleStatus, sort: saleStatus === "UPCOMING" ? "SALE_OPEN" : "", page, size: 12 },
    { staleMs: PUBLIC_LIST_STALE_MS, keepPrevious: true },
  );

  // 장르·판매 상태·지역 중 하나를 바꾸고 나머지 조건은 주소에 그대로 둔다
  function choose(name: "genre" | "saleStatus" | "region", value: string) {
    setPage(0);
    const params = new URLSearchParams();
    const next = { genre, saleStatus, region, keyword, [name]: value };
    Object.entries(next).forEach(([k, v]) => v && params.set(k, v));
    const text = params.toString();
    router.replace(text ? `/performances?${text}` : "/performances");
  }

  const saleLabel = SALE_FILTERS.find(([value]) => value === saleStatus)?.[1];
  const base = keyword ? `“${keyword}” 검색 결과` : genre ? GENRE_LABEL[genre as Genre] ?? "공연" : "전체 공연";
  // 지역도 제목에 넣는다. 서울처럼 공연 대부분이 몰린 지역은 목록만 봐서는 걸러졌는지 알 수 없다
  const title = [saleStatus && saleLabel, region, base].filter(Boolean).join(" · ");

  return (
    <>
      <PageTitle title={title} sub={data ? `${data.totalElements}개의 공연` : undefined} />

      <div className="mb-4 flex gap-2" role="group" aria-label="판매 상태">
        {SALE_FILTERS.map(([value, label]) => (
          <button
            key={value || "ALL"}
            type="button"
            className="chip"
            aria-pressed={saleStatus === value}
            onClick={() => choose("saleStatus", value)}
          >
            {label}
          </button>
        ))}
      </div>

      <div className="mb-10 flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="no-scrollbar -mx-4 flex gap-2 overflow-x-auto px-4 sm:mx-0 sm:flex-wrap sm:px-0" role="group" aria-label="장르">
          {[["", "전체 장르"], ...GENRES.map((g) => [g, GENRE_LABEL[g]])].map(([value, label]) => (
            <button
              key={value || "ALL"}
              type="button"
              className="chip"
              aria-pressed={genre === value}
              onClick={() => choose("genre", value)}
            >
              {label}
            </button>
          ))}
        </div>
        <select
          className="input w-32 shrink-0 rounded-full"
          value={region}
          onChange={(event) => choose("region", event.target.value)}
          aria-label="지역"
        >
          <option value="">전체 지역</option>
          {REGIONS.map((r) => (
            <option key={r} value={r}>
              {r}
            </option>
          ))}
        </select>
      </div>

      {loading && <PosterGridSkeleton />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty>조건에 맞는 공연이 없습니다</Empty>}

      {data && data.content.length > 0 && (
        <>
          <ul
            className={`grid grid-cols-2 gap-x-5 gap-y-10 md:grid-cols-3 lg:grid-cols-4 ${refreshing ? "refreshing" : ""}`}
            aria-busy={refreshing}
          >
            {data.content.map((p) => (
              <li key={p.performanceId}>
                <PerformanceCard p={p} />
              </li>
            ))}
          </ul>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </>
      )}
    </>
  );
}
