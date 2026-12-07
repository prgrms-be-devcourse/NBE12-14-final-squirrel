import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 드림씨어터(시드 layout_key = busan-dream). 구역 9개, 좌석 1,688석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 좌측구역", "좌측", "37,95 169,95 169,311 37,311"],
  ["1층 중앙구역", "중앙", "183,95 458,95 458,320 183,320"],
  ["1층 우측구역", "우측", "472,95 604,95 604,311 472,311"],
  ["2층 좌측구역", "좌측", "26,360 169,360 169,441 26,441"],
  ["2층 중앙구역", "중앙", "183,360 447,360 447,441 183,441"],
  ["2층 우측구역", "우측", "461,360 615,360 615,441 461,441"],
  ["3층 좌측구역", "좌측", "42,481 174,481 174,535 42,535"],
  ["3층 중앙구역", "중앙", "188,481 452,481 452,535 188,535"],
  ["3층 우측구역", "우측", "466,481 598,481 598,535 466,535"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>([]);

const GROUPS: string[][] = [
  ["1층 좌측구역", "1층 중앙구역", "1층 우측구역"],
  ["2층 좌측구역", "2층 중앙구역", "2층 우측구역"],
  ["3층 좌측구역", "3층 중앙구역", "3층 우측구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-busan-dream.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 좌측구역": "11-12,10-12,9-12,8-12x2,7-12x2,6-12,5-12x2,4-12,3-12x2,2-12,1-12x10",
  "1층 중앙구역": "1-24,1-25,1-24,1-25,1-24,1-25,1-24,1-25,1-24,1-25,1-24,5-21,1-24,1-25,1-24,1-25,1-24,1-25,1-24,1-25,1-24,1-25,1-24,1-25,1-8",
  "1층 우측구역": "1-2,1-3,1-4,1-5x2,1-6x2,1-7,1-8x2,1-9,1-10x2,1-11,1-12x10",
  "2층 좌측구역": "1-12x5,2-12x2,7-13,1-13",
  "2층 중앙구역": "1-24x6,1-12,7-21,6-22",
  "2층 우측구역": "1-12x5,1-11x2,2-8,2-14",
  "3층 좌측구역": "1-12x4,2-12x2",
  "3층 중앙구역": "1-24,1-23,1-24,1-23,1-24,1-22",
  "3층 우측구역": "1-12x4,1-11x2",
};

const VIEW_BOX: [number, number, number, number] = [-21, 10, 682, 555];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: -15, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(198, "1층"),
  floorLabel(391, "2층"),
  floorLabel(498, "3층"),
];

export const busanDream: VenueLayout = {
  key: "busan-dream",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
