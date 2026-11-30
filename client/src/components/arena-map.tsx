"use client";

import { ArrowLeft, ArrowRight, ArrowUp } from "lucide-react";
import { useMemo, useState } from "react";
import { useApi } from "@/lib/api";
import { gradeLabel, gradeMapColor, won } from "@/lib/format";
import { PITCH, type SeatGrid, boundsOf, gridZoneSeats } from "@/lib/seat-layout";
import type { Seat, Zone, ZoneSeats } from "@/lib/types";
import type { Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";
import { Loading } from "@/components/ui";

// 도면이 있는 공연장의 구역 지도. 두 화면이 한 자리를 번갈아 쓴다.
//  1. 전체 지도: 구역을 등급 색으로 칠해 보여 준다. 구역을 누르면
//  2. 누른 구역과, 같은 묶음에서 가장 가까운 구역들을 합쳐 최대 4개를 좌석 화면으로 보여 준다.
// 예전에는 묶음 전체(최대 10개)를 도면 위치 그대로 한 그림에 그려서 구역이 겹쳐 보이고 좌석이 점처럼 작아,
// 확대해야 고를 수 있었다. 이제 구역마다 따로 그리고 화면 칸에 맞춰 키운다. 좌석은 누를 수 있는 크기 아래로 줄지 않는다.
// 구역 좌석 조회는 구역 하나씩이라 보이는 구역 수만큼(최대 4번) 부른다. 묶음 전체를 부르던 처음(최대 10번)보다 적다.

const MAX_ZONES = 4;
// 좌석 한 칸이 화면에서 차지하는 크기(px)의 범위. 작으면 손가락으로 누르기 어렵고, 크면 좌석이 적은 구역이 칸을 넘친다.
const MIN_SEAT_PX = 20;
const MAX_SEAT_PX = 40;
// 좌석 칸(card p-3)의 좌우 안쪽 여백 합
const PANEL_PADDING = 24;

// 도면에 없는 구역(DB 에는 있는데 도면에 이름이 없는 구역)을 보여 줄 때 쓰는 임시 모양
const FALLBACK_SHAPE = (name: string): ZoneShape => ({
  label: name.replace("구역", ""),
  points: [[0, 0], [300, 0], [300, 170], [0, 170]] as Point[],
  rows: "horizontal",
});

// 좌석을 어디서 읽고 무엇을 고를 수 있는지. 판매자 보류석 화면이 바꿔 끼우고, 주지 않으면 예매자 화면의 동작이다.
export type ArenaMapMode = {
  seatsPath: (scheduleId: string, zoneId: number) => string;
  seatLook: (seat: Seat) => { pickable: boolean; className: string; note: string };
  zoneStatus: (zone: Zone) => { text: string; dimmed: boolean };
  legend: React.ReactNode;
};

const BOOKER_MODE: ArenaMapMode = {
  seatsPath: (scheduleId, zoneId) => `/api/v1/schedules/${scheduleId}/zones/${zoneId}/seats`,
  seatLook: (seat) =>
    seat.status === "AVAILABLE"
      ? { pickable: true, className: "arena-seat", note: "" }
      : { pickable: false, className: "arena-seat arena-seat-off", note: " · 선택 불가" },
  zoneStatus: (zone) =>
    zone.remaining === 0 ? { text: "매진", dimmed: true } : { text: `${zone.remaining}석 남음`, dimmed: false },
  legend: <Legend />,
};

type Props = {
  mode?: ArenaMapMode;
  layout: VenueLayout;
  zones: Zone[];
  scheduleId: string;
  pickedIds: Set<number>;
  onToggle: (seat: Seat, zone: Zone) => void;
  // 구역 좌석을 다시 읽게 하려고 올리는 값 (좌석을 놓쳤을 때)
  version: number;
};

export function ArenaMap({ mode = BOOKER_MODE, layout, zones, scheduleId, pickedIds, onToggle, version }: Props) {
  // 좌석 화면의 기준 구역(사용자가 누른 구역). null 이면 전체 지도다.
  const [center, setCenter] = useState<string | null>(null);

  const zoneByName = useMemo(() => new Map(zones.map((z) => [z.name, z])), [zones]);
  const shapeOf = (name: string): ZoneShape => layout.zones[name] ?? FALLBACK_SHAPE(name);
  const unmapped = zones.filter((z) => !layout.zones[z.name]);
  const open = (name: string) => setCenter(name);

  if (center) {
    // 묶음 중 판매하는 구역만 고른다. 누른 구역은 항상 들어간다.
    const group = (layout.groups.find((g) => g.includes(center)) ?? [center]).filter(
      (n) => n === center || (zoneByName.get(n)?.price ?? null) !== null,
    );
    const cells = pickCells(center, group, shapeOf, MAX_ZONES);
    const others = group.filter((n) => !cells.order.includes(n));
    // 한 줄이면 화면 높이의 대부분을, 두 줄이면 반씩 쓴다. 넘치는 구역은 칸 안에서 스크롤한다.
    const heightVh = cells.rows === 1 ? 64 : 34;
    return (
      <section>
        <div className="mb-3 flex flex-wrap items-center gap-2">
          <button type="button" className="btn" onClick={() => setCenter(null)}>
            전체 지도
          </button>
          {others.length > 0 && (
            <div className="flex min-w-0 flex-1 flex-wrap items-center gap-2">
              <span className="text-xs text-muted">옆 구역</span>
              {others.map((n) => (
                <button key={n} type="button" className="chip" onClick={() => setCenter(n)}>
                  {shapeOf(n).label}
                </button>
              ))}
            </div>
          )}
        </div>
        {/* 칸 수를 고정하지 않는다. 구역마다 좌석이 최소 크기로 들어가는 너비를 정하고, 그만큼 들어가면 나란히, 아니면 다음 줄로 넘긴다.
            좌석이 적은 구역(날개·플로어)은 나란히 놓이고, 한 줄에 40석이 넘는 넓은 구역은 한 줄을 다 쓴다. */}
        <div className="flex flex-wrap gap-3">
          {cells.order.map((name) => (
            <ZonePanel
              key={name}
              name={name}
              shape={shapeOf(name)}
              zone={zoneByName.get(name)}
              highlighted={name === center && cells.order.length > 1}
              heightVh={heightVh}
              scheduleId={scheduleId}
              mode={mode}
              venueCenterX={layout.viewBox[0] + layout.viewBox[2] / 2}
              pickedIds={pickedIds}
              onToggle={onToggle}
              version={version}
            />
          ))}
        </div>
        {mode.legend}
      </section>
    );
  }

  const [vx, vy, vw, vh] = layout.viewBox;
  return (
    <section>
      <h2 className="mb-3 font-semibold">구역</h2>
      <div className="card bg-deep p-2">
        <svg viewBox={`${vx} ${vy} ${vw} ${vh}`} className="w-full" role="group" aria-label="구역 지도">
          {layout.decorations.map((d, i) => (
            <g key={i}>
              <rect x={d.x} y={d.y} width={d.width} height={d.height} rx={d.rx ?? 0} fill="#c9cedb" />
              {d.label && (
                <text x={d.x + d.width / 2} y={d.y + d.height / 2 + 5} textAnchor="middle" fontSize={d.label === "STAGE" ? 18 : 11} fontWeight={500} fill="#ffffff">
                  {d.label}
                </text>
              )}
            </g>
          ))}
          {Object.entries(layout.zones).map(([name, shape]) => {
            const zone = zoneByName.get(name);
            if (!zone) return null;
            const unsold = zone.price === null;
            const { text, dimmed } = mode.zoneStatus(zone);
            const [cx, cy] = centroid(shape.points);
            return (
              <g
                key={name}
                role="button"
                tabIndex={unsold ? -1 : 0}
                aria-label={`${name} ${unsold ? "판매 제외" : `${gradeLabel(zone.grade)} ${text}`}`}
                className="arena-zone"
                data-disabled={unsold || undefined}
                onClick={() => !unsold && open(name)}
                onKeyDown={(e) => {
                  if ((e.key === "Enter" || e.key === " ") && !unsold) {
                    e.preventDefault();
                    open(name);
                  }
                }}
              >
                <title>
                  {name}
                  {unsold ? " · 판매 제외" : ` · ${gradeLabel(zone.grade)} ${won(zone.price!)} · ${text}`}
                </title>
                <polygon
                  points={shape.points.map((p) => p.join(",")).join(" ")}
                  fill={unsold ? "#aab0bf" : gradeMapColor(zone.grade)}
                  opacity={dimmed ? 0.4 : 1}
                />
                <text x={cx} y={cy + 5} className="arena-zone-label">
                  {shape.label}
                </text>
              </g>
            );
          })}
        </svg>
      </div>
      <div className="mt-3 flex flex-wrap gap-4 text-xs text-secondary">
        {gradesIn(zones).map((grade) => (
          <span key={grade} className="inline-flex items-center gap-2">
            <i className="size-3 rounded-sm" style={{ backgroundColor: gradeMapColor(grade) }} />
            {gradeLabel(grade)} {won(zones.find((z) => z.grade === grade)?.price ?? 0)}
          </span>
        ))}
      </div>
      {unmapped.length > 0 && (
        <div className="mt-4">
          <p className="mb-2 text-xs text-muted">도면에 없는 구역</p>
          <ul className="flex flex-wrap gap-2">
            {unmapped.map((z) => (
              <li key={z.zoneId}>
                <button type="button" className="chip" disabled={z.price === null} onClick={() => open(z.name)}>
                  {z.name}
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}

function gradesIn(zones: Zone[]): string[] {
  const seen = new Set<string>();
  for (const z of zones) if (z.grade) seen.add(z.grade);
  return [...seen];
}

function centroid(points: Point[]): Point {
  return [points.reduce((s, p) => s + p[0], 0) / points.length, points.reduce((s, p) => s + p[1], 0) / points.length];
}

function Legend() {
  return (
    <div className="mt-3 flex flex-wrap gap-5 text-xs text-secondary">
      <span className="inline-flex items-center gap-2">
        <i className="size-3 rounded-full bg-muted/50" />
        선택 가능
      </span>
      <span className="inline-flex items-center gap-2">
        <i className="size-3 rounded-full bg-accent" />내 선택
      </span>
      <span className="inline-flex items-center gap-2">
        <i className="size-3 rounded-full bg-muted/15" />
        선택 불가
      </span>
    </div>
  );
}

type Cells = { order: string[]; rows: number };

// 누른 구역을 포함해 최대 count 개를 도면에서 붙어 있는 2x2 묶음으로 고르고, 도면 위치대로 칸에 놓는다.
//  - 윗줄(누른 구역의 줄): 누른 구역 + 같은 줄에서 가장 가까운 구역 하나
//  - 아랫줄: 윗줄 구역마다 다른 줄에서 가장 가까운 구역
// 가까운 순서로만 고르면 한 줄에 세 개가 몰려(108·107·109) 2x2 칸에 놓을 때 도면과 위치가 어긋난다.
function pickCells(center: string, names: string[], shapeOf: (name: string) => ZoneShape, count: number): Cells {
  const at = new Map(names.map((name) => [name, centroid(shapeOf(name).points)]));
  const x = (name: string) => at.get(name)?.[0] ?? 0;
  const y = (name: string) => at.get(name)?.[1] ?? 0;
  const distance = (a: string, b: string) => Math.hypot(x(a) - x(b), y(a) - y(b));
  const byX = (a: string, b: string) => x(a) - x(b);
  // 누른 구역 높이의 절반 안이면 같은 줄로 본다.
  const band = boundsOf(shapeOf(center).points).height / 2;
  const sameRow = (name: string) => Math.abs(y(name) - y(center)) < band;
  const closestTo = (anchor: string, pool: string[]) => [...pool].sort((a, b) => distance(a, anchor) - distance(b, anchor))[0];

  const others = names.filter((n) => n !== center);
  const side = closestTo(center, others.filter(sameRow));
  const top = side ? [center, side] : [center];
  const bottom: string[] = [];
  for (const anchor of top) {
    const pick = closestTo(anchor, others.filter((n) => !sameRow(n) && !bottom.includes(n)));
    if (pick) bottom.push(pick);
  }
  // 위 규칙으로 다 못 채우면(같은 줄 구역만 있거나 다른 줄이 모자람) 가까운 구역으로 채운다.
  for (const name of [...others].sort((a, b) => distance(a, center) - distance(b, center))) {
    if (top.length + bottom.length >= count) break;
    if (top.includes(name) || bottom.includes(name)) continue;
    (sameRow(name) ? top : bottom).push(name);
  }
  const shown = [...top, ...bottom];

  // 좌우 날개처럼 열이 세로로 선 구역은 좁고 길어서, 2x2 로 놓으면 칸마다 스크롤이 생긴다. 한 줄로 나란히 놓는다.
  if (shown.length === 1 || shown.every((name) => shapeOf(name).rows === "vertical")) {
    return { order: shown.sort(byX), rows: 1 };
  }
  const rows = [top.sort(byX), bottom.sort(byX)]
    .filter((row) => row.length > 0)
    .sort((a, b) => y(a[0]) - y(b[0]));
  // 윗줄 → 아랫줄, 각 줄은 왼쪽부터. 실제 칸 배치는 화면 너비에 따라 넘어간다(flex-wrap).
  return { order: rows.flat(), rows: rows.length };
}

const STAGE_ARROW = { up: ArrowUp, left: ArrowLeft, right: ArrowRight } as const;

// 구역 하나의 좌석 칸. 그 구역 좌석만 따로 불러와 반듯한 격자로 그리고, 칸 너비에 맞춰 키운다.
function ZonePanel({
  name,
  shape,
  zone,
  highlighted,
  heightVh,
  scheduleId,
  mode,
  venueCenterX,
  pickedIds,
  onToggle,
  version,
}: {
  name: string;
  shape: ZoneShape;
  zone: Zone | undefined;
  highlighted: boolean;
  heightVh: number;
  scheduleId: string;
  mode: ArenaMapMode;
  venueCenterX: number;
  pickedIds: Set<number>;
  onToggle: (seat: Seat, zone: Zone) => void;
  version: number;
}) {
  const path = zone ? mode.seatsPath(scheduleId, zone.zoneId) : null;
  const seats = useApi<ZoneSeats>(path, version > 0 ? { v: version } : undefined);
  const grid = useMemo(
    () => (seats.data ? gridZoneSeats(shape, seats.data.seats, venueCenterX) : null),
    [seats.data, shape, venueCenterX],
  );
  const status = zone ? mode.zoneStatus(zone) : null;
  // 좌석이 최소 크기로 다 들어가는 칸 너비(px). 좌석을 받기 전에는 대략 반 줄로 잡는다.
  const basis = grid ? Math.round(((grid.width + 4) / PITCH) * MIN_SEAT_PX) + PANEL_PADDING : 320;

  return (
    <section
      className={`card flex min-w-0 flex-col p-3 ${highlighted ? "ring-2 ring-[var(--accent)]" : ""}`}
      style={{ flex: `1 1 ${basis}px`, maxWidth: "100%" }}
      aria-label={`${name} 좌석`}
    >
      <header className="mb-2 flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <h3 className="flex items-center gap-2 font-semibold">
          <i className="size-3 rounded-sm" style={{ backgroundColor: gradeMapColor(zone?.grade) }} />
          {shape.label}구역
          {zone?.grade && (
            <span className="text-sm font-normal text-secondary">
              {gradeLabel(zone.grade)} {zone.price !== null && won(zone.price)}
            </span>
          )}
        </h3>
        {status && <span className="text-xs text-secondary">{status.text}</span>}
      </header>
      {seats.loading && <Loading label="좌석을 불러오는 중" />}
      {seats.error && <p className="py-8 text-center text-sm text-accent-strong">좌석을 불러오지 못했습니다</p>}
      {grid && zone && (
        <SeatGridView grid={grid} name={name} zone={zone} heightVh={heightVh} mode={mode} pickedIds={pickedIds} onToggle={onToggle} />
      )}
    </section>
  );
}

function SeatGridView({
  grid,
  name,
  zone,
  heightVh,
  mode,
  pickedIds,
  onToggle,
}: {
  grid: SeatGrid;
  name: string;
  zone: Zone;
  heightVh: number;
  mode: ArenaMapMode;
  pickedIds: Set<number>;
  onToggle: (seat: Seat, zone: Zone) => void;
}) {
  const pad = 2;
  const w = grid.width + 2 * pad;
  const h = grid.height + 2 * pad;
  const Arrow = STAGE_ARROW[grid.stage];
  // 칸 너비를 채우되 높이(heightVh)를 넘지 않게 하고, 좌석 한 칸이 MIN~MAX px 사이가 되게 한다.
  const cols = w / PITCH;
  const width = `clamp(${Math.round(cols * MIN_SEAT_PX)}px, min(100%, calc(${heightVh}vh * ${(w / h).toFixed(4)})), ${Math.round(cols * MAX_SEAT_PX)}px)`;
  return (
    <>
      <p className="mb-1 flex items-center justify-center gap-1 text-xs text-muted">
        <Arrow size={14} strokeWidth={1.5} aria-hidden />
        무대 쪽
      </p>
      <div className="overflow-auto" style={{ maxHeight: `${heightVh + 4}vh` }}>
        <svg
          viewBox={`${-pad} ${-pad} ${w} ${h}`}
          className="mx-auto block"
          style={{ width, aspectRatio: `${w} / ${h}` }}
          role="group"
          aria-label={`${name} 좌석 배치`}
        >
          {grid.rowLabels.map((r) => (
            <text key={r.label} x={r.x} y={r.y} textAnchor={r.anchor} fontSize={6} fill="var(--secondary)">
              {r.label.replace("열", "")}
            </text>
          ))}
          {grid.seats.map(({ seat, x, y }) => {
            const chosen = pickedIds.has(seat.seatId);
            const look = mode.seatLook(seat);
            return (
              <circle
                key={seat.seatId}
                cx={x}
                cy={y}
                r={PITCH * 0.4}
                className={chosen ? "arena-seat arena-seat-picked" : look.className}
                onClick={() => (look.pickable || chosen) && onToggle(seat, zone)}
              >
                <title>
                  {name} {seat.row} {seat.number}번{chosen ? "" : look.note}
                </title>
              </circle>
            );
          })}
        </svg>
      </div>
    </>
  );
}

export function ArenaMapLoading() {
  return <Loading label="지도를 불러오는 중" />;
}
