import type { Point } from "@/lib/venue-layouts/types";

// 구역 지도의 모양을 좌석 배치(시드의 열별 좌석 칸)로 만든다.
// 지도의 구역 자리(area)는 사진을 보고 옮긴 근사값이라, 그대로 그리면 좌석 화면(실제 좌석 배치)과 모양이 달랐다.
// (예: 315·215 는 지도에서 사각형인데 좌석은 삼각형, 플로어 A 는 뒤쪽이 넓은데 좌석은 뒤쪽이 좁다)
// 그래서 좌석 배치의 윤곽을 좌석 화면과 같은 방향으로 만든 뒤, 지도의 구역 자리 안에 맞춰 넣는다.
//  - 1열(무대에 가까운 쪽)은 구역 자리에서 무대(세로 열 구역은 지도 가운데)에 가장 가까운 변에 붙는다.
//  - 비스듬한 구역은 네 꼭짓점에 맞춰 늘려서(쌍선형) 자리를 벗어나거나 옆 구역과 겹치지 않게 한다.
// 비율까지 같지는 않다. 구역 자리의 가로세로 비율은 도면을 따르고, 좌석 화면은 좌석을 반듯하게 그린다.

export type SeatRow = { from: number; to: number };

// "1-18x7,1-14x5" → 1~18번 열 7개, 1~14번 열 5개
export function parseSeatRows(spec: string): SeatRow[] {
  return spec.split(",").flatMap((part) => {
    const [range, count] = part.split("x");
    const [from, to] = range.split("-").map(Number);
    return Array.from({ length: count ? Number(count) : 1 }, () => ({ from, to }));
  });
}

type Corners = { tl: Point; tr: Point; br: Point; bl: Point };

const distance = (a: Point, b: Point) => Math.hypot(a[0] - b[0], a[1] - b[1]);
const midpoint = (a: Point, b: Point): Point => [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];

// 거의 같은 자리의 점(손으로 옮기며 생긴 1~2 차이)은 하나로 본다.
function dedupe(points: Point[]): Point[] {
  return points.filter((p, i) => points.findIndex((q) => distance(p, q) < 4) === i);
}

function boundsCorners(points: Point[]): Corners {
  const xs = points.map((p) => p[0]);
  const ys = points.map((p) => p[1]);
  const [x0, x1, y0, y1] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
  return { tl: [x0, y0], tr: [x1, y0], br: [x1, y1], bl: [x0, y1] };
}

// 좌석 윤곽의 네 모서리(1열 1번 쪽이 tl)를 구역 자리의 어느 꼭짓점에 붙일지 정한다.
// 꼭짓점이 넷이 아니면(ㄱ자 플로어, 삼각형 모서리 구역) 구역 자리를 감싸는 사각형을 쓴다.
function cornersOf(area: Point[], vertical: boolean, leftSide: boolean, venueCenterX: number, stage: Point): Corners {
  const p = dedupe(area);
  if (p.length !== 4) return boundsCorners(p);
  const at = (i: number) => p[(i + 4) % 4];
  // 앞쪽 변: 가로 열 구역은 무대에 가장 가까운 변, 세로 열 구역은 지도 가운데 선에 가장 가까운 변
  let front = 0;
  let best = Infinity;
  for (let i = 0; i < 4; i++) {
    const m = midpoint(at(i), at(i + 1));
    const score = vertical ? Math.abs(m[0] - venueCenterX) : distance(m, stage);
    if (score < best) {
      best = score;
      front = i;
    }
  }
  const a = front;
  const b = front + 1;
  // 앞쪽 변의 한 끝(k)에서, 앞쪽 변이 아닌 쪽(other 의 반대쪽)으로 이어진 꼭짓점
  const norm = (i: number) => ((i % 4) + 4) % 4;
  const away = (k: number, other: number) => at(norm(k + 1) === norm(other) ? k - 1 : k + 1);
  if (!vertical) {
    const [tl, tr] = at(a)[0] <= at(b)[0] ? [a, b] : [b, a];
    return { tl: at(tl), tr: at(tr), br: away(tr, tl), bl: away(tl, tr) };
  }
  const [top, bottom] = at(a)[1] <= at(b)[1] ? [a, b] : [b, a];
  // 세로 열 구역은 1열이 앞쪽 변을 따라 선다. 왼쪽 날개는 1열이 오른쪽, 오른쪽 날개는 왼쪽이다.
  return leftSide
    ? { tr: at(top), br: at(bottom), tl: away(top, bottom), bl: away(bottom, top) }
    : { tl: at(top), bl: at(bottom), tr: away(top, bottom), br: away(bottom, top) };
}

// 단위 사각형의 (u, v)를 네 꼭짓점 사이로 옮긴다.
function bilinear({ tl, tr, br, bl }: Corners, u: number, v: number): Point {
  const x = (1 - u) * (1 - v) * tl[0] + u * (1 - v) * tr[0] + u * v * br[0] + (1 - u) * v * bl[0];
  const y = (1 - u) * (1 - v) * tl[1] + u * (1 - v) * tr[1] + u * v * br[1] + (1 - u) * v * bl[1];
  return [Math.round(x * 10) / 10, Math.round(y * 10) / 10];
}

// 좌석 배치의 윤곽(단위 사각형 안). 방향은 좌석 화면(gridZoneSeats)과 같다.
//  - 가로 열: 열이 위에서 아래로(1열이 위), 번호가 왼쪽에서 오른쪽
//  - 세로 열: 열이 왼쪽에서 오른쪽(왼쪽 날개는 반대로), 번호가 위에서 아래
// 한 열의 좌석은 한 덩어리(from~to)라서 열마다 양 끝을 이으면 윤곽이 된다.
// 지도 크기에서는 열마다 계단을 그리면 톱니처럼 보여서, 열의 가운데에서 끝을 이어 비스듬한 선으로 그린다.
// (첫 열과 마지막 열은 바깥 변까지 그대로 늘인다. 모든 열 길이가 같으면 사각형이다)
// 반 칸씩 엇갈린 객석은 열 길이가 한 칸씩 번갈아(17·18·17·18) 들어서 그대로 이으면 가장자리가 톱니가 된다.
// 양옆 열이 같고 가운데 열만 한 칸 다르면 둘 중 바깥쪽(넓은 쪽)으로 맞춘다. (윤곽만 바꾸고 좌석은 그대로다)
function evenOut(rows: SeatRow[]): SeatRow[] {
  const flat = (side: "from" | "to", outer: (a: number, b: number) => number) =>
    rows.map((r, i) => {
      const [prev, next] = [rows[i - 1]?.[side], rows[i + 1]?.[side]];
      return prev !== undefined && prev === next && Math.abs(r[side] - prev) === 1 ? outer(r[side], prev) : r[side];
    });
  const [from, to] = [flat("from", Math.min), flat("to", Math.max)];
  return rows.map((_, i) => ({ from: from[i], to: to[i] }));
}

function unitOutline(seatRows: SeatRow[], vertical: boolean, leftSide: boolean): Point[] {
  const rows = evenOut(seatRows);
  const count = rows.length;
  const max = Math.max(...rows.map((r) => r.to));
  const start = (r: SeatRow) => (r.from - 1) / max;
  const end = (r: SeatRow) => r.to / max;
  // 열 순서대로 (열 위치, 시작, 끝). 세로 열 왼쪽 날개는 1열이 오른쪽이다.
  const lines = rows
    .map((r, i) => ({ at: ((leftSide ? count - 1 - i : i) + 0.5) / count, from: start(r), to: end(r) }))
    .sort((a, b) => a.at - b.at);
  const first = lines[0];
  const last = lines[lines.length - 1];
  const along = (side: "from" | "to") => [
    { at: 0, value: first[side] },
    ...lines.map((l) => ({ at: l.at, value: l[side] })),
    { at: 1, value: last[side] },
  ];
  // 가로 열: at 이 세로(v), value 가 가로(u). 세로 열: at 이 가로(u), value 가 세로(v).
  const point = (at: number, value: number): Point => (vertical ? [at, value] : [value, at]);
  const near = along("from").map(({ at, value }) => point(at, value));
  const far = along("to").map(({ at, value }) => point(at, value)).reverse();
  return [...near, ...far];
}

// 윤곽을 매끄럽게 한다. 열마다 좌석이 1~2칸씩 들쭉날쭉 줄어드는 구역(105·205 등)은 그대로 이으면 변이 물결처럼 보인다.
// 단위 사각형 기준 SMOOTH 보다 작게 벗어나는 점은 빼고(더글러스-포커), 그보다 큰 꺾임(C·D 의 앞쪽 계단 등)은 남긴다.
const SMOOTH = 0.03;

// 열린 선에서 남길 점(양 끝 포함)의 위치
function keptOnLine(line: Point[]): Set<number> {
  const kept = new Set([0, line.length - 1]);
  const reduce = (from: number, to: number) => {
    const [ax, ay] = line[from];
    const [bx, by] = line[to];
    const length = Math.hypot(bx - ax, by - ay) || 1;
    let farthest = -1;
    let gap = 0;
    for (let i = from + 1; i < to; i++) {
      const d = Math.abs((bx - ax) * (ay - line[i][1]) - (ax - line[i][0]) * (by - ay)) / length;
      if (d > gap) {
        gap = d;
        farthest = i;
      }
    }
    if (farthest >= 0 && gap > SMOOTH) {
      kept.add(farthest);
      reduce(from, farthest);
      reduce(farthest, to);
    }
  };
  reduce(0, line.length - 1);
  return kept;
}

// 닫힌 도형은 첫 점과 그 점에서 가장 먼 점에서 둘로 잘라 각각 줄인다.
function simplify(points: Point[]): Point[] {
  const gapTo = (i: number) => Math.hypot(points[i][0] - points[0][0], points[i][1] - points[0][1]);
  const far = points.reduce((best, _, i) => (gapTo(i) > gapTo(best) ? i : best), 0);
  const first = keptOnLine(points.slice(0, far + 1));
  const second = keptOnLine([...points.slice(far), points[0]]);
  return points.filter((_, i) => first.has(i) || (i >= far && second.has(i - far)));
}

export function seatOutline(
  area: Point[],
  rows: SeatRow[],
  vertical: boolean,
  venueCenterX: number,
  stage: Point,
): Point[] {
  const xs = area.map((p) => p[0]);
  const leftSide = vertical && (Math.min(...xs) + Math.max(...xs)) / 2 < venueCenterX;
  const corners = cornersOf(area, vertical, leftSide, venueCenterX, stage);
  return simplify(unitOutline(rows, vertical, leftSide)).map(([u, v]) => bilinear(corners, u, v));
}
