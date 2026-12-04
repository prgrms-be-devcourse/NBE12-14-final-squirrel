"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { PUBLIC_LIST_STALE_MS, useApi } from "@/lib/api";
import { GENRE_LABEL } from "@/lib/format";
import type { Genre, Page, PerformanceSummary } from "@/lib/types";
import { PerformanceCard } from "@/components/performance-card";
import { Empty, ErrorBox, PageTitle, Pagination, PosterGridSkeleton } from "@/components/ui";

// 서버에 지역 목록 API 가 없어서 공연장이 있는 지역을 적어 둔다. (시드의 인스파이어 아레나는 인천)
// 공연장 지역은 정확히 같은 값으로만 걸러지므로, 새 지역의 공연장을 등록하면 여기에도 더해야 한다.
const REGIONS = ["서울", "경기", "인천", "부산"];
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
  // 장르와 검색어는 주소에 담아 두면 헤더 검색창, 메인의 장르 링크, 뒤로 가기가 그대로 동작한다
  const genre = searchParams.get("genre") ?? "";
  const keyword = searchParams.get("keyword") ?? "";
  const rawSale = searchParams.get("saleStatus") ?? "";
  const saleStatus = SALE_FILTERS.some(([value]) => value === rawSale) ? rawSale : "";

  const [region, setRegion] = useState("");
  const [page, setPage] = useState(0);

  const { data, error, loading, refreshing, reload } = useApi<Page<PerformanceSummary>>(
    "/api/v1/performances",
    { genre, region, keyword, saleStatus, sort: saleStatus === "UPCOMING" ? "SALE_OPEN" : "", page, size: 12 },
    { staleMs: PUBLIC_LIST_STALE_MS, keepPrevious: true },
  );

  // 장르·판매 상태 중 하나를 바꾸고 나머지 조건은 주소에 그대로 둔다
  function choose(name: "genre" | "saleStatus", value: string) {
    setPage(0);
    const params = new URLSearchParams();
    const next = { genre, saleStatus, keyword, [name]: value };
    Object.entries(next).forEach(([k, v]) => v && params.set(k, v));
    const text = params.toString();
    router.replace(text ? `/performances?${text}` : "/performances");
  }

  const saleLabel = SALE_FILTERS.find(([value]) => value === saleStatus)?.[1];
  const base = keyword ? `“${keyword}” 검색 결과` : genre ? GENRE_LABEL[genre as Genre] ?? "공연" : "전체 공연";
  const title = saleStatus && saleLabel ? `${saleLabel} · ${base}` : base;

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
          onChange={(event) => {
            setRegion(event.target.value);
            setPage(0);
          }}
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
