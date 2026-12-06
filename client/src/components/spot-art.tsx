// 빈 화면·결제 실패·없는 페이지처럼 안내만 있던 자리에 붙이는 작은 일러스트. 메인 장르 아이콘(genre-icons)과 같은 그림체로
// 그라데이션 면 + 흰 하이라이트로 그렸다. 같은 그림이 한 화면에 여러 번 나와도 그라데이션 정의가 같아서 id 를 고정한다.

export type ArtName = "empty" | "payFail" | "lost";

const GRAD: Record<string, [string, string]> = {
  coral: ["#ff9a62", "#e2432a"],
  pink: ["#ff8fc0", "#c8338a"],
  violet: ["#a99bff", "#6a55e0"],
  blue: ["#7fb2ff", "#2f6fe0"],
  mint: ["#6fe0c0", "#1f9e7c"],
  amber: ["#ffd36b", "#f29a1f"],
  slate: ["#b7bccb", "#7a8096"],
};

function Grad({ id, tone }: { id: string; tone: keyof typeof GRAD }) {
  const [from, to] = GRAD[tone];
  return (
    <linearGradient id={id} x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stopColor={from} />
      <stop offset="1" stopColor={to} />
    </linearGradient>
  );
}

function spark(x: number, y: number, r: number) {
  return `M${x} ${y - r}Q${x} ${y} ${x + r} ${y}Q${x} ${y} ${x} ${y + r}Q${x} ${y} ${x - r} ${y}Q${x} ${y} ${x} ${y - r}Z`;
}

const ART: Record<ArtName, React.ReactNode> = {
  empty: (
    <>
      <defs>
        <Grad id="sa-empty" tone="slate" />
      </defs>
      <path d="M8 26 13 12h22l5 14v10a3 3 0 0 1-3 3H11a3 3 0 0 1-3-3z" fill="url(#sa-empty)" opacity=".55" />
      <path d="M8 26h10l2 4h8l2-4h10v10a3 3 0 0 1-3 3H11a3 3 0 0 1-3-3z" fill="url(#sa-empty)" />
      <path d={spark(36, 9, 4)} fill="#ffcf5c" />
    </>
  ),
  // 결제 실패: 카드 위에 X 표시
  payFail: (
    <>
      <defs>
        <Grad id="sa-card" tone="slate" />
        <Grad id="sa-fail" tone="coral" />
      </defs>
      <rect x="5" y="11" width="32" height="22" rx="4" fill="url(#sa-card)" />
      <path d="M5 17h32" stroke="#fff" strokeOpacity=".7" strokeWidth="3" />
      <path d="M10 27h9" stroke="#fff" strokeOpacity=".8" strokeWidth="2" strokeLinecap="round" />
      <circle cx="34" cy="32" r="9" fill="url(#sa-fail)" />
      <path d="m30.6 28.6 6.8 6.8m0-6.8-6.8 6.8" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" />
    </>
  ),
  // 없는 페이지: 돋보기 안에 물음표
  lost: (
    <>
      <defs>
        <Grad id="sa-lost" tone="amber" />
      </defs>
      <path d="m31 31 9 9" stroke="#f29a1f" strokeWidth="5" strokeLinecap="round" />
      <circle cx="21" cy="21" r="14" fill="url(#sa-lost)" />
      <circle cx="21" cy="21" r="9.5" fill="#fff" fillOpacity=".9" />
      <path
        d="M18 18.5a3 3 0 1 1 4.2 2.8c-.8.4-1.2 1-1.2 1.9V24"
        fill="none"
        stroke="#f29a1f"
        strokeWidth="2.2"
        strokeLinecap="round"
      />
      <circle cx="21" cy="27.4" r="1.3" fill="#f29a1f" />
      <path d={spark(39, 9, 4)} fill="#ff8fc0" />
    </>
  ),
};

export function SpotArt({ name, className = "size-12" }: { name: ArtName; className?: string }) {
  return (
    <svg viewBox="0 0 48 48" aria-hidden className={className}>
      {ART[name]}
    </svg>
  );
}
