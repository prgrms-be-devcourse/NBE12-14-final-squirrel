"use client";

import { ArrowLeft, X } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { useRouteParams } from "@/lib/route-params";
import { ApiError, PUBLIC_DETAIL_STALE_MS, api, errorText, useApi } from "@/lib/api";
import { loginHref, useAccount } from "@/lib/auth";
import { getVenueLayout } from "@/lib/venue-layouts";
import { saveBooking } from "@/lib/booking-cache";
import { gradeColor, gradeLabel, gradeMapColor, scheduleText, won } from "@/lib/format";
import type { BookingCreated, PerformanceDetail, Seat, Zone, ZoneSeats, ZoneSummary } from "@/lib/types";
import { ArenaMap } from "@/components/arena-map";
import { QueueGate } from "@/components/queue-gate";
import { SALE_PAUSED_CODE, SCHEDULE_POSTPONED_CODE, SalePausedModal } from "@/components/sale-paused-modal";
import { BookingSteps } from "@/components/booking-steps";
import { ErrorBox, Loading, Poster } from "@/components/ui";

type Picked = {
  seatId: number;
  zoneName: string;
  label: string;
  gradeName: string | null;
  price: number;
};

// 구역 색(#rrggbb)에 투명도를 얹어 옅은 면으로 쓴다.
const tint = (color: string | null, alpha: string) => (color ? `${color}${alpha}` : undefined);

export default function SeatSelectPage() {
  const { id, scheduleId } = useRouteParams<{ id: string; scheduleId: string }>("/performances/[id]/schedules/[scheduleId]");
  // 예매하기를 누르면 먼저 대기열에 입장해야 구역·좌석을 볼 수 있다.
  return (
    <QueueGate scheduleId={scheduleId} backHref={`/performances/${id}`}>
      {(reenter) => <SeatSelect onNotAdmitted={reenter} />}
    </QueueGate>
  );
}

function SeatSelect({ onNotAdmitted }: { onNotAdmitted: () => void }) {
  const { id, scheduleId } = useRouteParams<{ id: string; scheduleId: string }>("/performances/[id]/schedules/[scheduleId]");
  const router = useRouter();
  const account = useAccount();
  // 로그인하면 공연 상세로 돌아오게 한다. (좌석 화면은 대기열 입장이 필요해서 그 자리로 바로 돌아오지 않는다)
  const toLogin = () => router.push(loginHref(`/performances/${id}`));

  const performance = useApi<PerformanceDetail>(`/api/v1/performances/${id}`, undefined, { staleMs: PUBLIC_DETAIL_STALE_MS });
  const zones = useApi<ZoneSummary>(`/api/v1/schedules/${scheduleId}/zones`);

  // 도면이 있는 공연장은 구역 지도(묶음 단위 좌석 화면)로, 없으면 층별 구역 격자로 그린다.
  const layout = getVenueLayout(zones.data?.layoutKey);
  const [mapVersion, setMapVersion] = useState(0);
  // 오른쪽 등급 목록이나 지도 아래 등급을 누르면 그 등급 구역만 진하게 보여 준다
  const [focusGrade, setFocusGrade] = useState<string | null>(null);

  const [zoneId, setZoneId] = useState<number | null>(null);
  const activeZoneId = zoneId ?? zones.data?.zones.find((z) => z.price !== null)?.zoneId ?? null;
  const seats = useApi<ZoneSeats>(
    activeZoneId === null || layout ? null : `/api/v1/schedules/${scheduleId}/zones/${activeZoneId}/seats`,
  );

  // 입장 시간이 지났거나 밀려나면 구역·좌석 조회가 QUEUE000 으로 막힌다. 다시 입장시킨다.
  const notAdmitted = zones.error?.code === "QUEUE000" || seats.error?.code === "QUEUE000";
  const reenter = useCallback(() => onNotAdmitted(), [onNotAdmitted]);
  useEffect(() => {
    if (notAdmitted) reenter();
  }, [notAdmitted, reenter]);

  const [picked, setPicked] = useState<Picked[]>([]);
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  // 도면 화면의 함정 좌석(사람은 누를 수 없음)이 눌렸다. 서버에 알릴 곳이 없어서 이 화면에서만 예매를 막는다.
  const [trapped, setTrapped] = useState(false);
  // 주문 버튼을 화면을 열 때마다 위·아래 중 한 곳에 둔다. 좌표를 외워 누르는 매크로를 막는다.
  // 대기열 입장 뒤에 브라우저에서만 그려지는 화면이라 서버 렌더링과 어긋날 일이 없다.
  const [orderOnTop] = useState(() => Math.random() < 0.5);

  const p = performance.data;
  const schedule = p?.schedules.find((s) => String(s.scheduleId) === scheduleId);
  // 중지·연기된 회차에 다시 들어왔거나, 예매를 눌러 서버가 거절하면 알린다. 막는 것은 서버다.
  const [rejected, setRejected] = useState<string | null>(null);
  const postponed = rejected === SCHEDULE_POSTPONED_CODE || schedule?.status === "POSTPONED";
  const paused = !postponed && (rejected === SALE_PAUSED_CODE || schedule?.status === "PAUSED");
  const maxPerPerson = p?.sale.maxPerPerson ?? 4;
  const activeZone = zones.data?.zones.find((z) => z.zoneId === activeZoneId);

  function toggle(seat: Seat, zoneOverride?: Zone) {
    const zone = zoneOverride ?? activeZone;
    const chosen = picked.some((s) => s.seatId === seat.seatId);
    if (!zone || (seat.status !== "AVAILABLE" && !chosen)) return;
    setMessage(null);
    if (picked.some((s) => s.seatId === seat.seatId)) {
      setPicked(picked.filter((s) => s.seatId !== seat.seatId));
      return;
    }
    if (picked.length >= maxPerPerson) {
      setMessage(`1인 최대 ${maxPerPerson}매까지 선택할 수 있습니다`);
      return;
    }
    setPicked([
      ...picked,
      {
        seatId: seat.seatId,
        zoneName: zone.name,
        label: `${seat.row} ${seat.number}번`,
        gradeName: zone.grade,
        price: zone.price ?? 0,
      },
    ]);
  }

  async function book() {
    if (trapped) {
      // 매크로에게 함정에 걸린 것을 알리지 않으려고 보통의 실패와 같은 문구를 쓴다
      setMessage("예매에 실패했습니다");
      return;
    }
    setSubmitting(true);
    setMessage(null);
    try {
      const booking = await api<BookingCreated>(`/api/v1/schedules/${scheduleId}/bookings`, {
        method: "POST",
        body: { seatIds: picked.map((s) => s.seatId) },
      });
      // 결제 화면이 같은 정보를 바로 쓰도록 둔다. (결제 화면이 예매 상세를 다시 부르지 않게 한다)
      saveBooking({
        ...booking,
        performanceId: Number(id),
        scheduleId: Number(scheduleId),
        performanceTitle: p?.title ?? "",
        scheduleStartAt: schedule?.startAt ?? "",
      });
      router.push(`/bookings/${booking.bookingId}/pay`);
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        toLogin();
        return;
      }
      if (error instanceof ApiError && error.code === "QUEUE000") {
        onNotAdmitted();
        return;
      }
      if (error instanceof ApiError && (error.code === SALE_PAUSED_CODE || error.code === SCHEDULE_POSTPONED_CODE)) {
        setRejected(error.code);
        return;
      }
      setMessage(errorText(error, "예매에 실패했습니다"));
      if (error instanceof ApiError && error.code === "BOOKING000") {
        // 그사이 다른 사람이 가져간 좌석이 있다. 선택을 비우고 최신 상태를 다시 읽는다
        setPicked([]);
        zones.reload();
        seats.reload();
        setMapVersion((v) => v + 1);
      }
    } finally {
      setSubmitting(false);
    }
  }

  if (performance.loading || zones.loading) return <Loading />;
  if (performance.error) return <ErrorBox error={performance.error} onRetry={performance.reload} />;
  if (zones.error) return <ErrorBox error={zones.error} onRetry={zones.reload} />;
  if (!p || !zones.data) return null;

  const rows = new Map<string, Seat[]>();
  seats.data?.seats.forEach((seat) => rows.set(seat.row, [...(rows.get(seat.row) ?? []), seat]));
  const ticketTotal = picked.reduce((sum, s) => sum + s.price, 0);
  const feeTotal = picked.length * p.sale.bookingFee;

  // 오른쪽 패널의 등급표: 등급마다 가격과 남은 좌석을 모아 비싼 등급부터 보여 준다. (판매 제외 구역은 뺀다)
  const grades = new Map<string, { price: number; remaining: number }>();
  zones.data.zones.forEach((z) => {
    if (z.price === null || !z.grade) return;
    const g = grades.get(z.grade) ?? { price: z.price, remaining: 0 };
    grades.set(z.grade, { price: Math.max(g.price, z.price), remaining: g.remaining + z.remaining });
  });
  // 색은 도면과 같은 도면용 등급 색을 쓴다. (공연 상세의 가격 막대 색과 다르다)
  const gradeRows = [...grades.entries()].sort((a, b) => b[1].price - a[1].price);

  const floors = new Map<string, Zone[]>();
  zones.data.zones.forEach((z) => floors.set(z.floor, [...(floors.get(z.floor) ?? []), z]));

  const orderButton =
    account === null ? (
      <button type="button" className="btn btn-primary btn-lg w-full" onClick={toLogin}>
        로그인하고 예매하기
      </button>
    ) : (
      <button
        type="button"
        className="btn btn-primary btn-lg w-full"
        disabled={paused || postponed || picked.length === 0 || submitting}
        onClick={book}
      >
        {submitting ? "좌석 확인 중" : "주문 확인으로"}
      </button>
    );
  // 위치 바꾸기는 도면 화면에서만 한다. 도면 없는 공연장 화면은 그대로 둔다.
  const orderAtTop = layout !== null && orderOnTop;

  return (
    <div>
      {/* 예매 창 머리: 어떤 공연·회차를 예매하는지와 지금 단계를 한 줄에 둔다 */}
      <div className="flex flex-wrap items-center gap-x-6 gap-y-4 rounded-2xl bg-deep p-4 sm:p-5">
        <div className="flex min-w-0 grow basis-64 items-center gap-4">
          <Poster title={p.title} genre={p.genre} url={p.posterUrl} className="!w-14 shrink-0 !rounded-lg sm:!w-16" />
          <div className="min-w-0">
            <Link
              href={`/performances/${id}`}
              className="inline-flex items-center gap-1 text-xs text-secondary transition-colors duration-150 hover:text-foreground"
            >
              <ArrowLeft size={14} strokeWidth={1.5} />
              공연 상세
            </Link>
            <h1 className="mt-1 truncate text-xl leading-tight font-bold sm:text-2xl">{p.title}</h1>
            <p className="mt-1 truncate text-sm text-secondary">
              {[p.venue?.name, schedule ? scheduleText(schedule.startAt, schedule.status) : "회차 정보 없음"]
                .filter(Boolean)
                .join(" · ")}
            </p>
          </div>
        </div>
        <BookingSteps current={0} />
      </div>

      <div className="mt-8 grid gap-8 lg:grid-cols-[1fr_340px]">
        <div className="min-w-0 space-y-10">
          {layout && (
            <ArenaMap
              layout={layout}
              zones={zones.data.zones}
              scheduleId={scheduleId}
              pickedIds={new Set(picked.map((x) => x.seatId))}
              onToggle={toggle}
              version={mapVersion}
              guard={{ onDecoy: () => setTrapped(true) }}
              focusGrade={focusGrade}
              onFocusGrade={setFocusGrade}
            />
          )}
          {/* 도면이 없는 공연장: 무대 아래로 층별 구역을 늘어놓는다 */}
          {!layout && (<>
          <section>
            <h2 className="mb-4 font-semibold">구역</h2>
            <div className="card p-5">
              <div className="mx-auto mb-5 w-2/3 rounded-b-[999px] border border-t-0 border-line bg-raised py-3 text-center text-xs text-secondary">
                무대
              </div>
              <div className="space-y-3">
                {[...floors.entries()].map(([floor, floorZones]) => (
                  <div key={floor} className="flex items-stretch gap-3">
                    <span className="flex w-10 shrink-0 items-center text-xs text-muted">{floor}</span>
                    <ul className="grid flex-1 gap-3" style={{ gridTemplateColumns: `repeat(${floorZones.length}, 1fr)` }}>
                      {floorZones.map((zone) => {
                        const unsold = zone.price === null;
                        const active = zone.zoneId === activeZoneId;
                        const soldOut = zone.remaining === 0;
                        return (
                          <li key={zone.zoneId}>
                            <button
                              type="button"
                              disabled={unsold}
                              onClick={() => setZoneId(zone.zoneId)}
                              aria-pressed={active}
                              style={{
                                backgroundColor: tint(gradeColor(zone.grade), active ? "40" : "1f"),
                                borderColor: active ? (gradeColor(zone.grade) ?? undefined) : "transparent",
                              }}
                              className="h-full w-full rounded-lg border-2 px-3 py-4 text-left transition-colors duration-150 disabled:opacity-40"
                            >
                              <span className="block text-sm font-medium">{zone.name}</span>
                              <span className="mt-1 block text-xs text-secondary">
                                {unsold ? "판매 제외" : `${gradeLabel(zone.grade)} · ${won(zone.price!)}`}
                              </span>
                              {!unsold && (
                                <span className={`mt-2 block text-xs ${soldOut ? "text-muted" : "text-foreground"}`}>
                                  {soldOut ? "매진" : `${zone.remaining}석 남음`}
                                </span>
                              )}
                            </button>
                          </li>
                        );
                      })}
                    </ul>
                  </div>
                ))}
              </div>
            </div>
          </section>

          <section>
            <h2 className="mb-4 font-semibold">좌석{activeZone ? ` · ${activeZone.name}` : ""}</h2>
            <div className="card p-6">
              {seats.loading && <Loading />}
              {seats.error && <ErrorBox error={seats.error} onRetry={seats.reload} />}
              <div className="space-y-1 overflow-x-auto">
                {[...rows.entries()].map(([row, rowSeats]) => (
                  <div key={row} className="flex items-center gap-1">
                    <span className="w-10 shrink-0 text-xs text-muted">{row}</span>
                    {rowSeats.map((seat) => {
                      const chosen = picked.some((s) => s.seatId === seat.seatId);
                      const available = seat.status === "AVAILABLE";
                      return (
                        <button
                          key={seat.seatId}
                          type="button"
                          onClick={() => toggle(seat)}
                          disabled={!available}
                          aria-pressed={chosen}
                          title={`${seat.row} ${seat.number}번 · ${available ? "선택 가능" : "선택 불가"}`}
                          style={
                            chosen
                              ? undefined
                              : available
                                ? {
                                    backgroundColor: tint(gradeColor(activeZone?.grade), "26"),
                                    borderColor: tint(gradeColor(activeZone?.grade), "80"),
                                  }
                                : undefined
                          }
                          className={`size-11 shrink-0 rounded-md border text-sm transition-colors duration-150 ${
                            chosen
                              ? "border-accent bg-accent text-white"
                              : available
                                ? "hover:brightness-125"
                                : "border-transparent bg-raised text-muted/50"
                          }`}
                        >
                          {seat.number}
                        </button>
                      );
                    })}
                  </div>
                ))}
              </div>
              <div className="mt-6 flex flex-wrap gap-5 text-xs text-secondary">
                <span className="inline-flex items-center gap-2">
                  <i className="size-3 rounded-sm border border-secondary" />
                  선택 가능
                </span>
                <span className="inline-flex items-center gap-2">
                  <i className="size-3 rounded-sm bg-accent" />내 선택
                </span>
                <span className="inline-flex items-center gap-2">
                  <i className="size-3 rounded-sm bg-raised" />
                  선택 불가
                </span>
              </div>
            </div>
          </section>
          </>)}

          {/* 좁은 화면은 주문 패널이 도면 아래로 내려가서, 좌석을 고르는 동안 고른 수와 합계를 아래에 붙여 둔다.
              주문 버튼은 매크로 방어로 위치를 바꾸므로 여기에 두지 않고 패널로 내려 보내기만 한다 */}
          {picked.length > 0 && (
            <div className="sticky bottom-0 z-10 -mx-4 flex items-center justify-between gap-3 border-t border-line bg-background/95 px-4 py-3 backdrop-blur sm:-mx-6 sm:px-6 lg:hidden">
              <span className="text-sm">
                <span className="font-semibold">{picked.length}석</span>
                <span className="ml-2 text-secondary">합계 {won(ticketTotal + feeTotal)}</span>
              </span>
              <a href="#order" className="btn btn-dark rounded-full">
                선택 확인
              </a>
            </div>
          )}
        </div>

        <aside id="order" className="card h-fit scroll-mt-36 space-y-5 p-6 lg:sticky lg:top-28">
          <h2 className="font-semibold">
            선택한 좌석 <span className="text-muted">{picked.length}/{maxPerPerson}</span>
          </h2>
          {orderAtTop && orderButton}
          {picked.length === 0 ? (
            <div>
              <p className="text-sm text-muted">도면에서 구역을 누르고 좌석을 선택하세요</p>
              <ul className="mt-3 space-y-0.5 text-sm">
                {gradeRows.map(([grade, g]) => (
                  <li key={grade}>
                    {/* 도면이 있을 때만 누를 수 있다. 도면 없는 공연장은 강조할 지도가 없다 */}
                    <button
                      type="button"
                      disabled={!layout}
                      aria-pressed={focusGrade === grade}
                      onClick={() => setFocusGrade(focusGrade === grade ? null : grade)}
                      className={`-mx-2 flex w-[calc(100%+1rem)] items-center gap-2 rounded-lg px-2 py-1.5 text-left transition-colors duration-150 enabled:hover:bg-raised ${
                        focusGrade === grade ? "bg-raised" : ""
                      }`}
                    >
                      <span className="size-2.5 shrink-0 rounded-full" style={{ backgroundColor: gradeMapColor(grade) }} />
                      <span className="font-medium">{gradeLabel(grade)}</span>
                      <span className="text-secondary">{won(g.price)}</span>
                      <span className={`ml-auto text-xs ${g.remaining === 0 ? "text-muted" : "text-secondary"}`}>
                        {g.remaining === 0 ? "매진" : `${g.remaining}석`}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          ) : (
            <ul className="space-y-2 text-sm">
              {picked.map((s) => (
                // 고른 좌석은 등급 색 띠를 단 티켓 모양으로 보여 준다
                <li
                  key={s.seatId}
                  className="flex items-center justify-between gap-2 rounded-xl border border-line border-l-4 py-2.5 pr-3 pl-3"
                  style={{ borderLeftColor: gradeMapColor(s.gradeName) }}
                >
                  <span>
                    <span className="font-medium">{s.zoneName} {s.label}</span>
                    <span className="block text-xs text-muted">{gradeLabel(s.gradeName)}</span>
                  </span>
                  <span className="flex items-center gap-3">
                    {won(s.price)}
                    <button
                      type="button"
                      aria-label="선택 해제"
                      className="text-muted transition-colors duration-150 hover:text-foreground"
                      onClick={() => setPicked((c) => c.filter((x) => x.seatId !== s.seatId))}
                    >
                      <X size={16} strokeWidth={1.5} />
                    </button>
                  </span>
                </li>
              ))}
            </ul>
          )}
          <dl className="space-y-2 border-t border-line pt-5 text-sm">
            <div className="flex justify-between">
              <dt className="text-secondary">티켓 금액</dt>
              <dd>{won(ticketTotal)}</dd>
            </div>
            <div className="flex justify-between">
              <dt className="text-secondary">예매 수수료</dt>
              <dd>{won(feeTotal)}</dd>
            </div>
            <div className="flex items-baseline justify-between pt-2">
              <dt>합계</dt>
              <dd className="text-2xl font-bold text-accent-strong">{won(ticketTotal + feeTotal)}</dd>
            </div>
          </dl>
          {paused && (
            <SalePausedModal href={`/performances/${id}`}>
              지금은 예매할 수 없습니다. 재개되면 다시 예매할 수 있습니다
            </SalePausedModal>
          )}
          {postponed && (
            <SalePausedModal href={`/performances/${id}`} title="공연이 연기되었습니다">
              일정이 정해지지 않아 지금은 예매할 수 없습니다
            </SalePausedModal>
          )}
          {message && <p className="text-sm text-accent-strong">{message}</p>}
          {!orderAtTop && orderButton}
          <p className="text-center text-xs text-muted">주문 확인으로 넘어가면 선택한 좌석을 7분간 잡아 둡니다</p>
        </aside>
      </div>
    </div>
  );
}
