import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 인천문화예술회관 대공연장(시드 layout_key = incheon-grand). 구역 8개, 좌석 1,312석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 좌측구역", "좌측", "53,95 218,95 218,284 53,284"],
  ["1층 중앙구역", "중앙", "232,95 408,95 408,266 232,266"],
  ["1층 우측구역", "우측", "422,95 587,95 587,284 422,284"],
  ["2층 좌측구역", "좌측", "17,324 127,324 127,432 17,432"],
  ["2층 중앙좌측구역", "중앙좌측", "141,324 251,324 251,414 141,414"],
  ["2층 중앙구역", "중앙", "265,324 375,324 375,414 265,414"],
  ["2층 중앙우측구역", "중앙우측", "389,324 499,324 499,414 389,414"],
  ["2층 우측구역", "우측", "513,324 623,324 623,432 513,432"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>([]);

const GROUPS: string[][] = [
  ["1층 좌측구역", "1층 중앙구역", "1층 우측구역"],
  ["2층 좌측구역", "2층 중앙좌측구역", "2층 중앙구역", "2층 중앙우측구역", "2층 우측구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-incheon-grand.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 좌측구역": "5-15,4-15,3-15,2-15,3-15x4,2-15x6,1-15x6,5-15",
  "1층 중앙구역": "1-16x19",
  "1층 우측구역": "1-11,1-12,1-13,1-14,1-13x4,1-14x6,1-15x6,1-11",
  "2층 좌측구역": "7-10,6-10,1-10x5,2-10,3-10,5-10,6-10,7-10",
  "2층 중앙좌측구역": "1-10x2,1-4x4,1-10x4",
  "2층 중앙구역": "1-10x10",
  "2층 중앙우측구역": "1-10x2,7-10x4,1-10x4",
  "2층 우측구역": "1-4,1-5,1-10x5,1-9,1-8,1-6,1-5,1-4",
};

const VIEW_BOX: [number, number, number, number] = [-29, 10, 698, 452];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: -23, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(180, "1층"),
  floorLabel(368, "2층"),
];

export const incheonGrand: VenueLayout = {
  key: "incheon-grand",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
