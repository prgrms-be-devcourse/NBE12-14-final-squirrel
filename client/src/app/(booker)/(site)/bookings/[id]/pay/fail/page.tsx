"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useRouteParams } from "@/lib/route-params";
import { SpotArt } from "@/components/spot-art";

export default function PayFailPage() {
  const { id } = useRouteParams<{ id: string }>("/bookings/[id]/pay/fail");
  const params = useSearchParams();
  // 토스가 failUrl 에 code, message 를 붙여 준다. 화면에는 메시지만 보여 주고 주문 번호 등은 노출하지 않는다.
  const message = params.get("message") || "결제가 완료되지 않았습니다";

  return (
    <div className="card mx-auto max-w-lg space-y-4 p-8 text-center">
      <SpotArt name="payFail" className="mx-auto size-16" />
      <h1 className="text-xl font-semibold">결제하지 못했습니다</h1>
      <p role="alert" className="text-sm text-secondary">
        {message}
      </p>
      <p className="text-xs text-muted">좌석 점유 시간이 남아 있으면 다시 결제할 수 있습니다</p>
      <div className="flex justify-center gap-2">
        <Link href="/bookings" className="btn">
          내 예매 보기
        </Link>
        <Link href={`/bookings/${id}/pay`} className="btn btn-primary">
          다시 결제하기
        </Link>
      </div>
    </div>
  );
}
