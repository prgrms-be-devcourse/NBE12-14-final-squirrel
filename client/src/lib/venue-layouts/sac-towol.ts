import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 예술의전당 CJ토월극장(시드 layout_key = sac-towol). 구역 10개, 좌석 977석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 O구역", "O", "199,95 441,95 441,131 199,131"],
  ["1층 A구역", "A", "75,145 207,145 207,262 75,262"],
  ["1층 B구역", "B", "221,145 419,145 419,271 221,271"],
  ["1층 C구역", "C", "433,145 565,145 565,262 433,262"],
  ["2층 A구역", "A", "37,311 202,311 202,401 37,401"],
  ["2층 B구역", "B", "216,311 425,311 425,365 216,365"],
  ["2층 C구역", "C", "439,311 604,311 604,401 439,401"],
  ["3층 A구역", "A", "37,441 202,441 202,504 37,504"],
  ["3층 B구역", "B", "216,441 425,441 425,486 216,486"],
  ["3층 C구역", "C", "439,441 604,441 604,504 439,504"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>([]);

const GROUPS: string[][] = [
  ["1층 O구역", "1층 A구역", "1층 B구역", "1층 C구역"],
  ["2층 A구역", "2층 B구역", "2층 C구역"],
  ["3층 A구역", "3층 B구역", "3층 C구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-sac-towol.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 O구역": "2-20,1-22x2",
  "1층 A구역": "4-12,3-12x2,2-12x3,1-12x3,2-12,3-12,5-12,10-12",
  "1층 B구역": "3-15x2,3-16x2,2-16x2,2-17x3,1-17x2,1-18x2,5-14",
  "1층 C구역": "1-9,1-10x2,1-11x2,1-12x3,1-11,1-10,1-9,1-8,1-3",
  "2층 A구역": "14-15x2,13-15,12-15,2-15x2,1-15x2,7-15,12-15",
  "2층 B구역": "2-17,2-18,1-18,1-19,6-13x2",
  "2층 C구역": "1-2x2,1-3,1-4,1-14x2,1-15x2,1-9,1-4",
  "3층 A구역": "14-15,13-15,2-15,1-15,5-15,6-15,12-15",
  "3층 B구역": "2-18,1-18,1-19,4-16,6-14",
  "3층 C구역": "1-2,1-3,1-14,1-15,1-11,1-10,1-4",
};

const VIEW_BOX: [number, number, number, number] = [-10, 10, 660, 524];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: -4, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(173, "1층"),
  floorLabel(346, "2층"),
  floorLabel(463, "3층"),
];

export const sacTowol: VenueLayout = {
  key: "sac-towol",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
