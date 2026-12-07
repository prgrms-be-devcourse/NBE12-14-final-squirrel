"use client";

import { useId } from "react";

// 서비스 로고: 양옆이 파인 티켓 위에 반짝이 + tickting. 메인 장르 아이콘과 같은 그림 말투로 맞춘다.
// 헤더와 푸터가 한 화면에 같이 나와서 그라데이션·마스크 id 는 useId 로 겹치지 않게 만든다.
// 판매자 센터는 파란 테마라 티켓도 그 색에 맞춘다. (globals.css 의 [data-shell="seller"] 강조색)
const TICKET = { brand: ["#ff8a6b", "#d23a1f"], seller: ["#7aa6f5", "#2a63c8"] } as const;

export function Logo({
  size = "md",
  ting = "text-accent",
  tone = "brand",
}: {
  size?: "md" | "sm";
  ting?: string;
  tone?: keyof typeof TICKET;
}) {
  const id = useId();
  const [from, to] = TICKET[tone];
  const md = size === "md";
  return (
    <span className="flex shrink-0 items-center gap-2">
      <svg viewBox="0 0 32 32" className={md ? "size-8" : "size-6"} aria-hidden>
        <defs>
          <linearGradient id={`${id}g`} x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stopColor={from} />
            <stop offset="1" stopColor={to} />
          </linearGradient>
          <mask id={`${id}m`}>
            <rect width="32" height="32" fill="#fff" />
            <circle cx="2" cy="16" r="3.6" fill="#000" />
            <circle cx="30" cy="16" r="3.6" fill="#000" />
          </mask>
        </defs>
        <g transform="rotate(-10 16 16)">
          <rect x="2" y="6" width="28" height="20" rx="5" fill={`url(#${id}g)`} mask={`url(#${id}m)`} />
          <path d="M22 9.5v13" stroke="#fff" strokeOpacity=".55" strokeWidth="1.4" strokeDasharray="1.8 1.8" />
          <path d="M13 10q0 6 6 6-6 0-6 6 0-6-6-6 6 0 6-6z" fill="#fff" />
        </g>
      </svg>
      <span className={`${md ? "text-[26px]" : "text-xl"} leading-none font-bold tracking-[-0.035em]`}>
        tick<span className={ting}>ting</span>
      </span>
    </span>
  );
}
