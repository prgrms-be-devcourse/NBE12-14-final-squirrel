"use client";

import { Plus } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { useApi } from "@/lib/api";
import { dateTimeText } from "@/lib/format";
import type { Page, SellerInquirySummary } from "@/lib/types";
import { ConsoleTitle, Table } from "@/components/console";
import { InquiryStatusBadge } from "@/components/inquiry";
import { Empty, ErrorBox, Loading, Pagination } from "@/components/ui";

// 사업체 문의 목록 (SLR-36). 같은 사업체의 대표·담당자가 쓴 문의를 모두 본다.
export default function SellerInquiriesPage() {
  const [page, setPage] = useState(0);
  const { data, error, loading, refreshing, reload } = useApi<Page<SellerInquirySummary>>(
    "/api/v1/seller/inquiries",
    { page, size: 20 },
    { keepPrevious: true },
  );

  return (
    <>
      <ConsoleTitle
        title="1:1 문의"
        sub="공연 등록, 정산, 공연장 등록처럼 관리자에게 물어볼 것을 남깁니다. 같은 회사 계정이 쓴 문의가 함께 보입니다"
        actions={
          <Link href="/seller/inquiries/new" className="btn btn-primary">
            <Plus size={16} strokeWidth={1.5} />
            문의하기
          </Link>
        }
      />
      {loading && <Loading />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty>아직 남긴 문의가 없습니다</Empty>}
      {data && data.content.length > 0 && (
        <div className={refreshing ? "refreshing" : ""}>
          <Table head={["상태", "유형", "제목", "작성자", "작성 시각"]}>
            {data.content.map((q) => (
              <tr key={q.inquiryId} className="hover:bg-raised/50">
                <td className="px-5 py-3">
                  <InquiryStatusBadge status={q.status} />
                </td>
                <td className="px-5 py-3 text-secondary">{q.category.name}</td>
                <td className="max-w-80 px-5 py-3">
                  <Link href={`/seller/inquiries/${q.inquiryId}`} className="block truncate font-medium hover:underline">
                    {q.title}
                  </Link>
                </td>
                <td className="px-5 py-3">{q.authorName}</td>
                <td className="px-5 py-3 text-muted">{dateTimeText(q.createdAt)}</td>
              </tr>
            ))}
          </Table>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </div>
      )}
    </>
  );
}
