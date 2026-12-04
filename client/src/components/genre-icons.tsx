import type { Genre } from "@/lib/types";

// 메인 장르 바로가기의 일러스트 아이콘. 선 아이콘보다 눈에 띄게 그라데이션 면과 흰 하이라이트로 그렸다.
// 화면에 장르마다 한 번씩만 나와서 그라데이션 id 는 아이콘마다 고정 이름을 쓴다.

// 네 갈래 반짝이. 아이콘 여러 곳의 장식에 쓴다
function spark(x: number, y: number, r: number) {
  return `M${x} ${y - r}Q${x} ${y} ${x + r} ${y}Q${x} ${y} ${x} ${y + r}Q${x} ${y} ${x - r} ${y}Q${x} ${y} ${x} ${y - r}Z`;
}

function TicketIcon() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden>
      <defs>
        <linearGradient id="gi-ticket" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#ff9a62" />
          <stop offset="1" stopColor="#e2432a" />
        </linearGradient>
      </defs>
      <g transform="rotate(-12 24 24)">
        <path
          d="M7 15a3 3 0 0 1 3-3h28a3 3 0 0 1 3 3v4.6a4.4 4.4 0 0 0 0 8.8V33a3 3 0 0 1-3 3H10a3 3 0 0 1-3-3v-4.6a4.4 4.4 0 0 0 0-8.8z"
          fill="url(#gi-ticket)"
        />
        <path d="M31 14v20" stroke="#fff" strokeOpacity=".6" strokeWidth="1.6" strokeDasharray="2.2 2.2" />
        <path d={spark(19.5, 24, 6)} fill="#fff" />
        <path d="M11 15h17" stroke="#fff" strokeOpacity=".35" strokeWidth="1.6" strokeLinecap="round" />
      </g>
    </svg>
  );
}

function MicIcon() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden>
      <defs>
        <linearGradient id="gi-mic-head" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#ff8fc0" />
          <stop offset="1" stopColor="#c8338a" />
        </linearGradient>
        <linearGradient id="gi-mic-body" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stopColor="#5a5d7e" />
          <stop offset="1" stopColor="#2b2d43" />
        </linearGradient>
        <clipPath id="gi-mic-clip">
          <circle cx="24" cy="15" r="9.5" />
        </clipPath>
      </defs>
      <path d="M20.4 25h7.2l-1.7 16a1.9 1.9 0 0 1-3.8 0z" fill="url(#gi-mic-body)" />
      <rect x="18.5" y="22.5" width="11" height="4.5" rx="1.6" fill="#d4d6e4" />
      <circle cx="24" cy="15" r="9.5" fill="url(#gi-mic-head)" />
      <g clipPath="url(#gi-mic-clip)" stroke="#fff" strokeOpacity=".35" strokeWidth="1">
        <path d="M14 11.5h20M14 15h20M14 18.5h20M19.5 4v22M24 4v22M28.5 4v22" />
      </g>
      <ellipse cx="20.3" cy="10.8" rx="3" ry="1.9" fill="#fff" opacity=".55" />
      <path d={spark(38.5, 10, 4)} fill="#ffc53d" />
      <path d={spark(9.5, 27, 3)} fill="#ffc53d" />
    </svg>
  );
}

const MASK = "M0 2c4-2.2 12-2.2 16 0v8c0 6-3.6 9.5-8 9.5S0 16 0 10z";

function MasksIcon() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden>
      <defs>
        <linearGradient id="gi-mask-back" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#8d7ff7" />
          <stop offset="1" stopColor="#5140d4" />
        </linearGradient>
        <linearGradient id="gi-mask-front" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#ffdb6e" />
          <stop offset="1" stopColor="#f5a21f" />
        </linearGradient>
      </defs>
      {/* 뒤: 우는 가면 */}
      <g transform="translate(4 5) scale(1.2) rotate(-14 8 10)">
        <path d={MASK} fill="url(#gi-mask-back)" />
        <ellipse cx="4.8" cy="8" rx="1.7" ry="1.1" fill="#241a5c" />
        <ellipse cx="11.2" cy="8" rx="1.7" ry="1.1" fill="#241a5c" />
        <path d="M5 15.2q3-2.6 6 0" stroke="#241a5c" strokeWidth="1.6" fill="none" strokeLinecap="round" />
      </g>
      {/* 앞: 웃는 가면 */}
      <g transform="translate(19.5 13) scale(1.2) rotate(12 8 10)">
        <path d={MASK} fill="url(#gi-mask-front)" stroke="#fff" strokeWidth="1.6" />
        <path
          d="M3.4 8.6q1.7-1.8 3.4 0M9.2 8.6q1.7-1.8 3.4 0"
          stroke="#7a4a05"
          strokeWidth="1.6"
          fill="none"
          strokeLinecap="round"
        />
        <path d="M4.2 12.6q3.8 4.6 7.6 0z" fill="#7a4a05" />
      </g>
      <path d={spark(40, 8, 3.5)} fill="#ff6fa8" />
    </svg>
  );
}

function StageIcon() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden>
      <defs>
        <linearGradient id="gi-curtain" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#f2545e" />
          <stop offset="1" stopColor="#b11c34" />
        </linearGradient>
        <linearGradient id="gi-gold" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#ffd96b" />
          <stop offset="1" stopColor="#f0a33a" />
        </linearGradient>
      </defs>
      <rect x="6" y="9" width="36" height="30" rx="3" fill="#2f2444" />
      <ellipse cx="24" cy="35" rx="9" ry="3" fill="#ffe8a6" opacity=".55" />
      <path d={spark(24, 22, 4)} fill="#ffe8a6" opacity=".9" />
      <path d="M6 10h13.5c-1.2 8-3.6 18-9.5 29H6z" fill="url(#gi-curtain)" />
      <path d="M42 10H28.5c1.2 8 3.6 18 9.5 29h4z" fill="url(#gi-curtain)" />
      <path d="M10.5 12c0 8-.6 17-1.8 26M14.5 12c-.4 7-1.6 14-3.6 22M37.5 12c0 8 .6 17 1.8 26M33.5 12c.4 7 1.6 14 3.6 22" stroke="#8c1428" strokeOpacity=".45" strokeWidth="1.1" fill="none" />
      <path
        d="M5 8h38v4.6c-3 2.1-6.5 2.1-9.5 0-3 2.1-6.5 2.1-9.5 0-3 2.1-6.5 2.1-9.5 0-3 2.1-6.5 2.1-9.5 0z"
        fill="url(#gi-gold)"
      />
      <rect x="4.5" y="37" width="39" height="4" rx="1.6" fill="#c4843f" />
    </svg>
  );
}

function NotesIcon() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden>
      <defs>
        <linearGradient id="gi-notes" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#5fb4ff" />
          <stop offset="1" stopColor="#2f56d6" />
        </linearGradient>
      </defs>
      <g fill="url(#gi-notes)">
        <rect x="18" y="12.5" width="3.2" height="21" rx="1" />
        <rect x="33" y="8.5" width="3.2" height="21" rx="1" />
        <path d="M18 12.6l18.2-4.2v5.6L18 18.2z" />
        <ellipse cx="15" cy="33.5" rx="5.6" ry="4.3" transform="rotate(-20 15 33.5)" />
        <ellipse cx="30" cy="29.5" rx="5.6" ry="4.3" transform="rotate(-20 30 29.5)" />
      </g>
      <ellipse cx="13.2" cy="31.8" rx="2" ry="1.1" transform="rotate(-20 13.2 31.8)" fill="#fff" opacity=".55" />
      <ellipse cx="28.2" cy="27.8" rx="2" ry="1.1" transform="rotate(-20 28.2 27.8)" fill="#fff" opacity=".55" />
      <path d={spark(10, 13, 3.5)} fill="#ffc53d" />
      <path d={spark(41, 36, 3)} fill="#ff8fc0" />
    </svg>
  );
}

function SparkleIcon() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden>
      <defs>
        <linearGradient id="gi-star" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#ffd45e" />
          <stop offset="1" stopColor="#ff922e" />
        </linearGradient>
      </defs>
      <path
        d="M21 9C22.6 20.5 24.5 23.4 35 25 24.5 26.6 22.6 29.5 21 41 19.4 29.5 17.5 26.6 7 25 17.5 23.4 19.4 20.5 21 9z"
        fill="url(#gi-star)"
      />
      <path d={spark(37, 12, 5.5)} fill="#8b7cf6" />
      <path d={spark(37.5, 36, 3.5)} fill="#ff6fa8" />
      <ellipse cx="18.5" cy="21" rx="1.6" ry="3" transform="rotate(20 18.5 21)" fill="#fff" opacity=".5" />
    </svg>
  );
}

// "" 는 전체 공연
export const GENRE_ICON: Record<Genre | "", () => React.JSX.Element> = {
  "": TicketIcon,
  CONCERT: MicIcon,
  MUSICAL: MasksIcon,
  PLAY: StageIcon,
  CLASSIC: NotesIcon,
  ETC: SparkleIcon,
};
