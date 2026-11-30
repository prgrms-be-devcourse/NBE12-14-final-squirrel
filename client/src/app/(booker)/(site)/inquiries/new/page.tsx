"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { api } from "@/lib/api";
import type { UserInquirySummary } from "@/lib/types";
import { InquiryForm, useBookingOptions } from "@/components/inquiry";
import { PageTitle } from "@/components/ui";

// 문의 작성 (INQ-02). 예매 상세의 "문의하기"에서 오면 ?bookingId= 로 그 예매를 미리 골라 둔다.
export default function NewInquiryPage() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const presetBooking = Number(searchParams.get("bookingId")) || null;
  const bookings = useBookingOptions(presetBooking);

  return (
    <div className="mx-auto max-w-3xl">
      <Link href="/inquiries" className="mb-3 inline-block text-sm text-secondary hover:text-foreground">
        ← 문의 목록
      </Link>
      <PageTitle title="문의하기" sub="답변 전에는 고치거나 지울 수 있습니다. 답변이 달리면 문의 목록에서 확인합니다" />
      <InquiryForm
        categoriesPath="/api/v1/inquiries/categories"
        imagePurpose="USER_INQUIRY"
        initial={{ bookingId: presetBooking }}
        bookings={bookings}
        submitLabel="문의 남기기"
        onCancel={() => router.back()}
        onSubmit={async (body) => {
          const created = await api<Pick<UserInquirySummary, "inquiryId">>("/api/v1/inquiries", { method: "POST", body });
          router.replace(`/inquiries/${created.inquiryId}`);
        }}
      />
    </div>
  );
}
