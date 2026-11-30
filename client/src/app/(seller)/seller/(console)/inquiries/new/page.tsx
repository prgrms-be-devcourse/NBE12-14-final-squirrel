"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { api } from "@/lib/api";
import { ConsoleTitle } from "@/components/console";
import { InquiryForm } from "@/components/inquiry";

// 판매자 문의 작성 (SLR-35). 공연장 등록 안내에서 오면 ?topic=venue 로 제목을 미리 채운다.
// 유형은 서버 목록에서 판매자가 고를 수 있는 것만 받으므로 코드를 미리 고르지 않는다.
const PRESET: Record<string, string> = { venue: "공연장 등록 신청" };

export default function NewSellerInquiryPage() {
  const router = useRouter();
  const topic = useSearchParams().get("topic") ?? "";

  return (
    <>
      <ConsoleTitle
        title="문의하기"
        sub="답변 전에는 내가 쓴 문의를 고치거나 지울 수 있습니다"
        back={{ href: "/seller/inquiries", label: "문의 목록" }}
      />
      {topic === "venue" && (
        <p className="mb-5 rounded-xl bg-raised px-4 py-3 text-sm text-secondary">
          공연장 이름, 주소, 좌석 배치도(구역·열·번호)를 함께 적어 주세요. 관리자가 확인한 뒤 답변으로 안내합니다
        </p>
      )}
      <InquiryForm
        categoriesPath="/api/v1/seller/inquiries/categories"
        imagePurpose="SELLER_INQUIRY"
        initial={{ title: PRESET[topic] ?? "" }}
        submitLabel="문의 남기기"
        onCancel={() => router.back()}
        onSubmit={async (body) => {
          const created = await api<{ inquiryId: number }>("/api/v1/seller/inquiries", { method: "POST", body });
          router.replace(`/seller/inquiries/${created.inquiryId}`);
        }}
      />
    </>
  );
}
