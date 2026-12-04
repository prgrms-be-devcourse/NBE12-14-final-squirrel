"use client";

import { ArrowRight, ChevronLeft, ChevronRight, MapPin } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { PUBLIC_LIST_STALE_MS, useApi } from "@/lib/api";
import { GENRE_COLOR, REGIONS, dateTimeText, periodText } from "@/lib/format";
import type { Genre, Page, PerformanceSummary } from "@/lib/types";
import { Modal } from "@/components/console";
import { GENRE_ICON } from "@/components/genre-icons";
import { REGION_ICON } from "@/components/region-icons";
import { PerformanceCard } from "@/components/performance-card";
import { Poster, PosterRowSkeleton } from "@/components/ui";

const CONTAINER = "mx-auto w-full max-w-[1248px] px-4 sm:px-6";

const CATEGORIES: { genre: Genre | ""; label: string }[] = [
  { genre: "", label: "전체 공연" },
  { genre: "CONCERT", label: "콘서트" },
  { genre: "MUSICAL", label: "뮤지컬" },
  { genre: "PLAY", label: "연극" },
  { genre: "CLASSIC", label: "클래식" },
  { genre: "ETC", label: "기타" },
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

// 시연 공연 제목은 "2026 서리풀 재즈페스타 [Timeless Jazz]"처럼 대괄호 안에 부제를 둔다.
// 두 줄에서 자르면 부제가 잘려서, 부제는 아래 줄에 작게 내린다.
function splitTitle(title: string): { main: string; sub: string | null } {
  const match = title.match(/^(.+?)\s*\[(.+)\]\s*$/);
  return match ? { main: match[1], sub: match[2] } : { main: title, sub: null };
}

// 배너 한 장. 포스터 한 장을 흐리게 키워 배경으로 깔아서 배너 색이 공연마다 포스터를 따라가게 한다.
// 포스터가 없으면 장르 색 배경에 장르 색 타일을 둔다.
function BannerSlide({ p }: { p: PerformanceSummary }) {
  const upcoming = p.saleStatus === "UPCOMING";
  const { main, sub } = splitTitle(p.title);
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
          <h2 className="mt-5 line-clamp-2 text-3xl leading-tight font-semibold break-keep sm:text-5xl">{main}</h2>
          {sub && <p className="mt-2 line-clamp-1 text-lg font-medium text-white/90 sm:text-2xl">{sub}</p>}
          <p className="mt-4 text-white/80">
            {p.venueName ?? "장소 미정"} · {periodText(p.firstStartAt, p.lastStartAt)}
          </p>
          <Link
            href={`/performances/${p.performanceId}`}
            className="mt-6 inline-flex h-12 items-center gap-2 rounded-full bg-white px-6 text-sm font-semibold text-foreground transition-transform duration-150 hover:scale-[1.03] active:scale-[0.98]"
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
// 가운데 배너 폭. 본문 폭(안쪽 1200px)에 맞추고, 좁은 화면에서는 양옆 24px만 남긴다
const SLIDE = "min(1200px, 100vw - 48px)";
// 가운데 배너의 왼쪽 끝 위치. 버튼·막대를 배너 안쪽에 맞춰 두는 데 쓴다
const SLIDE_LEFT = "calc((100% - var(--slide)) / 2)";

function Banner({ items }: { items: PerformanceSummary[] }) {
  const count = items.length;
  const loop = count > 1;
  // 양옆에 이전·다음 배너가 보이도록 목록을 세 벌 깔고 가운데 벌을 보여 준다.
  // 끝을 넘어가면 넘김 애니메이션이 끝난 뒤(transitionend) 같은 배너가 있는 가운데 벌로 애니메이션 없이 옮긴다.
  const [pos, setPos] = useState(count);
  const [animate, setAnimate] = useState(true);
  // 다시 불러온 목록이 짧아져도 빈 칸에 멈추지 않게 지금 개수 안으로 맞춘다
  const at = loop ? Math.min(Math.max(pos, count - 1), 2 * count) : 0;
  const index = loop ? (((at - count) % count) + count) % count : 0;
  const slides = loop ? [...items, ...items, ...items] : items;
  const outside = at < count || at >= 2 * count;

  const goTo = (i: number) => {
    setAnimate(true);
    setPos(count + i);
  };
  // 끝에서 다음을 누르면 처음으로 이어진다. transitionend 가 오지 않았어도 가운데 벌에서 다시 출발한다
  const step = (d: 1 | -1) => {
    setAnimate(true);
    setPos((outside ? count + index : at) + d);
  };
  function settle(event: React.TransitionEvent<HTMLDivElement>) {
    if (event.target !== event.currentTarget || event.propertyName !== "transform" || !outside) return;
    setAnimate(false);
    setPos(count + index);
  }

  return (
    <div
      className="banner relative overflow-hidden"
      aria-roledescription="carousel"
      style={{ "--slide": SLIDE } as React.CSSProperties}
    >
      <div
        className={`flex gap-3 ${animate ? "transition-transform duration-700 [transition-timing-function:var(--ease)]" : ""}`}
        style={{
          paddingLeft: SLIDE_LEFT,
          transform: `translateX(calc(${at} * (-1 * var(--slide) - 12px)))`,
        }}
        onTransitionEnd={settle}
      >
        {slides.map((p, i) => (
          <div
            key={i}
            className={`h-[320px] w-[var(--slide)] shrink-0 transition-opacity duration-500 sm:h-[400px] ${i === at ? "" : "opacity-50"}`}
            aria-hidden={i !== at}
            inert={i !== at}
          >
            <BannerSlide p={p} />
          </div>
        ))}
      </div>
      {loop && (
        <>
          <button
            type="button"
            aria-label="이전 배너"
            onClick={() => step(-1)}
            className="absolute top-1/2 left-[calc((100%-var(--slide))/2+16px)] hidden size-11 -translate-y-1/2 items-center justify-center rounded-full bg-white text-foreground shadow-[0_2px_10px_rgba(0,0,0,0.18)] transition-transform duration-150 hover:scale-105 sm:flex"
          >
            <ChevronLeft size={20} strokeWidth={1.5} />
          </button>
          <button
            type="button"
            aria-label="다음 배너"
            onClick={() => step(1)}
            className="absolute top-1/2 right-[calc((100%-var(--slide))/2+16px)] hidden size-11 -translate-y-1/2 items-center justify-center rounded-full bg-white text-foreground shadow-[0_2px_10px_rgba(0,0,0,0.18)] transition-transform duration-150 hover:scale-105 sm:flex"
          >
            <ChevronRight size={20} strokeWidth={1.5} />
          </button>
          {/* 지금 배너는 길쭉한 막대로 남은 시간을 채우고, 막대가 다 차면 다음으로 넘어간다.
              마우스를 올리거나 키보드 포커스가 있으면 멈추고, 움직임 줄이기 설정이면 자동으로 넘기지 않는다. (globals.css) */}
          <div className="absolute bottom-5 left-[calc((100%-var(--slide))/2+2rem)] flex items-center gap-1.5 sm:bottom-6 sm:left-[calc((100%-var(--slide))/2+5rem)]">
            {items.map((p, i) => (
              <button
                key={p.performanceId}
                type="button"
                aria-label={`${i + 1}번째 배너`}
                aria-current={i === index}
                onClick={() => goTo(i)}
                className={`relative h-1.5 overflow-hidden rounded-full bg-white/35 transition-[width] duration-300 ${i === index ? "w-8" : "w-1.5 hover:bg-white/60"}`}
              >
                {i === index && (
                  <span
                    key={index}
                    className="banner-progress absolute inset-y-0 left-0 rounded-full bg-white"
                    style={{ animationDuration: `${BANNER_INTERVAL_MS}ms` }}
                    onAnimationEnd={() => step(1)}
                  />
                )}
              </button>
            ))}
          </div>
          <span className="absolute right-[calc((100%-var(--slide))/2+20px)] bottom-5 rounded-full bg-black/45 px-3 py-1 text-xs font-medium text-white backdrop-blur-sm sm:bottom-6">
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

// 지역 하나의 공연 수를 읽어 위로 알린다. 지역별 개수를 한 번에 주는 API가 없어서 지역마다 한 건만 읽는다. (size=1, totalElements)
// 목록 캐시(30초)를 같이 쓰려고 useApi 를 지역마다 부른다. 실패하면 0으로 알려 그 지역만 빠지고 나머지는 보인다
function RegionCount({ region, onCount }: { region: string; onCount: (region: string, total: number) => void }) {
  const { data, error } = useApi<Page<PerformanceSummary>>(
    "/api/v1/performances",
    { region, size: 1 },
    { staleMs: PUBLIC_LIST_STALE_MS },
  );
  useEffect(() => {
    if (data || error) onCount(region, data?.totalElements ?? 0);
  }, [data, error, region, onCount]);
  return null;
}

// 지역이 늘어도 카드가 두 줄을 넘지 않게 처음에는 이만큼(한 줄에 세 개씩 두 줄)만 보이고, 나머지는 모달로 연다. (카드를 펼치면 옆 장르 줄과 높이가 어긋난다)
const REGION_PREVIEW = 6;

function RegionLink({ region, total }: { region: string; total: number }) {
  const Icon = REGION_ICON[region];
  return (
    <li>
      <Link
        href={`/performances?region=${encodeURIComponent(region)}`}
        className="flex h-9 w-full items-center justify-center gap-1 rounded-full bg-surface px-2.5 text-sm font-medium shadow-[0_1px_2px_rgba(25,27,33,0.06)] ring-1 ring-line transition-shadow duration-150 hover:ring-[rgba(25,27,33,0.3)]"
      >
        {Icon ? (
          <span className="block size-5 [&>svg]:size-full">
            <Icon />
          </span>
        ) : (
          <MapPin size={15} strokeWidth={2} className="text-accent" />
        )}
        {region}
        <span className="text-xs font-normal text-muted">{total}</span>
      </Link>
    </li>
  );
}

// 공연이 있는 지역만, 공연이 많은 순으로 보여 준다. 공연장이 새 지역에 생기면 칩도 저절로 나타난다.
// 모든 지역의 개수가 모인 뒤에 한 번에 그려서, 응답이 오는 순서대로 칩 자리가 바뀌지 않게 한다
function RegionCard() {
  const [counts, setCounts] = useState<Record<string, number>>({});
  const [open, setOpen] = useState(false);
  const onCount = useCallback(
    (region: string, total: number) =>
      setCounts((prev) => (prev[region] === total ? prev : { ...prev, [region]: total })),
    [],
  );
  const close = useCallback(() => setOpen(false), []);
  const ready = REGIONS.every((r) => r in counts);
  const shown = REGIONS.filter((r) => counts[r] > 0).sort((a, b) => counts[b] - counts[a]);

  return (
    <div className="rounded-2xl bg-deep px-6 py-5">
      {REGIONS.map((r) => (
        <RegionCount key={r} region={r} onCount={onCount} />
      ))}
      <div className="flex items-start justify-between gap-3">
        <div>
          <h2 className="font-semibold">지금 공연이 열리는 지역</h2>
          <p className="mt-0.5 text-xs text-muted">공연이 등록된 지역만 보여 줍니다</p>
        </div>
        {ready && shown.length > REGION_PREVIEW && (
          <button
            type="button"
            onClick={() => setOpen(true)}
            className="inline-flex shrink-0 items-center text-sm text-muted transition-colors duration-150 hover:text-foreground"
          >
            더보기
            <ChevronRight size={15} strokeWidth={2} />
          </button>
        )}
      </div>
      {/* 지역 이름 길이와 숫자 자리수가 달라도 칩 크기가 같게 세 칸으로 나눈다 */}
      <ul className="mt-4 grid grid-cols-3 gap-2">
        {ready && shown.slice(0, REGION_PREVIEW).map((r) => <RegionLink key={r} region={r} total={counts[r]} />)}
      </ul>
      {/* 부모의 등장 애니메이션(rise)이 transform 을 남겨 fixed 배경이 이 구역 안에 갇힌다. body 로 옮겨 화면 전체를 덮는다 */}
      {open &&
        createPortal(
          <Modal title={`공연이 열리는 지역 ${shown.length}곳`} onClose={close}>
            {/* 지역을 누르면 모달을 닫고 이동한다. 메인 화면 상태가 남아 있어 돌아왔을 때 모달이 열린 채로 보이지 않게 한다 */}
            <ul className="grid grid-cols-3 gap-2" onClick={close}>
              {shown.map((r) => (
                <RegionLink key={r} region={r} total={counts[r]} />
              ))}
            </ul>
          </Modal>,
          document.body,
        )}
    </div>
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
      {/* 배너는 화면 끝까지 넓혀서 가운데 배너 양옆으로 이전·다음 배너가 보이게 한다 */}
      <section className="pt-6">
        {onSaleList.loading || upcomingList.loading ? (
          <div className={CONTAINER}>
            <div className="skeleton h-[320px] rounded-3xl sm:h-[400px]" aria-hidden />
          </div>
        ) : banners.length > 0 ? (
          <div className="rise">
            <Banner items={banners} />
          </div>
        ) : (
          <div className={`${CONTAINER} rise`}>
            <div className="flex h-[320px] items-center rounded-3xl bg-foreground p-12 text-white sm:h-[400px]">
              <div>
                <h1 className="text-3xl leading-tight font-semibold sm:text-5xl">
                  원하는 자리를 직접 골라
                  <br />
                  공연을 예매하세요
                </h1>
                <p className="mt-4 text-white/80">구역별 남은 좌석을 보고 7분 안에 결제합니다</p>
              </div>
            </div>
          </div>
        )}
      </section>

      {/* 안내 줄 */}
      <section className={`${CONTAINER} mt-6`}>
        <div className="rise rise-2 flex items-center gap-3 rounded-2xl bg-deep px-5 py-4 text-sm">
          <span className="shrink-0 rounded-full bg-accent px-3 py-1 text-xs font-medium text-white">안내</span>
          <p className="text-secondary">선택한 좌석은 7분간 잡아 두며, 시간이 지나면 자동으로 풀립니다</p>
        </div>
      </section>

      {/* 장르 바로가기와 지금 공연이 열리는 지역 */}
      <section className={`${CONTAINER} mt-10`}>
        <div className="rise rise-3 grid items-center gap-6 lg:grid-cols-[1fr_380px]">
          <ul className="grid grid-cols-3 gap-y-6 sm:grid-cols-6">
            {CATEGORIES.map(({ genre, label }) => {
              const Icon = GENRE_ICON[genre];
              return (
                <li key={label}>
                  <Link
                    href={genre ? `/performances?genre=${genre}` : "/performances"}
                    className="group flex flex-col items-center gap-2.5 text-sm"
                  >
                    <span className="flex size-[72px] items-center justify-center rounded-[24px] bg-deep transition-transform duration-200 [transition-timing-function:var(--ease)] group-hover:-translate-y-1 group-active:scale-95">
                      <span className="block size-11 [&>svg]:size-full">
                        <Icon />
                      </span>
                    </span>
                    <span className="font-medium text-secondary transition-colors duration-150 group-hover:text-foreground">
                      {label}
                    </span>
                  </Link>
                </li>
              );
            })}
          </ul>

          {/* 칩이 두세 개뿐이어도 "이 지역만 다루는 사이트"로 읽히지 않게, 공연이 있는 지역만 보여 준다고 밝힌다 */}
          <RegionCard />
        </div>
      </section>

      {/* 지금 예매 중 */}
      <section className={`${CONTAINER} mt-14`}>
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
