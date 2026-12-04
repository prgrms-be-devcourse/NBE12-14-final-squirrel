// 메인 지역 칩에 넣는 지역 상징 그림. 칩 안에서 22px 정도로 작게 보여서 굵은 면 위주로 그렸다.
// 여기에 없는 지역은 칩이 위치 핀을 대신 쓴다.

function SeoulIcon() {
  // N서울타워
  return (
    <svg viewBox="0 0 24 24" aria-hidden>
      <path d="M2 22c3-4.5 6.5-6 10-6s7 1.5 10 6z" fill="#8fd18a" />
      <path d="M11.2 6h1.6l.9 11h-3.4z" fill="#f2f3f7" stroke="#c9ccd8" strokeWidth=".6" />
      <rect x="9" y="7.5" width="6" height="3" rx="1.4" fill="#ff6f8e" />
      <path d="M12 1.5v4.5" stroke="#5b6075" strokeWidth="1.2" strokeLinecap="round" />
      <circle cx="12" cy="1.8" r=".9" fill="#ff6f8e" />
    </svg>
  );
}

function GyeonggiIcon() {
  // 수원 화성 성문
  return (
    <svg viewBox="0 0 24 24" aria-hidden>
      <rect x="3.5" y="12" width="17" height="9" rx="1" fill="#e9d7b5" />
      <path d="M9.5 21v-4a2.5 2.5 0 0 1 5 0v4z" fill="#7a5a3a" />
      <rect x="6" y="8.5" width="12" height="3.5" fill="#d95b43" />
      <path d="M3 9.2 12 4l9 5.2z" fill="#3f6e5b" />
      <path d="M2.5 9.2h19" stroke="#2f5546" strokeWidth="1.2" strokeLinecap="round" />
    </svg>
  );
}

function IncheonIcon() {
  // 공항의 비행기
  return (
    <svg viewBox="0 0 24 24" aria-hidden>
      <g transform="rotate(-30 12 12)">
        <path d="M12 2.5c1 0 1.6 1.2 1.6 2.6v13.2l2.6 1.8v1.4L12 20.4l-4.2 1.1v-1.4l2.6-1.8V5.1c0-1.4.6-2.6 1.6-2.6z" fill="#4c8dff" />
        <path d="M13.6 9.5 21 13.5v1.8l-7.4-2.3zM10.4 9.5 3 13.5v1.8l7.4-2.3z" fill="#2f6fe0" />
      </g>
    </svg>
  );
}

function BusanIcon() {
  // 바다와 갈매기
  return (
    <svg viewBox="0 0 24 24" aria-hidden>
      <circle cx="17" cy="7" r="3.2" fill="#ffcf5c" />
      <path d="M3 9.5q2-1.6 3.5 0 1.5-1.6 3.5 0" fill="none" stroke="#5b6075" strokeWidth="1.2" strokeLinecap="round" />
      <path d="M1.5 16q2.6-2.4 5.2 0t5.3 0 5.3 0 5.2 0V22h-21z" fill="#3fa9f5" />
      <path d="M1.5 19q2.6-2 5.2 0t5.3 0 5.3 0 5.2 0" fill="none" stroke="#fff" strokeWidth="1" strokeOpacity=".7" />
    </svg>
  );
}

function DaeguIcon() {
  // 사과
  return (
    <svg viewBox="0 0 24 24" aria-hidden>
      <path d="M12 7.5c-2-1.8-6.5-1.3-7 3.2-.5 4.6 2.6 10.1 5.2 10.1 1 0 1.2-.5 1.8-.5s.8.5 1.8.5c2.6 0 5.7-5.5 5.2-10.1-.5-4.5-5-5-7-3.2z" fill="#f2464b" />
      <path d="M12 7.5c0-2 .5-3.4 1.6-4.5" stroke="#7a5a3a" strokeWidth="1.2" strokeLinecap="round" />
      <path d="M13 5.2c1.3-1.8 3.6-2 4.8-1.4-.6 1.6-2.7 2.6-4.8 1.4z" fill="#5cbf60" />
      <ellipse cx="8.3" cy="11" rx="1.2" ry="2" fill="#fff" opacity=".45" />
    </svg>
  );
}

function GwangjuIcon() {
  // 무등산
  return (
    <svg viewBox="0 0 24 24" aria-hidden>
      <circle cx="17.5" cy="6.5" r="2.6" fill="#ffcf5c" />
      <path d="M1.5 20 9 8.5l3.6 5 2.4-3L22.5 20z" fill="#4fb477" />
      <path d="M9 8.5 6.8 11.9l1.4-.6.8 1 .8-1 1.4.6z" fill="#fff" />
      <path d="M1.5 20h21v1.5h-21z" fill="#3a8f5c" />
    </svg>
  );
}

function DaejeonIcon() {
  // 엑스포 한빛탑(과학 도시)
  return (
    <svg viewBox="0 0 24 24" aria-hidden>
      <path d="M10.6 21 11.4 6h1.2l.8 15z" fill="#9aa6bf" />
      <circle cx="12" cy="6.5" r="3.4" fill="#7c6cf0" />
      <ellipse cx="12" cy="6.5" rx="6.5" ry="2" fill="none" stroke="#ffb547" strokeWidth="1.3" transform="rotate(-18 12 6.5)" />
      <path d="M7 21h10" stroke="#5b6075" strokeWidth="1.4" strokeLinecap="round" />
      <circle cx="11" cy="5.5" r=".9" fill="#fff" opacity=".7" />
    </svg>
  );
}

export const REGION_ICON: Record<string, () => React.JSX.Element> = {
  서울: SeoulIcon,
  경기: GyeonggiIcon,
  인천: IncheonIcon,
  부산: BusanIcon,
  대구: DaeguIcon,
  광주: GwangjuIcon,
  대전: DaejeonIcon,
};
