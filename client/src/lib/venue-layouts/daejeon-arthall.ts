import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 대전예술의전당 아트홀(시드 layout_key = daejeon-arthall). 구역 19개, 좌석 1,546석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 O구역", "O", "183,95 458,95 458,140 183,140"],
  ["1층 A구역", "A", "70,154 235,154 235,217 70,217"],
  ["1층 B구역", "B", "249,154 392,154 392,217 249,217"],
  ["1층 C구역", "C", "406,154 571,154 571,217 406,217"],
  ["1층 D구역", "D", "-43,231 78,231 78,321 -43,321"],
  ["1층 E구역", "E", "92,231 235,231 235,321 92,321"],
  ["1층 F구역", "F", "249,231 392,231 392,330 249,330"],
  ["1층 G구역", "G", "406,231 549,231 549,321 406,321"],
  ["1층 H구역", "H", "563,231 684,231 684,321 563,321"],
  ["2층 A구역", "A", "-10,370 111,370 111,406 -10,406"],
  ["2층 B구역", "B", "125,370 235,370 235,406 125,406"],
  ["2층 C구역", "C", "249,370 392,370 392,415 249,415"],
  ["2층 D구역", "D", "406,370 516,370 516,406 406,406"],
  ["2층 E구역", "E", "530,370 651,370 651,406 530,406"],
  ["3층 A구역", "A", "-10,455 111,455 111,500 -10,500"],
  ["3층 B구역", "B", "125,455 235,455 235,500 125,500"],
  ["3층 C구역", "C", "249,455 392,455 392,509 249,509"],
  ["3층 D구역", "D", "406,455 516,455 516,500 406,500"],
  ["3층 E구역", "E", "530,455 651,455 651,500 530,500"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>([]);

const GROUPS: string[][] = [
  ["1층 O구역", "1층 A구역", "1층 B구역", "1층 C구역", "1층 D구역", "1층 E구역", "1층 F구역", "1층 G구역", "1층 H구역"],
  ["2층 A구역", "2층 B구역", "2층 C구역", "2층 D구역", "2층 E구역"],
  ["3층 A구역", "3층 B구역", "3층 C구역", "3층 D구역", "3층 E구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-daejeon-arthall.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 O구역": "1-25x5",
  "1층 A구역": "2-15x2,1-15x5",
  "1층 B구역": "1-13x7",
  "1층 C구역": "1-14x2,1-15x5",
  "1층 D구역": "1-11x10",
  "1층 E구역": "2-13x3,1-13x7",
  "1층 F구역": "1-13x11",
  "1층 G구역": "1-12x3,1-13x7",
  "1층 H구역": "1-11x10",
  "2층 A구역": "1-11x4",
  "2층 B구역": "2-10x2,1-10x2",
  "2층 C구역": "1-13x5",
  "2층 D구역": "1-9x2,1-10x2",
  "2층 E구역": "1-11x4",
  "3층 A구역": "2-11x3,1-11x2",
  "3층 B구역": "2-10x2,1-10x3",
  "3층 C구역": "1-13x6",
  "3층 D구역": "1-9x2,1-10x3",
  "3층 E구역": "1-10x3,1-11x2",
};

const VIEW_BOX: [number, number, number, number] = [-90, 10, 820, 529];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: -84, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(203, "1층"),
  floorLabel(383, "2층"),
  floorLabel(472, "3층"),
];

export const daejeonArthall: VenueLayout = {
  key: "daejeon-arthall",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
