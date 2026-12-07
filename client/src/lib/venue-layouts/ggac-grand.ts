import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 경기아트센터 대극장(시드 layout_key = ggac-grand). 구역 12개, 좌석 1,521석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 A구역", "A", "12,95 133,95 133,302 12,302"],
  ["1층 B구역", "B", "147,95 246,95 246,293 147,293"],
  ["1층 C구역", "C", "260,95 381,95 381,293 260,293"],
  ["1층 D구역", "D", "395,95 494,95 494,293 395,293"],
  ["1층 E구역", "E", "508,95 629,95 629,302 508,302"],
  ["2층 A구역", "A", "23,342 133,342 133,432 23,432"],
  ["2층 B구역", "B", "147,342 246,342 246,459 147,459"],
  ["2층 C구역", "C", "260,342 381,342 381,450 260,450"],
  ["2층 D구역", "D", "395,342 494,342 494,459 395,459"],
  ["2층 E구역", "E", "508,342 618,342 618,432 508,432"],
  ["2층 BOX1구역", "BOX1", "-27,342 9,342 9,432 -27,432"],
  ["2층 BOX2구역", "BOX2", "632,342 668,342 668,432 632,432"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>(["2층 BOX1구역", "2층 BOX2구역"]);

const GROUPS: string[][] = [
  ["1층 A구역", "1층 B구역", "1층 C구역", "1층 D구역", "1층 E구역"],
  ["2층 BOX1구역", "2층 A구역", "2층 B구역", "2층 C구역", "2층 D구역", "2층 E구역", "2층 BOX2구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-ggac-grand.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 A구역": "8-11,7-11,6-11x2,5-11,4-11,3-11,10-11x2,6-11,5-11x2,4-11,3-11,2-11x2,1-11x6,5-11",
  "1층 B구역": "1-9x22",
  "1층 C구역": "1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10,1-11,1-10",
  "1층 D구역": "1-9x22",
  "1층 E구역": "1-4,1-5,1-6x2,1-7,1-8,1-9,1-2x2,1-6,1-7x2,1-8,1-9,1-10x2,1-11x6,1-7",
  "2층 BOX1구역": "1-10",
  "2층 BOX2구역": "1-10",
  "2층 A구역": "4-10,3-10x2,2-10x2,1-10x5",
  "2층 B구역": "1-9x13",
  "2층 C구역": "3-9,2-9,3-8x5,1-11x5",
  "2층 D구역": "1-9x13",
  "2층 E구역": "1-7,1-8x2,1-9x2,1-10x5",
};

const VIEW_BOX: [number, number, number, number] = [-74, 10, 788, 479];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: -68, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(189, "1층"),
  floorLabel(391, "2층"),
];

export const ggacGrand: VenueLayout = {
  key: "ggac-grand",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
