"use client";

import { ArrowRight, ChevronLeft, ChevronRight, Drama, Mic, Piano, Theater, Ticket } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { PUBLIC_LIST_STALE_MS, useApi } from "@/lib/api";
import { GENRE_COLOR, dateText, dateTimeText, periodText, timeText } from "@/lib/format";
import type { Genre, Page, PerformanceSummary } from "@/lib/types";
import { PerformanceCard } from "@/components/performance-card";
import { Poster, PosterRowSkeleton } from "@/components/ui";

const CONTAINER = "mx-auto w-full max-w-6xl px-4 sm:px-6";

const CATEGORIES: { genre: Genre | ""; label: string; icon: LucideIcon }[] = [
  { genre: "", label: "전체 공연", icon: Ticket },
  { genre: "CONCERT", label: "콘서트", icon: Mic },
  { genre: "MUSICAL", label: "뮤지컬", icon: Drama },
  { genre: "PLAY", label: "연극", icon: Theater },
  { genre: "CLASSIC", label: "클래식", icon: Piano },
];

const STEPS = [
  {
    no: "1",
    title: "구역을 고릅니다",
    body: "구역마다 등급, 가격, 남은 좌석 수를 보고 원하는 구역을 정합니다.",
  },
  {
    no: "2",
    title: "좌석을 직접 고릅니다",
    body: "열과 번호를 보고 좌석을 선택하면 7분간 잡아 둡니다. 1인 최대 매수는 공연마다 다릅니다.",
  },
  {
    no: "3",
    title: "결제하고, 필요하면 취소합니다",
    body: "취소 수수료는 공연일까지 남은 기간에 따라 달라지고, 예매 전에 공연 상세에서 확인할 수 있습니다.",
  },
];

// 배너 한 장. 포스터 한 장을 흐리게 키워 배경으로 깔아서 배너 색이 공연마다 포스터를 따라가게 한다.
// 포스터가 없으면 장르 색 배경에 장르 색 타일을 둔다.
function BannerSlide({ p }: { p: PerformanceSummary }) {
  const upcoming = p.saleStatus === "UPCOMING";
  return (
    <div
      className="relative h-full overflow-hidden rounded-3xl text-white"
      style={{ backgroundColor: GENRE_COLOR[p.genre] }}
    >
      {p.posterUrl && (
        <div
          aria-hidden
          className="absolute -inset-16 scale-110 bg-cover bg-center blur-3xl saturate-150"
          style={{ backgroundImage: `url("${p.posterUrl}")` }}
        />
      )}
      {/* 밝은 포스터에서도 왼쪽 글씨가 읽히게 왼쪽을 더 어둡게 덮는다 */}
      <div aria-hidden className="absolute inset-0 bg-gradient-to-r from-black/80 via-black/50 to-black/10" />
      <div className="relative flex h-full items-center justify-between gap-6 p-8 pb-14 sm:p-12 sm:pb-16 sm:pl-20">
        <div className="min-w-0 max-w-md">
          <span className="inline-flex rounded-full border border-white/25 bg-white/15 px-3 py-1 text-xs font-medium backdrop-blur-sm">
            {upcoming ? `${dateTimeText(p.saleOpenAt)} 오픈` : "지금 예매 중"}
          </span>
          <h2 className="mt-5 line-clamp-2 text-3xl leading-tight font-semibold break-keep sm:text-5xl">{p.title}</h2>
          <p className="mt-4 text-white/80">
            {p.venueName ?? "장소 미정"} · {periodText(p.firstStartAt, p.lastStartAt)}
          </p>
          <Link
            href={`/performances/${p.performanceId}`}
            className="mt-8 inline-flex h-12 items-center gap-2 rounded-full bg-white px-6 text-sm font-semibold text-foreground transition-transform duration-150 hover:scale-[1.03] active:scale-[0.98]"
          >
            {upcoming ? "자세히 보기" : "예매하기"}
            <ArrowRight size={16} strokeWidth={1.5} />
          </Link>
        </div>
        <div className="hidden w-44 shrink-0 sm:block md:w-56">
          <div className="overflow-hidden rounded-2xl shadow-[0_24px_60px_rgba(0,0,0,0.5)] ring-1 ring-white/20">
            <Poster title={p.title} genre={p.genre} url={p.posterUrl} className="!rounded-none" />
          </div>
        </div>
      </div>
    </div>
  );
}

const BANNER_INTERVAL_MS = 5000;

function Banner({ items }: { items: PerformanceSummary[] }) {
  const [rawIndex, setIndex] = useState(0);
  const count = items.length;
  // 다시 불러온 목록이 짧아져도 빈 칸에 멈추지 않게 지금 개수 안으로 맞춘다
  const index = rawIndex % count;
  // 끝에서 다음을 누르면 처음으로 돌아간다. 자동 넘김도 같은 방향으로 계속 돈다.
  const go = (next: number) => setIndex((next + count) % count);

  return (
    <div className="banner relative overflow-hidden" aria-roledescription="carousel">
      {/* 다음 배너가 오른쪽에 살짝 보이게 해서 넘겨 볼 수 있다는 걸 알린다 */}
      <div
        className="flex gap-4 transition-transform duration-700 [transition-timing-function:var(--ease)]"
        style={{ transform: `translateX(calc(${index} * (-92% - 16px)))` }}
      >
        {items.map((p, i) => (
          <div
            key={p.performanceId}
            className={`h-[320px] shrink-0 basis-[92%] transition-opacity duration-500 sm:h-[380px] ${i === index ? "" : "opacity-60"}`}
            aria-hidden={i !== index}
            inert={i !== index}
          >
            <BannerSlide p={p} />
          </div>
        ))}
      </div>
      {count > 1 && (
        <>
          <button
            type="button"
            aria-label="이전 배너"
            onClick={() => go(index - 1)}
            className="absolute top-1/2 left-4 hidden size-11 -translate-y-1/2 items-center justify-center rounded-full border border-white/25 bg-white/15 text-white backdrop-blur-md transition-colors duration-150 hover:bg-white/30 sm:flex"
          >
            <ChevronLeft size={20} strokeWidth={1.5} />
          </button>
          <button
            type="button"
            aria-label="다음 배너"
            onClick={() => go(index + 1)}
            className="absolute top-1/2 right-[9%] hidden size-11 -translate-y-1/2 items-center justify-center rounded-full border border-white/25 bg-white/15 text-white backdrop-blur-md transition-colors duration-150 hover:bg-white/30 sm:flex"
          >
            <ChevronRight size={20} strokeWidth={1.5} />
          </button>
          {/* 지금 배너는 길쭉한 막대로 남은 시간을 채우고, 막대가 다 차면 다음으로 넘어간다.
              마우스를 올리거나 키보드 포커스가 있으면 멈추고, 움직임 줄이기 설정이면 자동으로 넘기지 않는다. (globals.css) */}
          <div className="absolute bottom-5 left-8 flex items-center gap-1.5 sm:bottom-6 sm:left-20">
            {items.map((p, i) => (
              <button
                key={p.performanceId}
                type="button"
                aria-label={`${i + 1}번째 배너`}
                aria-current={i === index}
                onClick={() => go(i)}
                className={`relative h-1.5 overflow-hidden rounded-full bg-white/35 transition-[width] duration-300 ${i === index ? "w-8" : "w-1.5 hover:bg-white/60"}`}
              >
                {i === index && (
                  <span
                    key={index}
                    className="banner-progress absolute inset-y-0 left-0 rounded-full bg-white"
                    style={{ animationDuration: `${BANNER_INTERVAL_MS}ms` }}
                    onAnimationEnd={() => go(index + 1)}
                  />
                )}
              </button>
            ))}
          </div>
          <span className="absolute bottom-5 left-[calc(92%-88px)] rounded-full bg-black/45 px-3 py-1 text-xs font-medium text-white backdrop-blur-sm sm:bottom-6">
            {index + 1} / {count}
          </span>
        </>
      )}
    </div>
  );
}

// 한 화면(모바일 2개, 태블릿 4개, 데스크톱 5개)씩 넘겨 보는 포스터 줄. 헤더에 페이지 번호와 화살표를 둔다.
// 한 화면 개수는 CSS 너비로만 정하고, 페이지는 스크롤 위치에서 계산해서 손가락으로 밀어도 번호가 맞는다.
function PosterShelf({
  title,
  sub,
  href,
  items,
  children,
}: {
  title: string;
  sub: string;
  href: string;
  items: PerformanceSummary[];
  children?: React.ReactNode;
}) {
  const ref = useRef<HTMLUListElement>(null);
  const [page, setPage] = useState({ now: 1, total: 1 });

  const measure = useCallback(() => {
    const el = ref.current;
    if (!el) return;
    const gap = parseFloat(getComputedStyle(el).columnGap) || 0;
    const step = el.clientWidth + gap;
    const max = el.scrollWidth - el.clientWidth;
    // 마지막 화면은 덜 찰 수 있어서 끝까지 밀린 상태면 마지막 페이지로 본다.
    const total = Math.ceil(max / step - 0.01) + 1;
    setPage({ now: el.scrollLeft >= max - 1 ? total : Math.round(el.scrollLeft / step) + 1, total });
  }, []);

  useEffect(() => {
    measure();
    window.addEventListener("resize", measure);
    return () => window.removeEventListener("resize", measure);
  }, [measure, items.length]);

  const move = (dir: 1 | -1) => {
    const el = ref.current;
    if (!el) return;
    const gap = parseFloat(getComputedStyle(el).columnGap) || 0;
    el.scrollBy({ left: dir * (el.clientWidth + gap), behavior: "smooth" });
  };

  return (
    <>
      <SectionHeader title={title} sub={sub} href={href}>
        {page.total > 1 && (
          // 모바일은 손가락으로 밀어 넘기고, 제목 자리가 좁아서 화살표는 태블릿부터 보여 준다
          <div className="hidden items-center gap-2 sm:flex">
            <span className="text-sm text-muted tabular-nums">
              {page.now} / {page.total}
            </span>
            <ShelfButton label={`${title} 이전`} disabled={page.now === 1} onClick={() => move(-1)}>
              <ChevronLeft size={18} strokeWidth={1.5} />
            </ShelfButton>
            <ShelfButton label={`${title} 다음`} disabled={page.now === page.total} onClick={() => move(1)}>
              <ChevronRight size={18} strokeWidth={1.5} />
            </ShelfButton>
          </div>
        )}
      </SectionHeader>
      {children}
      <ul
        ref={ref}
        onScroll={measure}
        className="no-scrollbar flex snap-x snap-mandatory gap-4 overflow-x-auto pb-2 sm:gap-5"
      >
        {items.map((p) => (
          <li
            key={p.performanceId}
            className="relative shrink-0 basis-[calc((100%-16px)/2)] snap-start sm:basis-[calc((100%-60px)/4)] lg:basis-[calc((100%-80px)/5)]"
          >
            <PerformanceCard p={p} />
            {p.saleStatus === "UPCOMING" && (
              <span className="pointer-events-none absolute top-2.5 left-2.5 rounded-full bg-black/65 px-2.5 py-1 text-xs font-medium whitespace-nowrap text-white backdrop-blur-sm">
                {/* 카드가 좁아서 연도는 뺀다. 연도까지는 카드 아래 공연 기간과 상세에서 본다 */}
                {dateText(p.saleOpenAt).slice(5)} {timeText(p.saleOpenAt)} 오픈
              </span>
            )}
          </li>
        ))}
      </ul>
    </>
  );
}

function ShelfButton({
  label,
  disabled,
  onClick,
  children,
}: {
  label: string;
  disabled: boolean;
  onClick: () => void;
  children: React.ReactNode;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      disabled={disabled}
      onClick={onClick}
      className="flex size-9 items-center justify-center rounded-full border border-[rgba(25,27,33,0.15)] bg-white transition-colors duration-150 hover:border-[rgba(25,27,33,0.4)] disabled:cursor-default disabled:opacity-35 disabled:hover:border-[rgba(25,27,33,0.15)]"
    >
      {children}
    </button>
  );
}

function SectionHeader({
  title,
  sub,
  href,
  children,
}: {
  title: string;
  sub: string;
  href?: string;
  children?: React.ReactNode;
}) {
  return (
    <div className="mb-6 flex items-end justify-between gap-4">
      <div>
        <h2 className="text-2xl font-semibold">{title}</h2>
        <p className="mt-1 text-secondary">{sub}</p>
      </div>
      <div className="flex shrink-0 items-center gap-4">
        {href && (
          <Link
            href={href}
            className="inline-flex items-center gap-1 text-sm text-secondary transition-colors duration-150 hover:text-foreground"
          >
            전체 보기
            <ChevronRight size={16} strokeWidth={1.5} />
          </Link>
        )}
        {children}
      </div>
    </div>
  );
}

export default function LandingPage() {
  // 섹션마다 서버가 판매 상태로 걸러 20개씩 준다. 한 목록을 나누면 최근 등록이 한쪽에 몰렸을 때 다른 섹션이 빈다
  const onSaleList = useApi<Page<PerformanceSummary>>(
    "/api/v1/performances",
    { saleStatus: "ON_SALE", size: 20 },
    { staleMs: PUBLIC_LIST_STALE_MS },
  );
  const upcomingList = useApi<Page<PerformanceSummary>>(
    "/api/v1/performances",
    { saleStatus: "UPCOMING", sort: "SALE_OPEN", size: 20 },
    { staleMs: PUBLIC_LIST_STALE_MS },
  );
  const onSale = onSaleList.data?.content ?? [];
  const upcoming = upcomingList.data?.content ?? [];
  const banners = [...onSale, ...upcoming].slice(0, 5);

  return (
    <div className="pb-8">
      {/* 큰 배너: 지금 예매 중이거나 곧 열리는 공연 */}
      <section className={`${CONTAINER} pt-6`}>
        {onSaleList.loading || upcomingList.loading ? (
          <div className="skeleton h-[320px] rounded-3xl sm:h-[380px]" aria-hidden />
        ) : banners.length > 0 ? (
          <div className="rise">
            <Banner items={banners} />
          </div>
        ) : (
          <div className="rise flex h-[320px] items-center rounded-3xl bg-foreground p-12 text-white sm:h-[380px]">
            <div>
              <h1 className="text-3xl leading-tight font-semibold sm:text-5xl">
                원하는 자리를 직접 골라
                <br />
                공연을 예매하세요
              </h1>
              <p className="mt-4 text-white/80">구역별 남은 좌석을 보고 7분 안에 결제합니다</p>
            </div>
          </div>
        )}
      </section>

      {/* 안내 줄 */}
      <section className={`${CONTAINER} mt-6`}>
        <div className="rise rise-2 flex items-center gap-3 rounded-2xl bg-deep px-5 py-4 text-sm">
          <span className="rounded-full bg-accent px-3 py-1 text-xs font-medium text-white">안내</span>
          <p className="text-secondary">선택한 좌석은 7분간 잡아 두며, 시간이 지나면 자동으로 풀립니다</p>
        </div>
      </section>

      {/* 카테고리 */}
      <section className={`${CONTAINER} mt-12`}>
        <ul className="rise rise-3 grid grid-cols-5 gap-2">
          {CATEGORIES.map(({ genre, label, icon: Icon }) => {
            const color = genre ? GENRE_COLOR[genre] : "#191b21";
            return (
              <li key={label}>
                <Link
                  href={genre ? `/performances?genre=${genre}` : "/performances"}
                  className="group flex flex-col items-center gap-3 py-2 text-sm"
                >
                  <span
                    className="flex size-14 items-center justify-center rounded-2xl transition-transform duration-150 group-active:scale-95 sm:size-16"
                    style={{ backgroundColor: `${color}1a`, color }}
                  >
                    <Icon size={26} strokeWidth={1.5} />
                  </span>
                  <span className="text-secondary transition-colors duration-150 group-hover:text-foreground">
                    {label}
                  </span>
                </Link>
              </li>
            );
          })}
        </ul>
      </section>

      {/* 지금 예매 중 */}
      <section className={`${CONTAINER} mt-16`}>
        {onSaleList.loading ? (
          <>
            <SectionHeader title="지금 예매 중" sub="바로 좌석을 고를 수 있는 공연입니다" />
            <PosterRowSkeleton />
          </>
        ) : (
          <PosterShelf
            title="지금 예매 중"
            sub="바로 좌석을 고를 수 있는 공연입니다"
            href="/performances?saleStatus=ON_SALE"
            items={onSale}
          >
            {onSaleList.error && <p className="py-12 text-center text-sm text-muted">{onSaleList.error.message}</p>}
            {!onSaleList.error && onSale.length === 0 && (
              <p className="py-12 text-center text-sm text-muted">지금 예매할 수 있는 공연이 없습니다</p>
            )}
          </PosterShelf>
        )}
      </section>

      {/* 오픈 예정 */}
      {upcoming.length > 0 && (
        <section className={`${CONTAINER} mt-16`}>
          <PosterShelf
            title="오픈 예정"
            sub="예매가 열리는 시각에 맞춰 들어오세요"
            href="/performances?saleStatus=UPCOMING"
            items={upcoming}
          />
        </section>
      )}

      {/* 예매 방법 */}
      <section className={`${CONTAINER} mt-16`}>
        <SectionHeader title="예매는 이렇게 진행됩니다" sub="세 단계면 끝납니다" />
        <ol className="grid gap-4 md:grid-cols-3">
          {STEPS.map((step) => (
            <li key={step.no} className="rounded-3xl bg-deep p-7">
              <span className="flex size-10 items-center justify-center rounded-full bg-accent text-lg font-semibold text-white">
                {step.no}
              </span>
              <h3 className="mt-6 text-lg font-semibold">{step.title}</h3>
              <p className="mt-2 leading-7 text-secondary">{step.body}</p>
            </li>
          ))}
        </ol>
      </section>
    </div>
  );
}
