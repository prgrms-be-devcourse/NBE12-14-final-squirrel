import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 예술의전당 IBK기업은행챔버홀(시드 layout_key = sac-ibk). 구역 7개, 좌석 594석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 A구역", "A", "152,95 218,95 218,239 152,239"],
  ["1층 B구역", "B", "232,95 408,95 408,248 232,248"],
  ["1층 C구역", "C", "422,95 488,95 488,239 422,239"],
  ["2층 좌측 BOX", "BOX", "102,95 138,95 138,185 102,185"],
  ["2층 우측 BOX", "BOX", "502,95 538,95 538,185 502,185"],
  ["2층 A구역", "A", "159,288 313,288 313,342 159,342"],
  ["2층 B구역", "B", "327,288 481,288 481,342 327,342"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>(["2층 좌측 BOX", "2층 우측 BOX"]);

const GROUPS: string[][] = [
  ["2층 좌측 BOX", "1층 A구역", "1층 B구역", "1층 C구역", "2층 우측 BOX"],
  ["2층 A구역", "2층 B구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-sac-ibk.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 A구역": "5-6,4-6,2-6,1-6x13",
  "1층 B구역": "1-16x17",
  "1층 C구역": "1-2,1-3,1-5,1-6x13",
  "2층 좌측 BOX": "1-10",
  "2층 우측 BOX": "1-10",
  "2층 A구역": "1-13x3,1-14,1-5x2",
  "2층 B구역": "1-13x3,1-14,10-14x2",
};

const VIEW_BOX: [number, number, number, number] = [56, 10, 528, 362];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: 62, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(162, "1층"),
  floorLabel(305, "2층"),
];

export const sacIbk: VenueLayout = {
  key: "sac-ibk",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
