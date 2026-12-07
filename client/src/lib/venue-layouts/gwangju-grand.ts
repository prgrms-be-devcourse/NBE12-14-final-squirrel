import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 전남광주통합특별시예술의전당 대극장(시드 layout_key = gwangju-grand). 구역 10개, 좌석 1,490석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 가구역", "가", "-10,95 144,95 144,311 -10,311"],
  ["1층 나구역", "나", "158,95 257,95 257,311 158,311"],
  ["1층 다구역", "다", "271,95 370,95 370,293 271,293"],
  ["1층 라구역", "라", "384,95 483,95 483,311 384,311"],
  ["1층 마구역", "마", "497,95 651,95 651,311 497,311"],
  ["2층 바구역", "바", "-5,351 149,351 149,432 -5,432"],
  ["2층 사구역", "사", "163,351 262,351 262,432 163,432"],
  ["2층 아구역", "아", "276,351 364,351 364,432 276,432"],
  ["2층 자구역", "자", "378,351 477,351 477,432 378,432"],
  ["2층 차구역", "차", "491,351 645,351 645,432 491,432"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>([]);

const GROUPS: string[][] = [
  ["1층 가구역", "1층 나구역", "1층 다구역", "1층 라구역", "1층 마구역"],
  ["2층 바구역", "2층 사구역", "2층 아구역", "2층 자구역", "2층 차구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-gwangju-grand.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 가구역": "14-14,13-14,12-14,11-14,10-14,9-14,8-14,7-14,6-14,5-14,4-14,3-14,2-14,1-14x10,11-14",
  "1층 나구역": "1-9x23,1-2",
  "1층 다구역": "1-9x22",
  "1층 라구역": "1-9x23,1-2",
  "1층 마구역": "1-1,1-2,1-3,1-4,1-5,1-6,1-7,1-8,1-9,1-10,1-11,1-12,1-13,1-14x10,1-4",
  "2층 바구역": "1-13,1-14x4,11-14x4",
  "2층 사구역": "1-9x9",
  "2층 아구역": "1-8x9",
  "2층 자구역": "1-9x9",
  "2층 차구역": "2-14,1-14x4,1-4x4",
};

const VIEW_BOX: [number, number, number, number] = [-57, 10, 754, 452];
const CENTER_X = VIEW_BOX[0] + VIEW_BOX[2] / 2;
// 층을 무대 아래로 쌓아 그려서 가로 열 구역의 1열은 모두 윗변이다. 무대 점을 실제 무대(320, 40)에 두면 무대에서 옆으로 먼
// 넓은 구역(좌석 수에 비례한 사각형)은 옆변이 더 가까워 1열이 옆변에 붙는다. 그래서 무대 점을 멀리 위에 둔다.
const STAGE_CENTER: Point = [320, -10000];

const parse = (raw: string): Point[] => raw.split(" ").map((p) => p.split(",").map(Number) as Point);

const zones: Record<string, ZoneShape> = {};
for (const [name, label, raw] of POLYGONS) {
  const vertical = VERTICAL.has(name);
  zones[name] = {
    label,
    points: seatOutline(parse(raw), parseSeatRows(SEAT_ROWS[name]), vertical, CENTER_X, STAGE_CENTER),
    rows: vertical ? "vertical" : "horizontal",
  };
}

const floorLabel = (y: number, label: string): Decoration => ({ x: -51, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(193, "1층"),
  floorLabel(382, "2층"),
];

export const gwangjuGrand: VenueLayout = {
  key: "gwangju-grand",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
