"use client";

import { Plus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { useApi } from "@/lib/api";
import { loginHrefHere } from "@/lib/auth";
import { dateTimeText } from "@/lib/format";
import type { Page, UserInquirySummary } from "@/lib/types";
import { InquiryStatusBadge } from "@/components/inquiry";
import { Empty, ErrorBox, ListSkeleton, PageTitle, Pagination } from "@/components/ui";

// 내 1:1 문의 목록 (INQ-03). 서버가 최신 작성순으로 고정해서 준다.
export default function MyInquiriesPage() {
  const router = useRouter();
  const [page, setPage] = useState(0);
  const { data, error, loading, refreshing, reload } = useApi<Page<UserInquirySummary>>(
    "/api/v1/inquiries",
    { page, size: 10 },
    { keepPrevious: true },
  );

  const unauthorized = error?.status === 401;
  useEffect(() => {
    if (unauthorized) router.push(loginHrefHere());
  }, [unauthorized, router]);
  if (unauthorized) return null;

  return (
    <div className="mx-auto max-w-3xl">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageTitle title="1:1 문의" sub="예매·취소·결제에 대해 물어보세요. 답변은 이 화면에서 확인합니다" />
        <Link href="/inquiries/new" className="btn btn-primary">
          <Plus size={16} strokeWidth={1.5} />
          문의하기
        </Link>
      </div>

      {loading && <ListSkeleton />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty>아직 남긴 문의가 없습니다</Empty>}
      {data && data.content.length > 0 && (
        <>
          <ul className={`space-y-3 ${refreshing ? "refreshing" : ""}`}>
            {data.content.map((q) => (
              <li key={q.inquiryId}>
                <Link
                  href={`/inquiries/${q.inquiryId}`}
                  className="card flex items-center gap-4 p-5 transition-colors hover:border-[rgba(25,27,33,0.35)]"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2 text-xs text-muted">
                      <InquiryStatusBadge status={q.status} />
                      <span>{q.category.name}</span>
                      {q.bookingNo && <span>예매 {q.bookingNo}</span>}
                    </div>
                    <p className="mt-2 truncate font-medium">{q.title}</p>
                  </div>
                  <span className="shrink-0 text-xs text-muted">{dateTimeText(q.createdAt)}</span>
                </Link>
              </li>
            ))}
          </ul>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </>
      )}
    </div>
  );
}
