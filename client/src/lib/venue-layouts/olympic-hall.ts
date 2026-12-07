import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 올림픽홀(시드 layout_key = olympic-hall). 구역 20개, 좌석 2,238석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["F1구역", "F1", "130,95 196,95 196,194 130,194"],
  ["F2구역", "F2", "210,95 430,95 430,194 210,194"],
  ["F3구역", "F3", "444,95 510,95 510,194 444,194"],
  ["C1구역", "C1", "31,208 207,208 207,316 31,316"],
  ["C2구역", "C2", "221,208 419,208 419,307 221,307"],
  ["C3구역", "C3", "433,208 609,208 609,316 433,316"],
  ["G구역", "G", "-37,95 17,95 17,203 -37,203"],
  ["B1구역", "B1", "-82,211 17,211 17,301 -82,301"],
  ["B2구역", "B2", "-82,309 17,309 17,399 -82,399"],
  ["A1구역", "A1", "-177,95 -96,95 -96,203 -177,203"],
  ["A2구역", "A2", "-186,211 -96,211 -96,319 -186,319"],
  ["A3구역", "A3", "-186,327 -96,327 -96,435 -186,435"],
  ["A4구역", "A4", "-186,443 -96,443 -96,551 -186,551"],
  ["H구역", "H", "623,95 677,95 677,203 623,203"],
  ["D1구역", "D1", "623,211 722,211 722,301 623,301"],
  ["D2구역", "D2", "623,309 722,309 722,399 623,399"],
  ["E1구역", "E1", "736,95 817,95 817,203 736,203"],
  ["E2구역", "E2", "736,211 826,211 826,319 736,319"],
  ["E3구역", "E3", "736,327 826,327 826,435 736,435"],
  ["E4구역", "E4", "736,443 826,443 826,551 736,551"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>(["G구역", "B1구역", "B2구역", "A1구역", "A2구역", "A3구역", "A4구역", "H구역", "D1구역", "D2구역", "E1구역", "E2구역", "E3구역", "E4구역"]);

const GROUPS: string[][] = [
  ["G구역", "B1구역", "B2구역", "A1구역", "A2구역", "A3구역", "A4구역", "F1구역", "F2구역", "F3구역", "C1구역", "C2구역", "C3구역", "H구역", "D1구역", "D2구역", "E1구역", "E2구역", "E3구역", "E4구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-olympic-hall.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "A1구역": "1-12x8,1-6",
  "A2구역": "1-12x10",
  "A3구역": "1-12x10",
  "A4구역": "1-12x7,1-10,1-8,1-6",
  "E1구역": "1-12x8,1-6",
  "E2구역": "1-12x10",
  "E3구역": "1-12x10",
  "E4구역": "1-12x7,1-10,1-8,1-6",
  "G구역": "1-1,1-2,1-3,1-4,1-8,1-12",
  "H구역": "1-1,1-2,1-3,1-4,1-8,1-12",
  "B1구역": "1-10x11",
  "B2구역": "1-10x11",
  "D1구역": "1-10x11",
  "D2구역": "1-10x11",
  "F1구역": "1-6x11",
  "F2구역": "1-20x11",
  "F3구역": "1-6x11",
  "C1구역": "9-16x5,3-16x2,2-16,1-16x3,4-16",
  "C2구역": "1-18x11",
  "C3구역": "1-8x5,1-14x2,1-15,1-16x3,1-13",
};

const VIEW_BOX: [number, number, number, number] = [-232, 10, 1104, 571];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: -226, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(313, "1층"),
];

export const olympicHall: VenueLayout = {
  key: "olympic-hall",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
