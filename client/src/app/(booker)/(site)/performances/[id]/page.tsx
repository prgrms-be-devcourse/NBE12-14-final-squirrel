"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useRouteParams } from "@/lib/route-params";
import { PUBLIC_DETAIL_STALE_MS, useApi } from "@/lib/api";
import { GENRE_LABEL, SALE_LABEL, dateText, dateTimeText, gradeColor, gradeLabel, periodText, timeText, won } from "@/lib/format";
import type { CancelRule, PerformanceDetail } from "@/lib/types";
import { ErrorBox, Poster } from "@/components/ui";
import { PreOpenLogin } from "@/components/pre-open-login";

const RECEIVE_LABEL = { ONSITE: "현장 수령", DELIVERY: "배송", BOTH: "현장 수령 또는 배송" };

function ruleLabel(rule: CancelRule): string {
  if (rule.daysTo === null) return `${rule.daysFrom}일 전까지`;
  if (rule.daysFrom === rule.daysTo) return rule.daysFrom === 0 ? "공연 당일" : `${rule.daysFrom}일 전`;
  return `${rule.daysTo}일 전 ~ ${rule.daysFrom}일 전`;
}

// 상세를 불러오는 동안 포스터·제목·예매 패널 자리를 잡아 둔다.
function DetailSkeleton() {
  return (
    <div className="grid gap-12 lg:grid-cols-[1fr_380px]" aria-label="불러오는 중">
      <div className="flex flex-col gap-8 sm:flex-row">
        <div className="skeleton aspect-[3/4] w-48 shrink-0 rounded-2xl sm:w-56" />
        <div className="flex-1 space-y-4">
          <div className="skeleton h-6 w-32 rounded-full" />
          <div className="skeleton h-10 w-3/4 rounded" />
          <div className="skeleton h-4 w-1/2 rounded" />
          <div className="skeleton h-4 w-2/3 rounded" />
        </div>
      </div>
      <div className="skeleton h-80 rounded-2xl" />
    </div>
  );
}

export default function PerformanceDetailPage() {
  const { id } = useRouteParams<{ id: string }>("/performances/[id]");
  const { data: p, error, loading, reload } = useApi<PerformanceDetail>(`/api/v1/performances/${id}`, undefined, {
    staleMs: PUBLIC_DETAIL_STALE_MS,
  });
  const [chosen, setChosen] = useState<number | null>(null);
  const saleOpenAt = p?.sale.saleOpenAt;

  // 오픈 전부터 화면을 열어 둔 사람은 오픈 시각에 회차 버튼이 저절로 열려야 한다. 그렇지 않으면 새로고침을 거듭하게 된다.
  // 모두가 같은 순간에 부르지 않도록 0~3초 흩뜨려서 한 번만 다시 읽는다. (서버 캐시 5초 안에서 대부분 흡수된다)
  useEffect(() => {
    if (!saleOpenAt) return;
    const wait = new Date(saleOpenAt).getTime() - Date.now();
    if (wait <= 0 || wait > 24 * 3_600_000) return;
    const timer = window.setTimeout(reload, wait + Math.random() * 3000);
    return () => window.clearTimeout(timer);
  }, [saleOpenAt, reload]);

  if (loading) return <DetailSkeleton />;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!p) return null;

  const bookable = (s: PerformanceDetail["schedules"][number]) =>
    s.status === "ON_SALE" && s.saleStatus === "ON_SALE";
  const selected = chosen ?? p.schedules.find(bookable)?.scheduleId ?? null;
  const selectedSchedule = p.schedules.find((s) => s.scheduleId === selected);
  const maxPrice = Math.max(...p.grades.map((g) => g.price), 0);
  // 상세 응답에 공연 기간이 따로 없어서 회차 시작 시각의 처음과 끝으로 보여 준다. (ISO 문자열이라 정렬이 곧 시간순)
  const starts = p.schedules.map((s) => s.startAt).sort();
  const hasGuide = Boolean(p.notice || p.guide || p.commonGuide);
  const shortcuts: [string, string][] = [
    ...(hasGuide ? ([["guide", "관람 안내"]] as [string, string][]) : []),
    ...(p.images.length > 0 ? ([["intro", "공연 소개"]] as [string, string][]) : []),
    ["cancel", "취소 수수료"],
    ...(p.seller ? ([["seller", "판매자 정보"]] as [string, string][]) : []),
  ];

  return (
    <div className="grid gap-12 lg:grid-cols-[1fr_380px]">
      <div className="min-w-0 space-y-14">
        <section>
          {/* 포스터를 흐리게 키워 뒤에 깔고 가운데에 원본 포스터를 둔다. 포스터 비율이 제각각이어도 띠 높이는 같다 */}
          <div className="relative flex h-72 items-center justify-center overflow-hidden rounded-2xl bg-foreground sm:h-80">
            {p.posterUrl && (
              <div
                aria-hidden
                className="absolute -inset-10 scale-110 bg-cover bg-center opacity-80 blur-2xl"
                style={{ backgroundImage: `url("${p.posterUrl}")` }}
              />
            )}
            <div aria-hidden className="absolute inset-0 bg-black/25" />
            <div className="relative h-full py-6">
              <Poster
                title={p.title}
                genre={p.genre}
                url={p.posterUrl}
                className="h-full !w-auto !rounded-lg shadow-[0_12px_32px_rgba(0,0,0,0.35)]"
              />
            </div>
          </div>

          <div className="mt-6 flex flex-wrap items-center gap-2">
            <span className="badge">{GENRE_LABEL[p.genre]}</span>
            <span className="badge">{p.ageLimit === 0 ? "전체 관람가" : `${p.ageLimit}세 이상`}</span>
          </div>
          <h1 className="mt-3 text-[28px] leading-snug font-bold break-keep">{p.title}</h1>

          <nav aria-label="상세 정보 바로가기" className="mt-5 flex flex-wrap gap-2">
            {shortcuts.map(([id, label]) => (
              <a key={id} href={`#${id}`} className="chip h-9 px-4">
                {label}
              </a>
            ))}
          </nav>

          <dl className="mt-6 grid grid-cols-[88px_1fr] gap-x-4 gap-y-2.5 border-t border-line pt-6 text-sm">
            <dt className="text-muted">장소</dt>
            <dd>{p.venue ? `${p.venue.name} · ${p.venue.address}` : "미정"}</dd>
            <dt className="text-muted">공연 기간</dt>
            <dd>{periodText(starts[0] ?? null, starts.at(-1) ?? null)}</dd>
            <dt className="text-muted">관람 시간</dt>
            <dd>{p.runningTime}분</dd>
            {p.castInfo && (
              <>
                <dt className="text-muted">출연</dt>
                <dd>{p.castInfo}</dd>
              </>
            )}
            <dt className="text-muted">예매 기간</dt>
            <dd>
              {dateTimeText(p.sale.saleOpenAt)} ~ {dateTimeText(p.sale.saleCloseAt)}
            </dd>
            <dt className="text-muted">수령 방법</dt>
            <dd>{RECEIVE_LABEL[p.sale.receiveType]}</dd>
            <dt className="text-muted">1인 최대</dt>
            <dd>{p.sale.maxPerPerson}매</dd>
          </dl>
        </section>

        <PreOpenLogin saleOpenAt={p.sale.saleOpenAt} />

        {hasGuide && (
          <section id="guide" className="scroll-mt-36">
            <h2 className="text-2xl font-semibold">관람 안내</h2>
            {/* 판매자·관리자가 줄을 바꿔 쓴 안내는 그대로 줄을 바꿔 보여 준다 */}
            <ul className="mt-6 space-y-3 leading-7 whitespace-pre-line text-secondary">
              {p.notice && <li>{p.notice}</li>}
              {p.guide && <li>{p.guide}</li>}
              {p.commonGuide?.bookingGuide && (
                <li>
                  <span className="block text-sm font-medium text-foreground">예매 안내</span>
                  {p.commonGuide.bookingGuide}
                </li>
              )}
              {p.commonGuide?.refundGuide && (
                <li>
                  <span className="block text-sm font-medium text-foreground">환불 안내</span>
                  {p.commonGuide.refundGuide}
                </li>
              )}
            </ul>
          </section>
        )}

        {p.images.length > 0 && (
          <section id="intro" className="scroll-mt-36">
            <h2 className="text-2xl font-semibold">공연 소개</h2>
            <div className="mt-6 space-y-4">
              {[...p.images]
                .sort((a, b) => a.sortOrder - b.sortOrder)
                .map((image) => (
                  // 상세 이미지는 세로로 긴 경우가 많아서 화면 밖 이미지는 스크롤해 다가갈 때 읽는다.
                  // eslint-disable-next-line @next/next/no-img-element
                  <img
                    key={image.url}
                    src={image.url}
                    alt={`${p.title} 소개 이미지 ${image.sortOrder}`}
                    loading="lazy"
                    decoding="async"
                    // 못 불러온 이미지는 깨진 그림과 대체 글자 대신 자리를 비운다
                    onError={(e) => {
                      e.currentTarget.hidden = true;
                    }}
                    className="w-full rounded-2xl border border-line"
                  />
                ))}
            </div>
          </section>
        )}

        <section id="cancel" className="scroll-mt-36">
          <h2 className="text-2xl font-semibold">취소 수수료</h2>
          <p className="mt-2 text-sm text-secondary">공연일까지 남은 기간에 따라 티켓 금액의 일부를 수수료로 냅니다</p>
          <ul className="card mt-6 divide-y divide-line">
            {p.cancelPolicy.map((rule) => (
              <li key={rule.daysFrom} className="flex items-center gap-4 px-5 py-4 text-sm">
                <span className="w-32 shrink-0">{ruleLabel(rule)}</span>
                <span className="h-1.5 flex-1 overflow-hidden rounded-full bg-raised">
                  <span
                    className={`block h-full rounded-full ${rule.cancelable ? "bg-accent" : "bg-transparent"}`}
                    style={{ width: `${rule.cancelable ? Math.max(rule.feeRate, 2) : 0}%` }}
                  />
                </span>
                <span className="w-20 shrink-0 text-right">
                  {rule.cancelable ? `${rule.feeRate}%` : <span className="text-muted">취소 불가</span>}
                </span>
              </li>
            ))}
          </ul>
        </section>

        {p.seller && (
          <section id="seller" className="scroll-mt-36 border-t border-line pt-8 text-sm text-muted">
            <p>
              판매자 {p.seller.companyName} · 대표 {p.seller.representativeName} · 사업자번호{" "}
              {p.seller.businessNumber}
            </p>
            <p className="mt-1">
              문의 {p.seller.contactPhone} · {p.seller.contactEmail}
            </p>
          </section>
        )}

        {/* 좁은 화면은 예매 패널이 긴 본문 아래로 내려가서, 본문을 읽는 동안 아래에 붙여 두고 누르면 패널로 내려간다.
            본문 칸 안의 sticky 라 본문이 끝나면 따라 올라가 패널·푸터를 가리지 않는다 */}
        <div className="sticky bottom-0 -mx-4 border-t border-line bg-background/95 px-4 py-3 backdrop-blur sm:-mx-6 sm:px-6 lg:hidden">
          <a href="#booking" className="btn btn-primary btn-lg w-full">
            예매하기
          </a>
        </div>
      </div>

      {/* 예매 패널: 회차를 고르고 좌석 선택으로 넘어간다 */}
      <aside id="booking" className="scroll-mt-36 lg:sticky lg:top-28 lg:self-start">
        <div className="card p-6 shadow-[0_4px_24px_rgba(25,27,33,0.06)]">
          <h2 className="font-semibold">회차 선택</h2>
          {p.schedules.length === 0 && <p className="mt-4 text-sm text-muted">등록된 회차가 없습니다</p>}
          <ul className="mt-4 space-y-2">
            {p.schedules.map((s) => {
              const ok = bookable(s);
              const active = s.scheduleId === selected;
              return (
                <li key={s.scheduleId}>
                  {/* 진한 강조색은 아래 "좌석 선택하기" 버튼에만 쓰고, 회차 카드는 연한 빨강으로 눌러 볼 곳을 구분한다 */}
                  <button
                    type="button"
                    disabled={!ok}
                    onClick={() => setChosen(s.scheduleId)}
                    aria-pressed={active}
                    className={`block w-full rounded-xl border px-4 py-3 text-left transition-colors duration-150 disabled:cursor-not-allowed disabled:opacity-50 ${
                      active ? "border-[#f3a593] bg-[#fff4f1] ring-1 ring-[#f3a593]" : "border-line hover:border-[rgba(25,27,33,0.35)]"
                    }`}
                  >
                    <span className="flex items-baseline justify-between gap-3">
                      <span className={`text-lg font-semibold ${ok ? "text-[#e5674f]" : "text-muted"}`}>
                        {s.status === "POSTPONED" ? "일정 미정" : timeText(s.startAt)}
                      </span>
                      {!ok && <span className="text-xs text-muted">{SALE_LABEL[s.saleStatus]}</span>}
                    </span>
                    <span className="mt-0.5 block text-sm text-secondary">
                      {s.status === "POSTPONED" ? `원래 ${dateTimeText(s.startAt)}` : dateText(s.startAt)}
                    </span>
                  </button>
                  {/* 선택할 수 없는 버튼은 흐려지므로 사유는 버튼 밖에 둔다 */}
                  {s.pauseReason && (
                    <p className="mt-1 px-4 text-xs break-words text-secondary">중지 사유: {s.pauseReason}</p>
                  )}
                  {s.postponement && (
                    <div className="mt-1 space-y-0.5 px-4 text-xs break-words text-secondary">
                      {s.status !== "POSTPONED" && <p>일정 변경: 원래 {dateTimeText(s.postponement.oldStartAt)}</p>}
                      <p>연기 사유: {s.postponement.reason}</p>
                      <p>
                        연기 전 예매는{" "}
                        {s.postponement.freeCancelUntil
                          ? `${dateTimeText(s.postponement.freeCancelUntil)}까지`
                          : "일정 확정 전까지"}{" "}
                        수수료 없이 취소할 수 있습니다
                      </p>
                    </div>
                  )}
                </li>
              );
            })}
          </ul>

          <h2 className="mt-8 font-semibold">가격</h2>
          <ul className="mt-4 space-y-3 text-sm">
            {p.grades.map((g) => (
              <li key={g.gradeId}>
                <div className="flex items-center justify-between">
                  <span className="flex items-center gap-2">
                    <span className="size-3 rounded-full" style={{ backgroundColor: gradeColor(g.name) ?? undefined }} />
                    {gradeLabel(g.name)}
                  </span>
                  <span>{won(g.price)}</span>
                </div>
                <span className="mt-2 block h-1 rounded-full bg-raised">
                  <span
                    className="block h-full rounded-full"
                    style={{ width: `${maxPrice ? (g.price / maxPrice) * 100 : 0}%`, backgroundColor: gradeColor(g.name) ?? undefined }}
                  />
                </span>
              </li>
            ))}
          </ul>
          <p className="mt-4 text-xs text-muted">예매 수수료 1매 {won(p.sale.bookingFee)}</p>

          {selectedSchedule ? (
            <Link
              href={`/performances/${p.performanceId}/schedules/${selectedSchedule.scheduleId}`}
              className="btn btn-primary btn-lg mt-8 w-full"
            >
              좌석 선택하기
            </Link>
          ) : (
            <button type="button" disabled className="btn btn-lg mt-8 w-full">
              {p.schedules.some((s) => s.saleStatus === "UPCOMING")
                ? `${dateTimeText(p.sale.saleOpenAt)} 오픈`
                : "지금은 예매할 수 없습니다"}
            </button>
          )}
        </div>
      </aside>
    </div>
  );
}
