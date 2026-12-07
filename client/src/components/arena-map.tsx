"use client";

import { ArrowLeft, ArrowRight, ArrowUp, Check } from "lucide-react";
import { Fragment, useLayoutEffect, useMemo, useRef, useState } from "react";
import { useApi } from "@/lib/api";
import { gradeLabel, gradeMapColor, won } from "@/lib/format";
import { PITCH, type SeatGrid, boundsOf, gridZoneSeats, shapeCenter } from "@/lib/seat-layout";
import type { Seat, Zone, ZoneSeats } from "@/lib/types";
import type { Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";
import { Loading } from "@/components/ui";

// 도면이 있는 공연장의 구역 지도. 두 화면이 한 자리를 번갈아 쓴다.
//  1. 전체 지도: 구역을 등급 색으로 칠해 보여 준다. 구역을 누르면
//  2. 누른 구역과, 같은 묶음에서 가장 가까운 구역들을 합쳐 최대 4개를 좌석 화면으로 보여 준다.
// 예전에는 묶음 전체(최대 10개)를 도면 위치 그대로 한 그림에 그려서 구역이 겹쳐 보이고 좌석이 점처럼 작았다.
// 이제 구역마다 따로 그리고, 고른 구역이 모두 스크롤 없이 한 화면(창 높이)에 들어가는 가장 큰 좌석 크기로 맞춘다.
// 구역 좌석 조회는 구역 하나씩이라 보이는 구역 수만큼(최대 4번) 부른다. 묶음 전체를 부르던 처음(최대 10번)보다 적다.

const MAX_ZONES = 4;
// 좌석 한 칸의 크기(px) 범위. 화면에 다 들어가도록 줄이되 MIN 아래로는 줄이지 않는다(그때만 스크롤이 생긴다).
// 폰은 폭이 좁아 어차피 다 들어가지 않으므로 손가락으로 누를 수 있는 크기를 지키고, 넓은 구역은 칸 안에서 옆으로 넘긴다.
// 좌석이 적은 구역이 지나치게 커지지 않게 MAX 로 막는다.
const MIN_SEAT_PX = 10;
const MIN_SEAT_PX_NARROW = 16;
const NARROW_WIDTH = 640;
const MAX_SEAT_PX = 40;
// 좌석 원의 반지름(좌석 칸 대비). 칸을 거의 채워서 작은 화면에서도 누를 자리가 넓다.
const SEAT_RADIUS = 0.44;
// 칸 사이 간격, 칸의 좌우 안쪽 여백과 테두리 합(p-3 + 1px 테두리), 칸의 머리 줄과 위아래 안쪽 여백·테두리 합(h-6 + p-3 + 테두리)
const GAP = 12;
const PANEL_X = 24 + 2;
const PANEL_CHROME = 24 + 24 + 2;
// 좌석 화면 아래에 남겨 둘 높이(범례와 여백)
const LEGEND_SPACE = 48;
// 구역마다 섞어 넣는 함정 좌석 수. 사람에게는 보이지 않고 DOM 에만 있다.
const DECOYS_PER_ZONE = 2;
// 예매자 화면에서 좌석 칸 위(또는 옆)에 붙는 STAGE 띠의 두께와 좌석까지의 간격(px)
const STAGE_BAND = 14 + 6;
// 구역 칸의 최소 너비(px). 좌석이 한두 줄인 좁은 구역(BOX 등)은 칸이 좌석 폭만큼 좁아져 머리 줄이 잘렸다.
// 머리 줄 전체(가격 포함, 약 280)를 최소로 두면 다른 칸의 좌석까지 9~10px 로 작아져서, 구역 이름·남은 좌석만 들어가게 두고
// 이보다 좁은 칸은 가격을 뺀다. (가격은 칸의 등급 색과 주문 칸의 등급별 가격으로 보인다)
const MIN_PANEL = 176;
const FULL_HEADER = 280;

// 도면에 없는 구역(DB 에는 있는데 도면에 이름이 없는 구역)을 보여 줄 때 쓰는 임시 모양
const FALLBACK_SHAPE = (name: string): ZoneShape => ({
  label: name.replace("구역", ""),
  points: [[0, 0], [300, 0], [300, 170], [0, 170]] as Point[],
  rows: "horizontal",
});

// 좌석을 어디서 읽고 무엇을 고를 수 있는지. 판매자 보류석 화면이 바꿔 끼우고, 주지 않으면 예매자 화면의 동작이다.
export type ArenaMapMode = {
  seatsPath: (scheduleId: string, zoneId: number) => string;
  // 여러 구역 좌석을 한 번에 읽는 주소(쿼리 제외, zoneIds 는 호출하는 쪽이 붙인다). 있으면 좌석 화면이 이것 하나로 읽고, 없으면 구역마다 seatsPath 를 부른다.
  zonesSeatsPath?: (scheduleId: string) => string;
  seatLook: (seat: Seat) => { pickable: boolean; className: string; note: string };
  zoneStatus: (zone: Zone) => { text: string; dimmed: boolean };
  legend: React.ReactNode;
  // 예매자 화면만 켠다: 좌석을 등급 색으로 칠하고, 고른 좌석에 체크, 좌석 말풍선, STAGE 띠, 전체 지도의 남은 좌석 수를 보여 준다.
  // 판매자 보류석 화면은 보류석을 주황으로 구분해야 해서 등급 색을 섞지 않는다.
  decorated?: boolean;
};

const BOOKER_MODE: ArenaMapMode = {
  seatsPath: (scheduleId, zoneId) => `/api/v1/schedules/${scheduleId}/zones/${zoneId}/seats`,
  // 구역을 누르면 보이는 구역(최대 4개)을 한 번에 읽는다. (PFM-05)
  zonesSeatsPath: (scheduleId) => `/api/v1/schedules/${scheduleId}/zones/seats`,
  seatLook: (seat) =>
    seat.status === "AVAILABLE"
      ? { pickable: true, className: "arena-seat", note: "" }
      : { pickable: false, className: "arena-seat arena-seat-off", note: " · 선택 불가" },
  zoneStatus: (zone) =>
    zone.remaining === 0 ? { text: "매진", dimmed: true } : { text: `${zone.remaining}석 남음`, dimmed: false },
  legend: <Legend />,
  decorated: true,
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
  // 주면 화면을 클릭하는 매크로를 막는다. 좌석을 그리는 순서를 섞고, 보이지 않는 함정 좌석을 섞어 넣는다.
  // 좌석 번호를 그대로 주는 API 를 직접 부르는 매크로는 막지 못한다. 판매자 보류석 화면은 쓰지 않는다.
  guard?: { onDecoy: () => void };
  // 전체 지도에서 강조할 등급. 다른 등급 구역은 흐리게 그린다. 예매 화면의 오른쪽 등급 목록과 함께 쓴다.
  focusGrade?: string | null;
  onFocusGrade?: (grade: string | null) => void;
};

export function ArenaMap({
  mode = BOOKER_MODE,
  layout,
  zones,
  scheduleId,
  pickedIds,
  onToggle,
  version,
  guard,
  focusGrade = null,
  onFocusGrade,
}: Props) {
  // 좌석 화면의 기준 구역(사용자가 누른 구역). null 이면 전체 지도다.
  const [center, setCenter] = useState<string | null>(null);
  // 전체 지도에서 마우스를 올린(또는 키보드로 고른) 구역의 안내 카드. x·y 는 지도 상자 안의 px 이다.
  const [hover, setHover] = useState<{ name: string; x: number; y: number } | null>(null);
  const mapBoxRef = useRef<HTMLDivElement>(null);
  const showZoneCard = (name: string, el: SVGGElement) => {
    const box = mapBoxRef.current?.getBoundingClientRect();
    if (!box) return;
    const r = el.getBoundingClientRect();
    // 카드가 지도 밖으로 나가지 않게 가운데 자리를 양 끝에서 안쪽으로 당긴다
    const x = Math.min(Math.max(r.left + r.width / 2 - box.left, 110), box.width - 110);
    setHover({ name, x, y: r.top - box.top });
  };
  // 좌석 화면을 보다가 등급을 누르면 그 등급 구역이 보이도록 전체 지도로 돌아간다.
  const [seenFocus, setSeenFocus] = useState(focusGrade);
  if (seenFocus !== focusGrade) {
    setSeenFocus(focusGrade);
    setCenter(null);
  }

  const zoneByName = useMemo(() => new Map(zones.map((z) => [z.name, z])), [zones]);
  const shapeOf = (name: string): ZoneShape => layout.zones[name] ?? FALLBACK_SHAPE(name);
  const unmapped = zones.filter((z) => !layout.zones[z.name]);
  const open = (name: string) => {
    setHover(null);
    setCenter(name);
  };

  if (center) {
    // 묶음 중 판매하는 구역만 고른다. 누른 구역은 항상 들어간다.
    const group = (layout.groups.find((g) => g.includes(center)) ?? [center]).filter(
      (n) => n === center || (zoneByName.get(n)?.price ?? null) !== null,
    );
    const cells = pickCells(center, group, shapeOf, MAX_ZONES);
    return (
      <GroupView
        key={center}
        center={center}
        cells={cells}
        onBack={() => setCenter(null)}
        zoneByName={zoneByName}
        shapeOf={shapeOf}
        scheduleId={scheduleId}
        mode={mode}
        venueCenterX={layout.viewBox[0] + layout.viewBox[2] / 2}
        pickedIds={pickedIds}
        onToggle={onToggle}
        version={version}
        guard={guard}
      />
    );
  }

  const [vx, vy, vw, vh] = layout.viewBox;
  const rich = mode.decorated === true;
  const stage = layout.decorations.find((d) => d.label === "STAGE");
  const hovered = hover ? zoneByName.get(hover.name) : undefined;
  return (
    <section>
      <h2 className="mb-3 font-semibold">구역</h2>
      <div ref={mapBoxRef} className="card relative bg-deep p-2">
        <svg
          viewBox={`${vx} ${vy} ${vw} ${vh}`}
          className={`max-h-[calc(100dvh-10rem)] w-full ${rich ? "arena-map-rich" : ""}`}
          role="group"
          aria-label="구역 지도"
        >
          <defs>
            <pattern id="arena-soldout" width="8" height="8" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
              <rect width="3" height="8" fill="#ffffff" opacity=".45" />
            </pattern>
            <linearGradient id="arena-stage" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stopColor="#6b7189" />
              <stop offset="1" stopColor="#585d74" />
            </linearGradient>
            {/* 구역 위쪽을 살짝 밝게 해서 평평한 색면이 블록처럼 보이게 한다 */}
            <linearGradient id="arena-sheen" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stopColor="#ffffff" stopOpacity=".14" />
              <stop offset=".55" stopColor="#ffffff" stopOpacity="0" />
            </linearGradient>
            <radialGradient id="arena-glow">
              <stop offset="0" stopColor="#ffffff" stopOpacity=".7" />
              <stop offset="1" stopColor="#ffffff" stopOpacity="0" />
            </radialGradient>
          </defs>
          {/* 무대 쪽 바닥이 밝게: 조명이 무대 앞으로 퍼지는 느낌을 주고 시선을 무대로 모은다 */}
          {rich && stage && (
            <ellipse
              cx={stage.x + stage.width / 2}
              cy={stage.y + stage.height}
              rx={Math.max(stage.width * 1.4, vw * 0.45)}
              ry={vh * 0.42}
              fill="url(#arena-glow)"
            />
          )}
          {rich && floorDividers(layout, zones).map((y) => (
            <line key={y} x1={vx + 70} x2={vx + vw - 10} y1={y} y2={y} className="arena-floor-line" />
          ))}
          {layout.decorations.map((d, i) => {
            if (!rich) {
              return (
                <g key={i}>
                  <rect x={d.x} y={d.y} width={d.width} height={d.height} rx={d.rx ?? 0} fill="#c9cedb" />
                  {d.label && (
                    <text x={d.x + d.width / 2} y={d.y + d.height / 2 + 5} textAnchor="middle" fontSize={d.label === "STAGE" ? 18 : 11} fontWeight={500} fill="#ffffff">
                      {d.label}
                    </text>
                  )}
                </g>
              );
            }
            const floor = d.label !== undefined && /층$/.test(d.label);
            // 이름 없는 도형(돌출 무대·리프트)은 무대의 일부라 무대 색으로 칠한다. FOH 같은 다른 이름표는 무대와 구분되는 회색이다.
            const stagePart = d.label === "STAGE" || d.label === undefined;
            if (floor) {
              return (
                <g key={i}>
                  <rect x={d.x - 4} y={d.y} width={d.width + 8} height={d.height} rx={d.height / 2} className="arena-floor-pill" />
                  <text x={d.x + d.width / 2} y={d.y + d.height / 2 + 4} className="arena-floor-text">
                    {d.label}
                  </text>
                </g>
              );
            }
            return (
              <g key={i}>
                <rect
                  x={d.x}
                  y={d.y}
                  width={d.width}
                  height={d.height}
                  rx={d.rx ?? 0}
                  fill={stagePart ? "url(#arena-stage)" : "#9aa1b2"}
                  className={stagePart ? "arena-stage" : undefined}
                />
                {d.label && (
                  <text
                    x={d.x + d.width / 2}
                    y={d.y + d.height / 2 + (d.label === "STAGE" ? 6 : 4)}
                    textAnchor="middle"
                    fontSize={d.label === "STAGE" ? 16 : 10}
                    fontWeight={500}
                    letterSpacing={d.label === "STAGE" ? 3 : 1}
                    fill="#ffffff"
                  >
                    {d.label}
                  </text>
                )}
              </g>
            );
          })}
          {Object.entries(layout.zones).map(([name, shape]) => {
            const zone = zoneByName.get(name);
            if (!zone) return null;
            const unsold = zone.price === null;
            const { text, dimmed } = mode.zoneStatus(zone);
            const [cx, cy] = centroid(shape.points);
            const soldOut = !unsold && zone.remaining === 0;
            const faded = focusGrade !== null && zone.grade !== focusGrade;
            // 남은 좌석 수는 판매하는 구역에만 이름 아래에 붙인다
            const badge = mode.decorated && !unsold ? (soldOut ? "매진" : `${zone.remaining}석`) : null;
            return (
              <g
                key={name}
                role="button"
                tabIndex={unsold ? -1 : 0}
                aria-label={`${name} ${unsold ? "판매 제외" : `${gradeLabel(zone.grade)} ${text}`}`}
                className="arena-zone"
                data-disabled={unsold || undefined}
                onClick={() => !unsold && open(name)}
                onMouseEnter={rich ? (e) => showZoneCard(name, e.currentTarget) : undefined}
                onMouseLeave={rich ? () => setHover(null) : undefined}
                onFocus={rich ? (e) => showZoneCard(name, e.currentTarget) : undefined}
                onBlur={rich ? () => setHover(null) : undefined}
                onKeyDown={(e) => {
                  if ((e.key === "Enter" || e.key === " ") && !unsold) {
                    e.preventDefault();
                    open(name);
                  }
                }}
              >
                {!rich && (
                  <title>
                    {name}
                    {unsold ? " · 판매 제외" : ` · ${gradeLabel(zone.grade)} ${won(zone.price!)} · ${text}`}
                  </title>
                )}
                <polygon
                  points={shape.points.map((p) => p.join(",")).join(" ")}
                  fill={unsold ? "#aab0bf" : gradeMapColor(zone.grade)}
                  opacity={faded ? 0.18 : dimmed ? 0.4 : 1}
                />
                {rich && !faded && (
                  <polygon points={shape.points.map((p) => p.join(",")).join(" ")} fill="url(#arena-sheen)" className="arena-zone-sheen" />
                )}
                {mode.decorated && soldOut && (
                  <polygon points={shape.points.map((p) => p.join(",")).join(" ")} fill="url(#arena-soldout)" className="arena-zone-sheen" />
                )}
                <text x={cx} y={badge ? cy - 1 : cy + 5} className="arena-zone-label" style={{ opacity: faded ? 0.6 : 1, fontSize: labelSize(shape.label, shape.points) }}>
                  {shape.label}
                </text>
                {badge && (
                  <text x={cx} y={cy + 13} className="arena-zone-badge" style={faded ? { opacity: 0.55 } : undefined}>
                    {badge}
                  </text>
                )}
              </g>
            );
          })}
        </svg>
        {hover && hovered && (
          <div
            role="tooltip"
            className="pointer-events-none absolute z-20 w-max max-w-56 -translate-x-1/2 -translate-y-full rounded-xl bg-foreground px-3.5 py-2.5 text-xs text-white shadow-lg"
            style={{ left: hover.x, top: hover.y - 8 }}
          >
            <p className="text-sm font-semibold">{hover.name}</p>
            {hovered.price === null ? (
              <p className="mt-0.5 text-white/70">판매하지 않는 구역</p>
            ) : (
              <>
                <p className="mt-0.5 flex items-center gap-1.5">
                  <i className="size-2 rounded-full" style={{ backgroundColor: gradeMapColor(hovered.grade) }} />
                  {gradeLabel(hovered.grade)} {won(hovered.price)} · {mode.zoneStatus(hovered).text}
                </p>
                <p className="mt-1 text-white/60">눌러서 좌석 보기</p>
              </>
            )}
          </div>
        )}
      </div>
      <div className="mt-3 flex flex-wrap gap-4 text-xs text-secondary">
        {gradesIn(zones).map((grade) => {
          const content = (
            <>
              <i className="size-3 rounded-sm" style={{ backgroundColor: gradeMapColor(grade) }} />
              {gradeLabel(grade)} {won(zones.find((z) => z.grade === grade)?.price ?? 0)}
            </>
          );
          // 등급을 누르면 그 등급 구역만 진하게 보여 주고, 다시 누르면 모두 보여 준다
          return onFocusGrade ? (
            <button
              key={grade}
              type="button"
              aria-pressed={focusGrade === grade}
              className={`inline-flex items-center gap-2 rounded-full px-2 py-1 transition-colors duration-150 hover:bg-raised ${
                focusGrade === grade ? "bg-raised font-semibold text-foreground" : ""
              }`}
              onClick={() => onFocusGrade(focusGrade === grade ? null : grade)}
            >
              {content}
            </button>
          ) : (
            <span key={grade} className="inline-flex items-center gap-2">
              {content}
            </span>
          );
        })}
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

// 층 사이 구분선의 높이들. 층마다 구역이 차지하는 위아래 끝을 구하고, 위층의 아래 끝과 아래층의 위 끝 사이 가운데에 긋는다.
// 층 이름(zone.floor)을 모르는 도면(콘서트장처럼 한 층)은 선이 생기지 않는다.
function floorDividers(layout: VenueLayout, zones: Zone[]): number[] {
  const spans = new Map<string, { top: number; bottom: number }>();
  for (const zone of zones) {
    const shape = layout.zones[zone.name];
    if (!shape || !zone.floor) continue;
    const { y0, y1 } = boundsOf(shape.points);
    const span = spans.get(zone.floor);
    spans.set(zone.floor, span ? { top: Math.min(span.top, y0), bottom: Math.max(span.bottom, y1) } : { top: y0, bottom: y1 });
  }
  const sorted = [...spans.values()].sort((a, b) => a.top - b.top);
  return sorted.slice(1).flatMap((span, i) => (span.top > sorted[i].bottom ? [Math.round((sorted[i].bottom + span.top) / 2)] : []));
}

function gradesIn(zones: Zone[]): string[] {
  const seen = new Set<string>();
  for (const z of zones) if (z.grade) seen.add(z.grade);
  return [...seen];
}

// 이름표 자리와 구역끼리의 거리 기준. 구역 모양이 좌석 배치를 따라가서(삼각형 등) 넓이 중심을 쓴다.
const centroid = (points: Point[]): Point => shapeCenter(points);

// 이름표 글자 크기. 좁은 박스석(폭 36)에 "BOX1"을 15px 로 쓰면 양옆으로 넘쳐서, 구역 폭에 들어가게 줄인다.
// 글자 폭은 글자 크기의 0.62배로 어림한다(영문·숫자 기준, 한글 이름표는 쓰지 않는다).
const labelSize = (label: string, points: Point[]) => {
  const xs = points.map((p) => p[0]);
  return Math.min(15, (Math.max(...xs) - Math.min(...xs) - 6) / (label.length * 0.62));
};

function Legend() {
  return (
    <div className="mt-3 flex flex-wrap gap-5 text-xs text-secondary">
      <span className="inline-flex items-center gap-2">
        {/* 선택 가능한 좌석은 등급 색이라 대표 색 몇 개를 겹쳐 보여 준다 */}
        <span className="flex -space-x-1">
          {["VIP", "R", "S"].map((g) => (
            <i key={g} className="size-3 rounded-full ring-2 ring-[var(--surface)]" style={{ backgroundColor: gradeMapColor(g) }} />
          ))}
        </span>
        선택 가능(등급 색)
      </span>
      <span className="inline-flex items-center gap-2">
        <i className="flex size-3 items-center justify-center rounded-full bg-foreground">
          <Check size={8} strokeWidth={4} className="text-white" />
        </i>
        내 선택
      </span>
      <span className="inline-flex items-center gap-2">
        <i className="size-3 rounded-full bg-[#e6e8ee]" />
        선택 불가
      </span>
    </div>
  );
}

// order: 화면에 놓는 순서, lines: 도면의 줄(윗줄·아랫줄). 실제 배치는 화면 크기에 맞춰 GroupView 가 정한다.
type Cells = { order: string[]; lines: string[][] };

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
    const line = shown.sort(byX);
    return { order: line, lines: [line] };
  }
  const rows = [top.sort(byX), bottom.sort(byX)]
    .filter((row) => row.length > 0)
    .sort((a, b) => y(a[0]) - y(b[0]));
  // 윗줄 → 아랫줄, 각 줄은 왼쪽부터
  return { order: rows.flat(), lines: rows };
}

const STAGE_ARROW = { up: ArrowUp, left: ArrowLeft, right: ArrowRight } as const;

type Fit = { lines: string[][]; seat: number };
// band: STAGE 띠가 칸에 더하는 너비(옆 띠)·높이(위 띠)(px)
type Dims = { cols: number; rows: number; bandX: number; bandY: number };

// 고른 구역들을 어떻게 줄 세울지 몇 가지를 해 보고, 모두 스크롤 없이 들어가면서 좌석이 가장 커지는 것을 고른다.
//  - 한 줄에 모두 / 도면의 줄 그대로 / 구역마다 한 줄 / (4개면) 두 개씩 두 줄
// 좌석 크기는 모든 구역이 같다. 구역마다 크기가 다르면 같은 좌석이 다른 크기로 보여서 헷갈린다.
function fitLayout(cells: Cells, dims: Map<string, Dims>, width: number, height: number): Fit {
  const { order, lines } = cells;
  const candidates: string[][][] = [[order], lines, order.map((name) => [name])];
  if (order.length === 4) candidates.push([order.slice(0, 2), order.slice(2)]);
  let best: Fit = { lines: [order], seat: 0 };
  for (const candidate of candidates) {
    // 가로: 줄마다 (좌석 칸 합 × 크기 + 칸 여백 + 칸 사이)가 너비를 넘지 않아야 한다
    const byWidth = Math.min(...candidate.map((line) => lineSeat(line, dims, width)));
    // 세로: 줄마다 가장 높은 구역의 (좌석 줄 × 크기 + 칸 머리)의 합이 높이를 넘지 않아야 한다
    const tallest = candidate.reduce((sum, line) => sum + Math.max(...line.map((name) => dims.get(name)?.rows ?? 1)), 0);
    const bands = candidate.reduce((sum, line) => sum + Math.max(...line.map((name) => dims.get(name)?.bandY ?? 0)), 0);
    const byHeight = (height - GAP * (candidate.length - 1) - PANEL_CHROME * candidate.length - bands) / tallest;
    const seat = Math.min(byWidth, byHeight, MAX_SEAT_PX);
    if (seat > best.seat) best = { lines: candidate, seat };
  }
  const min = width < NARROW_WIDTH ? MIN_SEAT_PX_NARROW : MIN_SEAT_PX;
  return { lines: best.lines, seat: Math.max(Math.floor(best.seat * 10) / 10, min) };
}

// 한 줄에 놓은 칸들이 너비를 넘지 않는 가장 큰 좌석 크기. 최소 너비에 걸린 칸은 그 너비로 고정하고 나머지 칸으로 다시 나눈다.
function lineSeat(line: string[], dims: Map<string, Dims>, width: number): number {
  const cols = (name: string) => dims.get(name)?.cols ?? 1;
  const chrome = (name: string) => PANEL_X + (dims.get(name)?.bandX ?? 0);
  const fixed = new Set<string>();
  for (;;) {
    const free = line.filter((name) => !fixed.has(name));
    const used = GAP * (line.length - 1) + fixed.size * MIN_PANEL + free.reduce((sum, name) => sum + chrome(name), 0);
    if (used > width) return 0;
    const seat = free.length > 0 ? (width - used) / free.reduce((sum, name) => sum + cols(name), 0) : MAX_SEAT_PX;
    const narrow = free.filter((name) => cols(name) * seat + chrome(name) < MIN_PANEL);
    if (narrow.length === 0) return seat;
    narrow.forEach((name) => fixed.add(name));
  }
}

// 좌석 화면이 쓸 수 있는 크기. 너비는 칸을 놓는 상자, 높이는 창 아래 끝에서 상자 위 끝까지(범례 자리는 뺀다)다.
// 처음 열 때 상자를 고정 머리글 바로 아래로 올려 두므로 보통은 머리글·도구 줄을 뺀 창 높이가 된다.
// 페이지가 짧아 끝까지 올라가지 못하면 실제로 놓인 자리에서 재서 그래도 넘치지 않는다.
// 창 크기가 바뀔 때는 스크롤 위치와 상관없이 같은 값이 나오도록 "올렸을 때의 위치"를 기준으로 다시 잰다.
function useAvailableSize(sectionRef: React.RefObject<HTMLElement | null>, boxRef: React.RefObject<HTMLDivElement | null>) {
  const [size, setSize] = useState<{ width: number; height: number } | null>(null);
  useLayoutEffect(() => {
    const section = sectionRef.current;
    const box = boxRef.current;
    if (!section || !box) return;
    const header = stickyHeaderHeight();
    const measure = () => {
      // 칸이 그려지면 페이지가 길어져서 처음에 못 올라간 만큼 더 올라갈 수 있다. 잴 때마다 다시 맞춘다.
      // (상자·창 크기가 바뀔 때만 불리고, 사용자가 스크롤할 때는 불리지 않는다)
      window.scrollTo({ top: section.getBoundingClientRect().top + window.scrollY - header - 8, behavior: "instant" });
      // 상자 위 끝이 문서에서 있는 자리와, 올렸을 때 창에서 있을 자리 중 아래쪽
      const boxTopInPage = box.getBoundingClientRect().top + window.scrollY;
      const maxScroll = document.documentElement.scrollHeight - window.innerHeight;
      const sectionTopInPage = section.getBoundingClientRect().top + window.scrollY;
      const scrolled = Math.min(Math.max(sectionTopInPage - header - 8, 0), Math.max(maxScroll, 0));
      setSize({ width: box.clientWidth, height: window.innerHeight - (boxTopInPage - scrolled) - LEGEND_SPACE });
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(box);
    window.addEventListener("resize", measure);
    return () => {
      observer.disconnect();
      window.removeEventListener("resize", measure);
    };
  }, [sectionRef, boxRef]);
  return size;
}

// 예매자 화면의 고정 머리글 높이. 판매자·관리자 화면에는 없다.
function stickyHeaderHeight(): number {
  return document.querySelector<HTMLElement>("header.sticky")?.getBoundingClientRect().height ?? 0;
}

function GroupView({
  center,
  cells,
  onBack,
  zoneByName,
  shapeOf,
  scheduleId,
  mode,
  venueCenterX,
  pickedIds,
  onToggle,
  version,
  guard,
}: {
  center: string;
  cells: Cells;
  onBack: () => void;
  zoneByName: Map<string, Zone>;
  shapeOf: (name: string) => ZoneShape;
  scheduleId: string;
  mode: ArenaMapMode;
  venueCenterX: number;
  pickedIds: Set<number>;
  onToggle: (seat: Seat, zone: Zone) => void;
  version: number;
  guard?: { onDecoy: () => void };
}) {
  const sectionRef = useRef<HTMLElement>(null);
  const boxRef = useRef<HTMLDivElement>(null);
  // 열자마자 좌석 화면의 맨 위를 고정 머리글 바로 아래로 올리고, 남는 크기를 잰다.
  const size = useAvailableSize(sectionRef, boxRef);

  // 예매자 화면은 보이는 구역을 한 번에 읽는다(PFM-05). 판매자 보류석 화면은 여러 구역 API 가 없어서 구역마다 읽는다.
  // 훅 개수가 렌더마다 같아야 해서 다섯 개를 모두 두고, 쓰지 않는 쪽은 주소를 비워(null) 부르지 않는다.
  const query = version > 0 ? { v: version } : undefined;
  const zones = cells.order.flatMap((name) => zoneByName.get(name) ?? []);
  const batch = mode.zonesSeatsPath;
  const together = useApi<ZoneSeats[]>(
    batch && zones.length > 0 ? batch(scheduleId) : null,
    { zoneIds: zones.map((zone) => zone.zoneId).join(","), ...query },
  );
  const pathOf = (index: number) => (!batch && zones[index] ? mode.seatsPath(scheduleId, zones[index].zoneId) : null);
  const r0 = useApi<ZoneSeats>(pathOf(0), query);
  const r1 = useApi<ZoneSeats>(pathOf(1), query);
  const r2 = useApi<ZoneSeats>(pathOf(2), query);
  const r3 = useApi<ZoneSeats>(pathOf(3), query);
  const each = [r0, r1, r2, r3].slice(0, batch ? 0 : zones.length);
  const guarded = guard !== undefined;
  const grids = useMemo(() => {
    const received = batch ? (together.data ?? []) : [r0.data, r1.data, r2.data, r3.data].flatMap((data) => data ?? []);
    const map = new Map<string, SeatGrid>();
    for (const name of cells.order) {
      const zone = zoneByName.get(name);
      const data = received.find((item) => item.zoneId === zone?.zoneId);
      if (!data) continue;
      const grid = gridZoneSeats(shapeOf(name), data.seats, venueCenterX);
      map.set(name, guarded ? scramble(grid) : grid);
    }
    return map;
    // shapeOf·zoneByName 은 렌더마다 새로 만들어지지만 같은 도면과 같은 구역 요약을 본다
    // 좌석을 받을 때만 다시 섞는다. 렌더마다 섞으면 좌석을 누를 때마다 DOM 이 바뀌어 매크로가 아닌 사람도 불편하다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cells.order, venueCenterX, batch, guarded, together.data, r0.data, r1.data, r2.data, r3.data]);
  const loading = batch ? together.loading : each.some((r) => r.loading);
  const failed = batch
    ? together.error
      ? cells.order
      : []
    : cells.order.filter((_, index) => each[index]?.error);

  const dims = new Map(
    [...grids].map(([name, grid]) => {
      const band = mode.decorated ? STAGE_BAND : 0;
      const side = grid.stage !== "up";
      return [name, { cols: (grid.width + 4) / PITCH, rows: (grid.height + 4) / PITCH, bandX: side ? band : 0, bandY: side ? 0 : band }];
    }),
  );
  const fit = size && !loading ? fitLayout(cells, dims, size.width, size.height) : null;

  return (
    <section ref={sectionRef}>
      {/* 다른 구역은 전체 지도로 돌아가서 고른다. 옆 구역으로 바로 넘어가는 버튼은 여러 개가 늘어서 헷갈려서 두지 않는다 */}
      <div className="flex flex-wrap items-center gap-2 pb-3">
        <button type="button" className="btn" onClick={onBack}>
          전체 지도
        </button>
      </div>
      <div ref={boxRef} className="flex flex-col gap-3">
        {loading && <Loading label="좌석을 불러오는 중" />}
        {failed.length > 0 && (
          <p className="py-4 text-center text-sm text-accent-strong">
            {failed.map((n) => shapeOf(n).label).join(", ")}구역 좌석을 불러오지 못했습니다
          </p>
        )}
        {fit?.lines.map((line) => (
          <div key={line.join()} className="flex justify-center gap-3">
            {line.map((name) => {
              const grid = grids.get(name);
              const zone = zoneByName.get(name);
              if (!grid || !zone) return null;
              return (
                <ZonePanel
                  key={name}
                  name={name}
                  label={shapeOf(name).label}
                  zone={zone}
                  grid={grid}
                  seat={fit.seat}
                  highlighted={name === center && cells.order.length > 1}
                  mode={mode}
                  pickedIds={pickedIds}
                  onToggle={onToggle}
                  onDecoy={guard?.onDecoy}
                />
              );
            })}
          </div>
        ))}
      </div>
      {mode.legend}
    </section>
  );
}

// 구역 하나의 좌석 칸. 머리(구역·등급·남은 좌석·무대 방향)는 한 줄로 두어 좌석에 높이를 더 준다.
function ZonePanel({
  name,
  label,
  zone,
  grid,
  seat,
  highlighted,
  mode,
  pickedIds,
  onToggle,
  onDecoy,
}: {
  name: string;
  label: string;
  zone: Zone;
  grid: SeatGrid;
  // 좌석 한 칸의 크기(px). 모든 칸이 같은 값을 쓴다.
  seat: number;
  highlighted: boolean;
  mode: ArenaMapMode;
  pickedIds: Set<number>;
  onToggle: (seat: Seat, zone: Zone) => void;
  onDecoy?: () => void;
}) {
  const pad = 2;
  const w = grid.width + 2 * pad;
  const h = grid.height + 2 * pad;
  const scale = seat / PITCH;
  const status = mode.zoneStatus(zone);
  const Arrow = STAGE_ARROW[grid.stage];
  const decorated = mode.decorated === true;
  const side = decorated && grid.stage !== "up";
  const sectionRef = useRef<HTMLElement>(null);
  // 좌석에 마우스를 올리면 띄우는 말풍선. 브라우저 기본 툴팁은 늦게 뜨고 가격을 담지 못한다.
  // 폰은 누르면 좌석이 골라지면서 말풍선도 남아서 무엇을 골랐는지 보인다.
  // 문구는 그릴 때 만든다. 좌석을 누르면 "내 선택"이 바로 붙어야 해서다.
  const [tip, setTip] = useState<{ x: number; y: number; seat: Seat } | null>(null);
  const showTip = (e: React.MouseEvent<SVGCircleElement>, s: Seat) => {
    const box = sectionRef.current?.getBoundingClientRect();
    const dot = e.currentTarget.getBoundingClientRect();
    if (box) setTip({ x: dot.left + dot.width / 2 - box.left, y: dot.top - box.top, seat: s });
  };
  const panelWidth = Math.max(w * scale + PANEL_X + (side ? STAGE_BAND : 0), MIN_PANEL);
  const price = zone.grade ? `${gradeLabel(zone.grade)}${zone.price !== null ? ` ${won(zone.price)}` : ""}` : "";
  const r = PITCH * SEAT_RADIUS;
  const titleOf = (s: Seat) => `${name} ${s.row} ${s.number}번`;
  const noteOf = (s: Seat) => (pickedIds.has(s.seatId) ? " · 내 선택" : mode.seatLook(s).note);

  const band = decorated && (
    <div
      aria-hidden
      className={`flex shrink-0 items-center justify-center rounded-md bg-[#c9cedb] text-[10px] font-semibold tracking-widest text-white ${
        side ? "w-3.5 self-stretch [writing-mode:vertical-rl]" : "mb-1.5 h-3.5"
      }`}
    >
      STAGE
    </div>
  );

  return (
    <section
      ref={sectionRef}
      className={`card relative min-w-0 p-3 ${highlighted ? "ring-2 ring-[var(--accent)]" : ""}`}
      style={{ width: panelWidth, maxWidth: "100%" }}
      aria-label={`${name} 좌석`}
    >
      <header className="flex h-6 items-center gap-2 overflow-hidden text-sm whitespace-nowrap" title={`${name} ${status.text}`}>
        <i className="size-3 shrink-0 rounded-sm" style={{ backgroundColor: gradeMapColor(zone.grade) }} />
        <span className="shrink-0 font-semibold">{label}구역</span>
        {price && panelWidth >= FULL_HEADER && <span className="truncate text-secondary">{price}</span>}
        <span className="ml-auto flex shrink-0 items-center gap-1 text-xs text-muted">
          {status.text}
          {/* 예매자 화면은 STAGE 띠가 방향을 보여 주므로 화살표를 빼고 남은 좌석만 둔다 */}
          {!decorated && (
            <>
              {" · "}
              <Arrow size={12} strokeWidth={1.5} aria-label="무대 쪽" />
              무대
            </>
          )}
        </span>
      </header>
      <div className={side ? `flex gap-1.5 ${grid.stage === "right" ? "flex-row-reverse" : ""}` : ""}>
        {band}
        {/* 좌석을 줄이지 않고, 칸보다 넓으면(폰) 이 안에서만 옆으로 넘긴다 */}
        <div className="min-w-0 flex-1 overflow-x-auto">
          <svg
            viewBox={`${-pad} ${-pad} ${w} ${h}`}
            width={w * scale}
            height={h * scale}
            className={`mx-auto block ${decorated ? "arena-seats-tinted" : ""}`}
            style={decorated ? ({ "--seat-color": gradeMapColor(zone.grade) } as React.CSSProperties) : undefined}
            role="group"
            aria-label={`${name} 좌석 배치`}
          >
            {grid.rowLabels.map((row) => (
              <text key={row.label} x={row.x} y={row.y} textAnchor={row.anchor} fontSize={6} fill="var(--secondary)">
                {row.label.replace("열", "")}
              </text>
            ))}
            {grid.seats.map(({ seat: s, x, y }) => {
              const title = titleOf(s);
              if (isDecoy(s)) {
                // 진짜 선택 가능한 좌석과 같은 클래스·이름이라 선택자나 문구로는 구별되지 않는다.
                // 그림 밖(잘리는 자리)에 있고 마우스를 받지 않아서, 사람은 누를 수 없고 스크립트가 직접 보낸 click 이벤트만 닿는다.
                return (
                  <circle
                    key={s.seatId}
                    cx={x}
                    cy={y}
                    r={r}
                    className="arena-seat"
                    style={{ pointerEvents: "none" }}
                    aria-hidden
                    aria-label={decorated ? title : undefined}
                    onClick={onDecoy}
                  >
                    {!decorated && <title>{title}</title>}
                  </circle>
                );
              }
              const chosen = pickedIds.has(s.seatId);
              const look = mode.seatLook(s);
              const note = noteOf(s);
              return (
                <Fragment key={s.seatId}>
                  <circle
                    cx={x}
                    cy={y}
                    r={r}
                    className={chosen ? "arena-seat arena-seat-picked" : look.className}
                    onClick={() => (look.pickable || chosen) && onToggle(s, zone)}
                    aria-label={decorated ? `${title}${note}` : undefined}
                    onMouseEnter={decorated ? (e) => showTip(e, s) : undefined}
                    onMouseLeave={decorated ? () => setTip(null) : undefined}
                  >
                    {!decorated && (
                      <title>
                        {title}
                        {chosen ? "" : look.note}
                      </title>
                    )}
                  </circle>
                  {decorated && chosen && (
                    <path
                      d={`M${x - r * 0.45} ${y + r * 0.02}L${x - r * 0.1} ${y + r * 0.37}L${x + r * 0.5} ${y - r * 0.33}`}
                      className="arena-seat-check"
                      strokeWidth={r * 0.28}
                    />
                  )}
                </Fragment>
              );
            })}
          </svg>
        </div>
      </div>
      {tip && (
        <div
          role="tooltip"
          className="pointer-events-none absolute z-20 -translate-x-1/2 -translate-y-full rounded-lg bg-foreground px-2.5 py-1.5 text-xs whitespace-nowrap text-white shadow-lg"
          style={{ left: tip.x, top: tip.y - 6 }}
        >
          {titleOf(tip.seat)}
          {price && ` · ${price}`}
          {noteOf(tip.seat)}
        </div>
      )}
    </section>
  );
}

// 함정 좌석은 음수 번호로 표시한다. 진짜 판매 좌석 번호(DB IDENTITY)는 항상 양수라 겹치지 않는다.
const isDecoy = (seat: Seat) => seat.seatId < 0;

// 좌석 그리는 순서를 섞고 함정 좌석을 끼워 넣는다. 좌석마다 좌표가 있어서 순서를 바꿔도 화면은 그대로다.
// "n번째 좌석"처럼 DOM 순서에 기대는 매크로는 매번 다른 좌석을 고르게 된다.
function scramble(grid: SeatGrid): SeatGrid {
  if (grid.seats.length === 0) return grid;
  const decoys = Array.from({ length: DECOYS_PER_ZONE }, (_, i) => {
    // 진짜 좌석의 열·높이를 빌려 제목과 위치가 튀지 않게 하고, 가로는 그림 왼쪽 밖에 둬서 잘려 보이지 않는다.
    // 번호는 그 열의 마지막 번호 다음이다. 구역 좌석 수처럼 큰 번호를 붙이면 번호만 보고 걸러낼 수 있다.
    const like = grid.seats[Math.floor(Math.random() * grid.seats.length)];
    const last = Math.max(0, ...grid.seats.filter((p) => p.seat.row === like.seat.row).map((p) => Number(p.seat.number) || 0));
    return {
      seat: { ...like.seat, seatId: -(i + 1), number: String(last + 1 + i), status: "AVAILABLE" as const },
      x: -PITCH * 10,
      y: like.y,
    };
  });
  const seats = [...grid.seats, ...decoys];
  for (let i = seats.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [seats[i], seats[j]] = [seats[j], seats[i]];
  }
  return { ...grid, seats };
}

export function ArenaMapLoading() {
  return <Loading label="지도를 불러오는 중" />;
}
