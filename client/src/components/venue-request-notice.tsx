import { Info } from "lucide-react";
import Link from "next/link";

// 판매자는 공연장을 직접 만들 수 없고 관리자가 등록한 공연장만 고른다.
// 원하는 공연장이 목록에 없을 때 어디로 가야 하는지 공연 만들기·공연장 화면에서 알려 준다.
export function VenueRequestNotice({ className = "" }: { className?: string }) {
  return (
    <div className={`flex gap-3 rounded-xl border border-line bg-raised px-4 py-3 text-sm text-secondary ${className}`}>
      <Info size={18} strokeWidth={1.5} className="mt-0.5 shrink-0 text-muted" aria-hidden />
      <p>
        원하는 공연장이 목록에 없나요? 공연장 신청은 관리자에게 문의해 주세요.{" "}
        <Link href="/seller/inquiries/new?topic=venue" className="font-medium whitespace-nowrap text-foreground underline underline-offset-4">
          공연장 신청 문의하기
        </Link>
      </p>
    </div>
  );
}
