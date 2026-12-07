import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 대구오페라하우스(시드 layout_key = daegu-opera). 구역 23개, 좌석 1,567석.
// 실제로는 층이 겹쳐 있어서 무대 아래로 층을 차례로 내려 그린다. (충무아트센터 도면과 같은 방식)
// POLYGONS 는 구역의 "자리"이고 좌석 수에 비례한 사각형이다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 OP구역", "OP", "155,95 485,95 485,131 155,131"],
  ["1층 A구역", "A", "48,145 180,145 180,334 48,334"],
  ["1층 B구역", "B", "194,145 447,145 447,343 194,343"],
  ["1층 C구역", "C", "461,145 593,145 593,334 461,334"],
  ["1층 BL구역", "BL", "-2,95 34,95 34,230 -2,230"],
  ["1층 BR구역", "BR", "607,95 643,95 643,230 607,230"],
  ["2층 B구역", "B", "37,383 191,383 191,419 37,419"],
  ["2층 C구역", "C", "205,383 436,383 436,428 205,428"],
  ["2층 D구역", "D", "450,383 604,383 604,419 450,419"],
  ["2층 BL구역", "BL", "-13,383 23,383 23,446 -13,446"],
  ["2층 A구역", "A", "-13,454 23,454 23,544 -13,544"],
  ["2층 BR구역", "BR", "618,383 654,383 654,446 618,446"],
  ["2층 E구역", "E", "618,454 654,454 654,544 618,544"],
  ["3층 A구역", "A", "42,584 196,584 196,629 42,629"],
  ["3층 B구역", "B", "210,584 430,584 430,629 210,629"],
  ["3층 C구역", "C", "444,584 598,584 598,629 444,629"],
  ["3층 BL구역", "BL", "-8,584 28,584 28,674 -8,674"],
  ["3층 BR구역", "BR", "612,584 648,584 648,674 612,674"],
  ["4층 A구역", "A", "70,714 213,714 213,777 70,777"],
  ["4층 B구역", "B", "227,714 414,714 414,777 227,777"],
  ["4층 C구역", "C", "428,714 571,714 571,777 428,777"],
  ["4층 BL구역", "BL", "20,714 56,714 56,786 20,786"],
  ["4층 BR구역", "BR", "585,714 621,714 621,786 585,786"],
];

// 벽을 따라 한 줄로 선 박스석·날개석은 열이 세로로 선다.
const VERTICAL = new Set<string>(["1층 BL구역", "1층 BR구역", "2층 BL구역", "2층 A구역", "2층 BR구역", "2층 E구역", "3층 BL구역", "3층 BR구역", "4층 BL구역", "4층 BR구역"]);

const GROUPS: string[][] = [
  ["1층 BL구역", "1층 OP구역", "1층 A구역", "1층 B구역", "1층 C구역", "1층 BR구역"],
  ["2층 BL구역", "2층 A구역", "2층 B구역", "2층 C구역", "2층 D구역", "2층 BR구역", "2층 E구역"],
  ["3층 BL구역", "3층 A구역", "3층 B구역", "3층 C구역", "3층 BR구역"],
  ["4층 BL구역", "4층 A구역", "4층 B구역", "4층 C구역", "4층 BR구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-daegu-opera.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 OP구역": "2-29,2-28,1-30",
  "1층 A구역": "6-12x3,5-12x3,4-12x4,5-12x3,7-12,9-12,12-12,3-12,1-12x2,9-12,11-12",
  "1층 B구역": "4-20,3-20,4-20,3-20,4-20,3-20,4-20,3-20,4-20,3-20,4-20,3-20,4-20,3-20,4-20,4-19,4-20,2-21,2-22,1-22,1-23,10-13",
  "1층 C구역": "1-7x3,1-8x3,1-9x4,1-8x3,1-6,1-4,1-1,1-10,1-12x2,1-4,1-2",
  "1층 BL구역": "1-15",
  "1층 BR구역": "1-15",
  "2층 BL구역": "1-7",
  "2층 A구역": "1-10x2",
  "2층 B구역": "4-14,3-14,2-14,1-14",
  "2층 C구역": "2-19,2-20,1-20,1-21,5-17",
  "2층 D구역": "1-11,1-12,1-13,1-14",
  "2층 E구역": "1-10x2",
  "2층 BR구역": "1-7",
  "3층 BL구역": "1-10",
  "3층 A구역": "3-14,2-14,1-14x2,12-14",
  "3층 B구역": "2-18,2-19,1-19,1-20,8-13",
  "3층 C구역": "1-12,1-13,1-14x2,1-3",
  "3층 BR구역": "1-10",
  "4층 BL구역": "1-8",
  "4층 A구역": "3-13,2-13x2,1-13x2,2-13,4-13",
  "4층 B구역": "1-16,1-17x5,2-16",
  "4층 C구역": "1-11,1-12x2,1-13x2,1-12,1-10",
  "4층 BR구역": "1-8",
};

const VIEW_BOX: [number, number, number, number] = [-60, 10, 760, 806];
const CENTER_X = VIEW_BOX[0] + VIEW_BOX[2] / 2;
const STAGE_CENTER: Point = [320, 40];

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

const floorLabel = (y: number, label: string): Decoration => ({ x: -54, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 40, rx: 6, label: "STAGE" },
  floorLabel(209, "1층"),
  floorLabel(454, "2층"),
  floorLabel(619, "3층"),
  floorLabel(740, "4층"),
];

export const daeguOpera: VenueLayout = {
  key: "daegu-opera",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
