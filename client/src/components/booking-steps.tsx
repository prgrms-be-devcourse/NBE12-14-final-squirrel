import { Check } from "lucide-react";

// 예매 창 위쪽의 단계 표시. 좌석 선택 → 주문 확인·결제 → 예매 완료 화면이 같은 순서를 보여 준다.
const STEPS = ["좌석 선택", "주문 확인·결제", "예매 완료"];

export function BookingSteps({ current }: { current: 0 | 1 | 2 }) {
  return (
    <ol className="flex items-center gap-2 text-sm" aria-label="예매 단계">
      {STEPS.map((label, i) => {
        const done = i < current;
        const active = i === current;
        return (
          <li key={label} className="flex items-center gap-2" aria-current={active ? "step" : undefined}>
            {i > 0 && <span aria-hidden className={`h-px w-5 ${done || active ? "bg-accent" : "bg-line"}`} />}
            <span
              className={`flex size-6 items-center justify-center rounded-full text-xs font-semibold ${
                active ? "bg-accent text-white" : done ? "bg-accent-soft text-accent-strong" : "bg-raised text-muted"
              }`}
            >
              {done ? <Check size={13} strokeWidth={2.5} /> : i + 1}
            </span>
            {/* 좁은 화면은 지금 단계 이름만 보여 준다 */}
            <span className={`whitespace-nowrap ${active ? "font-semibold text-foreground" : "hidden text-muted sm:inline"}`}>{label}</span>
          </li>
        );
      })}
    </ol>
  );
}
