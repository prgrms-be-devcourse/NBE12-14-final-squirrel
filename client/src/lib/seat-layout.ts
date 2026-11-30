import type { Seat } from "@/lib/types";
import type { Point, ZoneShape } from "@/lib/venue-layouts/types";

// 구역 하나의 좌석을 반듯한 격자로 놓는다. 좌표는 그 구역만의 좌표(좌석 간격 = PITCH)다.
// 예전에는 도면의 구역 모양 안에 좌석을 끼워 넣어서, 모양이 작거나 좌석이 많은 구역(315 등)은 좌석이 점처럼 작아졌다.
// 이제 구역마다 따로 그리고 화면 칸에 맞춰 키운다.
// 좌석 번호는 "열 안의 칸 위치"라서(시드 규칙) 짧은 열은 한쪽이 비고, 그 차이가 구역의 모양이 된다.
// 열은 서버가 준 순서(sortOrder)대로 놓고, 번호가 숫자가 아니면 그 열 안의 순서를 칸 위치로 쓴다.

export type PlacedSeat = { seat: Seat; x: number; y: number };
export type RowLabel = { label: string; x: number; y: number; anchor: "middle" | "end" };

export type SeatGrid = {
  seats: PlacedSeat[];
  rowLabels: RowLabel[];
  width: number;
  height: number;
  // 가로 칸 수(열 번호 자리 포함). 화면에서 좌석이 너무 작아지지 않게 최소 너비를 정할 때 쓴다.
  columns: number;
  // 무대가 있는 쪽. 세로 열 구역(좌우 날개)은 지도 가운데 쪽, 나머지는 위쪽이다.
  stage: "up" | "left" | "right";
};

export const PITCH = 10;
// 열 번호를 쓰는 자리
const LABEL = 16;

export function boundsOf(points: Point[]) {
  const xs = points.map((p) => p[0]);
  const ys = points.map((p) => p[1]);
  const x0 = Math.min(...xs);
  const y0 = Math.min(...ys);
  const x1 = Math.max(...xs);
  const y1 = Math.max(...ys);
  return { x0, y0, x1, y1, width: x1 - x0, height: y1 - y0 };
}

// 도형의 넓이 중심. 점의 평균은 한쪽에 점이 몰린 모양(삼각형 구역 등)에서 가장자리로 쏠려서 이름표 자리로 쓰지 않는다.
export function shapeCenter(points: Point[]): Point {
  let area = 0;
  let cx = 0;
  let cy = 0;
  points.forEach(([x0, y0], i) => {
    const [x1, y1] = points[(i + 1) % points.length];
    const cross = x0 * y1 - x1 * y0;
    area += cross;
    cx += (x0 + x1) * cross;
    cy += (y0 + y1) * cross;
  });
  if (Math.abs(area) < 1e-9) {
    return [points.reduce((s, p) => s + p[0], 0) / points.length, points.reduce((s, p) => s + p[1], 0) / points.length];
  }
  return [cx / (3 * area), cy / (3 * area)];
}

export function gridZoneSeats(shape: ZoneShape, seats: Seat[], venueCenterX: number): SeatGrid {
  const vertical = shape.rows === "vertical";
  const { x0, x1 } = boundsOf(shape.points);
  // 세로 열이 있는 날개는 지도 가운데(무대 쪽)에서 가까운 쪽이 A열이다.
  const leftSide = vertical && (x0 + x1) / 2 < venueCenterX;
  const stage = vertical ? (leftSide ? "right" : "left") : "up";
  if (seats.length === 0) return { seats: [], rowLabels: [], width: PITCH, height: PITCH, columns: 1, stage };

  // 열 순서: 각 열의 가장 앞 sortOrder 로 정한다.
  const firstOrder = new Map<string, number>();
  for (const seat of seats) {
    const current = firstOrder.get(seat.row);
    if (current === undefined || seat.sortOrder < current) firstOrder.set(seat.row, seat.sortOrder);
  }
  const rowNames = [...firstOrder.entries()].sort((a, b) => a[1] - b[1]).map(([row]) => row);
  const rowIndex = new Map(rowNames.map((row, index) => [row, index]));

  const fallback = new Map<string, number>();
  const positioned = seats.map((seat) => {
    const parsed = Number(seat.number);
    let position = parsed;
    if (!Number.isInteger(parsed) || parsed < 1) {
      position = (fallback.get(seat.row) ?? 0) + 1;
      fallback.set(seat.row, position);
    }
    return { seat, position, row: rowIndex.get(seat.row) ?? 0 };
  });

  const rowCount = rowNames.length;
  const maxPosition = Math.max(...positioned.map((s) => s.position));

  if (vertical) {
    // 열이 세로로 선다. 열 번호는 맨 위에 둔다.
    const columnX = (row: number) => (leftSide ? rowCount - 1 - row : row) * PITCH + PITCH / 2;
    return {
      seats: positioned.map(({ seat, position, row }) => ({
        seat,
        x: columnX(row),
        y: LABEL + (position - 1) * PITCH + PITCH / 2,
      })),
      rowLabels: rowNames.map((label, row) => ({ label, x: columnX(row), y: LABEL - 5, anchor: "middle" })),
      width: rowCount * PITCH,
      height: LABEL + maxPosition * PITCH,
      columns: rowCount,
      stage,
    };
  }

  // 열이 가로로 눕는다. 열 번호는 왼쪽에 둔다.
  return {
    seats: positioned.map(({ seat, position, row }) => ({
      seat,
      x: LABEL + (position - 1) * PITCH + PITCH / 2,
      y: row * PITCH + PITCH / 2,
    })),
    rowLabels: rowNames.map((label, row) => ({ label, x: LABEL - 4, y: row * PITCH + PITCH / 2 + 3, anchor: "end" })),
    width: LABEL + maxPosition * PITCH,
    height: rowCount * PITCH,
    columns: maxPosition + LABEL / PITCH,
    stage,
  };
}
