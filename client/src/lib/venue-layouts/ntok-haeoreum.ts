import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 국립극장 해오름극장(시드 layout_key = ntok-haeoreum). 구역 18개, 좌석 1,211석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 OP구역", "OP", "161,95 480,95 480,131 161,131"],
  ["1층 A구역", "A", "108,145 196,145 196,325 108,325"],
  ["1층 B구역", "B", "210,145 430,145 430,316 210,316"],
  ["1층 C구역", "C", "444,145 532,145 532,325 444,325"],
  ["1층 BOX1구역", "BOX1", "58,95 94,95 94,185 58,185"],
  ["1층 BOX2구역", "BOX2", "58,193 94,193 94,355 58,355"],
  ["1층 BOX3구역", "BOX3", "546,95 582,95 582,185 546,185"],
  ["1층 BOX4구역", "BOX4", "546,193 582,193 582,355 546,355"],
  ["2층 A구역", "A", "48,395 180,395 180,449 48,449"],
  ["2층 B구역", "B", "194,395 447,395 447,449 194,449"],
  ["2층 C구역", "C", "461,395 593,395 593,449 461,449"],
  ["2층 BOX1구역", "BOX1", "-2,395 34,395 34,467 -2,467"],
  ["2층 BOX2구역", "BOX2", "607,395 643,395 643,467 607,467"],
  ["3층 A구역", "A", "42,507 174,507 174,552 42,552"],
  ["3층 B구역", "B", "188,507 452,507 452,552 188,552"],
  ["3층 C구역", "C", "466,507 598,507 598,552 466,552"],
  ["3층 BOX1구역", "BOX1", "-8,507 28,507 28,579 -8,579"],
  ["3층 BOX2구역", "BOX2", "612,507 648,507 648,579 612,579"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>(["1층 BOX1구역", "1층 BOX2구역", "1층 BOX3구역", "1층 BOX4구역", "2층 BOX1구역", "2층 BOX2구역", "3층 BOX1구역", "3층 BOX2구역"]);

const GROUPS: string[][] = [
  ["1층 BOX1구역", "1층 BOX2구역", "1층 OP구역", "1층 A구역", "1층 B구역", "1층 C구역", "1층 BOX3구역", "1층 BOX4구역"],
  ["2층 BOX1구역", "2층 A구역", "2층 B구역", "2층 C구역", "2층 BOX2구역"],
  ["3층 BOX1구역", "3층 A구역", "3층 B구역", "3층 C구역", "3층 BOX2구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-ntok-haeoreum.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 OP구역": "5-24,2-28,1-29",
  "1층 A구역": "4-8x2,3-8x4,2-8x6,1-8x5,2-8x2,5-8",
  "1층 B구역": "2-18,2-19,2-18,2-19,2-18,2-19,2-18,2-19,2-18,2-19,2-18,2-19,2-18,1-19x3,1-20,1-19,1-20",
  "1층 C구역": "1-5x2,1-6x5,1-7x5,1-8x5,1-7x2,1-2",
  "1층 BOX1구역": "1-10",
  "1층 BOX2구역": "1-18",
  "1층 BOX3구역": "1-10",
  "1층 BOX4구역": "1-18",
  "2층 A구역": "1-12,5-12x4,6-12",
  "2층 B구역": "1-23,2-22x5",
  "2층 C구역": "1-12,1-8x4,1-7",
  "2층 BOX1구역": "1-8",
  "2층 BOX2구역": "1-8",
  "3층 A구역": "1-12,2-12,4-12x2,6-12",
  "3층 B구역": "1-24x2,2-22,2-23x2",
  "3층 C구역": "1-12,1-11,1-9x2,1-7",
  "3층 BOX1구역": "1-8",
  "3층 BOX2구역": "1-8",
};

const VIEW_BOX: [number, number, number, number] = [-54, 10, 748, 599];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: -48, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(215, "1층"),
  floorLabel(421, "2층"),
  floorLabel(533, "3층"),
];

export const ntokHaeoreum: VenueLayout = {
  key: "ntok-haeoreum",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
