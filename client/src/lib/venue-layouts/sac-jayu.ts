import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 예술의전당 자유소극장(시드 layout_key = sac-jayu). 구역 8개, 좌석 237석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 A구역", "A", "209,95 319,95 319,176 209,176"],
  ["1층 B구역", "B", "333,95 432,95 432,176 333,176"],
  ["2층 정면구역", "정면", "227,216 414,216 414,252 227,252"],
  ["2층 좌측구역", "좌측", "177,216 213,216 213,342 177,342"],
  ["2층 우측구역", "우측", "428,216 464,216 464,342 428,342"],
  ["3층 정면구역", "정면", "265,382 375,382 375,418 265,418"],
  ["3층 좌측구역", "좌측", "215,382 251,382 251,472 215,472"],
  ["3층 우측구역", "우측", "389,382 425,382 425,472 389,472"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>(["2층 좌측구역", "2층 우측구역", "3층 좌측구역", "3층 우측구역"]);

const GROUPS: string[][] = [
  ["1층 A구역", "1층 B구역"],
  ["2층 좌측구역", "2층 정면구역", "2층 우측구역"],
  ["3층 좌측구역", "3층 정면구역", "3층 우측구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-sac-jayu.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 A구역": "6-10,1-10x8",
  "1층 B구역": "1-5,1-9x8",
  "2층 좌측구역": "1-14",
  "2층 정면구역": "1-17",
  "2층 우측구역": "1-14",
  "3층 좌측구역": "1-10",
  "3층 정면구역": "1-10",
  "3층 우측구역": "1-10",
};

const VIEW_BOX: [number, number, number, number] = [130, 10, 380, 492];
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

const floorLabel = (y: number, label: string): Decoration => ({ x: 136, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(126, "1층"),
  floorLabel(269, "2층"),
  floorLabel(417, "3층"),
];

export const sacJayu: VenueLayout = {
  key: "sac-jayu",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
