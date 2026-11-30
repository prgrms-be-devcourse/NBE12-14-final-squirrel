"use client";

import Link from "next/link";
import { useState } from "react";
import { useApi } from "@/lib/api";
import { dateTimeText } from "@/lib/format";
import type { AdminInquirySummary, InquiryStatus, Page } from "@/lib/types";
import { ConsoleTitle, Table } from "@/components/console";
import { InquiryStatusBadge } from "@/components/inquiry";
import { Empty, ErrorBox, Loading, Pagination } from "@/components/ui";

// 문의 목록 (ADM-14). 기본은 답변 대기만 보여서 처리할 것부터 본다. 정렬은 서버가 최신 작성순으로 고정한다.
const STATUS: { value: InquiryStatus | ""; label: string }[] = [
  { value: "WAITING", label: "답변 대기" },
  { value: "ANSWERED", label: "답변 완료" },
  { value: "", label: "전체" },
];
const AUTHOR: { value: "" | "USER" | "SELLER"; label: string }[] = [
  { value: "", label: "작성자 전체" },
  { value: "USER", label: "예매자" },
  { value: "SELLER", label: "판매자" },
];

export default function AdminInquiriesPage() {
  const [status, setStatus] = useState<InquiryStatus | "">("WAITING");
  const [authorType, setAuthorType] = useState<"" | "USER" | "SELLER">("");
  const [deleted, setDeleted] = useState(false);
  const [page, setPage] = useState(0);
  const { data, error, loading, refreshing, reload } = useApi<Page<AdminInquirySummary>>(
    "/api/v1/admin/inquiries",
    { status, authorType, deleted: String(deleted), page, size: 20 },
    { keepPrevious: true },
  );
  const reset = () => setPage(0);

  return (
    <>
      <ConsoleTitle title="문의 답변" sub="예매자·판매자의 1:1 문의에 답합니다. 답변은 하나뿐이고 고치거나 지울 수 없습니다" />
      <div className="mb-5 flex flex-wrap items-center gap-2">
        {STATUS.map((s) => (
          <button
            key={s.value || "ALL"}
            type="button"
            className="chip"
            aria-pressed={status === s.value}
            onClick={() => {
              setStatus(s.value);
              reset();
            }}
          >
            {s.label}
          </button>
        ))}
        <select
          className="input h-10 w-36"
          aria-label="작성자 종류"
          value={authorType}
          onChange={(e) => {
            setAuthorType(e.target.value as typeof authorType);
            reset();
          }}
        >
          {AUTHOR.map((a) => (
            <option key={a.value || "ALL"} value={a.value}>
              {a.label}
            </option>
          ))}
        </select>
        <label className="ml-auto flex items-center gap-2 text-sm text-secondary">
          <input
            type="checkbox"
            className="size-5"
            checked={deleted}
            onChange={(e) => {
              setDeleted(e.target.checked);
              reset();
            }}
          />
          작성자가 삭제한 문의만
        </label>
      </div>

      {loading && <Loading />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty>해당하는 문의가 없습니다</Empty>}
      {data && data.content.length > 0 && (
        <div className={refreshing ? "refreshing" : ""}>
          <Table head={["상태", "작성자", "유형", "제목", "작성 시각"]}>
            {data.content.map((q) => (
              <tr key={q.inquiryId}>
                <td className="px-5 py-3">
                  <InquiryStatusBadge status={q.status} />
                  {q.deletedAt && <span className="badge ml-1">삭제됨</span>}
                </td>
                <td className="px-5 py-3">
                  {q.authorName}
                  <span className="block text-xs text-muted">
                    {q.authorType === "USER" ? "예매자" : "판매자"} · {q.authorEmail}
                  </span>
                </td>
                <td className="px-5 py-3 text-secondary">{q.categoryName}</td>
                <td className="max-w-80 px-5 py-3">
                  <Link href={`/admin/inquiries/${q.inquiryId}`} className="block truncate font-medium hover:underline">
                    {q.title}
                  </Link>
                </td>
                <td className="px-5 py-3 whitespace-nowrap text-muted">{dateTimeText(q.createdAt)}</td>
              </tr>
            ))}
          </Table>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </div>
      )}
    </>
  );
}
