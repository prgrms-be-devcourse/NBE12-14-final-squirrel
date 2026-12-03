import { parseSeatRows, seatOutline } from "@/lib/venue-layouts/seat-outline";
import type { Decoration, Point, VenueLayout, ZoneShape } from "@/lib/venue-layouts/types";

// 충무아트센터 대극장(시드 V28, layout_key = chungmu-grand). 구역 13개.
// 실제로는 1·2·3층이 겹쳐 있어서 한 장에 그대로 그릴 수 없다. 무대 아래로 1층, 2층, 3층을 차례로 내려 그린다.
// 아래 POLYGONS 는 구역의 "자리"다. 좌표계는 viewBox 와 같다. 모양은 이 자리 안에 좌석 배치(SEAT_ROWS)를 맞춰 넣어서 만든다. (seat-outline.ts)

const POLYGONS: [name: string, label: string, points: string][] = [
  ["1층 A구역", "A", "110,100 200,100 200,290 110,290"],
  ["1층 B구역", "B", "215,100 425,100 425,290 215,290"],
  ["1층 C구역", "C", "440,100 530,100 530,290 440,290"],
  ["2층 A구역", "A", "110,340 200,340 200,420 110,420"],
  ["2층 B구역", "B", "215,340 425,340 425,460 215,460"],
  ["2층 C구역", "C", "440,340 530,340 530,420 440,420"],
  ["2층 좌측 S구역", "S", "60,340 85,340 85,420 60,420"],
  ["2층 우측 S구역", "S", "555,340 580,340 580,420 555,420"],
  ["3층 A구역", "A", "110,510 200,510 200,610 110,610"],
  ["3층 B구역", "B", "215,510 425,510 425,610 215,610"],
  ["3층 C구역", "C", "440,510 530,510 530,610 440,610"],
  ["3층 좌측 S구역", "S", "60,510 85,510 85,590 60,590"],
  ["3층 우측 S구역", "S", "555,510 580,510 580,590 555,590"],
];

// S석은 무대 옆 벽을 따라 한 줄로 선 박스석이라 열이 세로로 선다.
const VERTICAL = new Set(["2층 좌측 S구역", "2층 우측 S구역", "3층 좌측 S구역", "3층 우측 S구역"]);

const GROUPS: string[][] = [
  ["1층 A구역", "1층 B구역", "1층 C구역"],
  ["2층 좌측 S구역", "2층 A구역", "2층 B구역", "2층 C구역", "2층 우측 S구역"],
  ["3층 좌측 S구역", "3층 A구역", "3층 B구역", "3층 C구역", "3층 우측 S구역"],
];

// 구역별 열의 좌석 칸(from-to, x 는 같은 열이 이어지는 수). 시드(doc/venue-seed-chungmu-grand.json)의 rows 를 줄인 것이다.
// 시드의 좌석 배치를 바꾸면 여기도 같이 고친다. 좌석 화면은 서버의 좌석으로 그리므로, 여기가 틀리면 지도와 좌석 화면의 모양이 달라진다.
const SEAT_ROWS: Record<string, string> = {
  "1층 A구역": "3-9x3,2-9,1-9x16",
  "1층 B구역": "1-17x20",
  "1층 C구역": "1-7x3,1-8,1-9x16",
  "2층 A구역": "1-9x7",
  "2층 B구역": "1-17x7,4-14x3,6-12",
  "2층 C구역": "1-9x7",
  "2층 좌측 S구역": "1-6",
  "2층 우측 S구역": "1-6",
  "3층 A구역": "1-9x8",
  "3층 B구역": "1-17x8",
  "3층 C구역": "1-9x8",
  "3층 좌측 S구역": "1-6",
  "3층 우측 S구역": "1-6",
};

const VIEW_BOX: [number, number, number, number] = [20, 10, 600, 620];
const CENTER_X = VIEW_BOX[0] + VIEW_BOX[2] / 2;
const STAGE_CENTER: Point = [220 + 200 / 2, 20 + 50 / 2];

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

// 층 이름표. 층이 위아래로 떨어져 있어서 어느 층인지 왼쪽에 적는다.
const floorLabel = (y: number, label: string): Decoration => ({ x: 24, y, width: 30, height: 20, rx: 4, label });

const decorations: Decoration[] = [
  { x: 220, y: 20, width: 200, height: 50, rx: 6, label: "STAGE" },
  floorLabel(185, "1층"),
  floorLabel(370, "2층"),
  floorLabel(540, "3층"),
];

export const chungmuGrand: VenueLayout = {
  key: "chungmu-grand",
  viewBox: VIEW_BOX,
  decorations,
  zones,
  groups: GROUPS,
};
