"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { ApiError, api, useApi } from "@/lib/api";
import { dateTimeText } from "@/lib/format";
import { useRouteParams } from "@/lib/route-params";
import type { SellerInquiryDetail } from "@/lib/types";
import { ConsoleTitle } from "@/components/console";
import { InquiryBody, InquiryForm, InquiryStatusBadge } from "@/components/inquiry";
import { ErrorBox, Loading } from "@/components/ui";

// 사업체 문의 상세 (SLR-37). 고치기(SLR-38)·지우기(SLR-39)는 같은 회사라도 쓴 사람만 할 수 있다.
// 화면은 내 계정 번호를 모르므로 버튼은 답변 전이면 보이고, 남이 쓴 문의면 서버가 404 로 막는다.
export default function SellerInquiryDetailPage() {
  const { id } = useRouteParams<{ id: string }>("/seller/inquiries/[id]");
  const router = useRouter();
  const path = `/api/v1/seller/inquiries/${id}`;
  const { data: q, error, loading, reload } = useApi<SellerInquiryDetail>(path);
  const [editing, setEditing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  const explain = (e: unknown, fallback: string) =>
    e instanceof ApiError && e.status === 404 ? "내가 쓴 문의만 고치거나 지울 수 있습니다" : e instanceof ApiError ? e.message : fallback;

  async function remove() {
    if (!window.confirm("이 문의를 지웁니다. 되돌릴 수 없습니다")) return;
    setBusy(true);
    setMessage(null);
    try {
      await api(path, { method: "DELETE" });
      router.replace("/seller/inquiries");
    } catch (e) {
      setMessage(explain(e, "지우지 못했습니다"));
      setBusy(false);
    }
  }

  if (loading) return <Loading />;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!q) return null;
  const waiting = q.status === "WAITING";

  return (
    <div className="max-w-3xl">
      <ConsoleTitle
        title={q.title}
        sub={`${q.category.name} · ${q.authorName} · ${dateTimeText(q.createdAt)}`}
        back={{ href: "/seller/inquiries", label: "문의 목록" }}
        actions={
          <>
            <InquiryStatusBadge status={q.status} />
            {waiting && !editing && (
              <>
                <button type="button" className="btn" onClick={() => setEditing(true)}>
                  수정
                </button>
                <button type="button" className="btn" disabled={busy} onClick={remove}>
                  삭제
                </button>
              </>
            )}
          </>
        }
      />
      {message && (
        <p role="alert" className="mb-5 rounded-xl bg-accent-soft px-4 py-3 text-sm text-accent-strong">
          {message}
        </p>
      )}
      {editing ? (
        <InquiryForm
          categoriesPath="/api/v1/seller/inquiries/categories"
          imagePurpose="SELLER_INQUIRY"
          initial={{
            category: q.category.code,
            title: q.title,
            content: q.content,
            images: q.imageUrls.map((url) => ({ url })),
          }}
          submitLabel="저장"
          onCancel={() => setEditing(false)}
          onSubmit={async (body) => {
            try {
              await api(path, { method: "PUT", body });
            } catch (e) {
              throw e instanceof ApiError && e.status === 404 ? new ApiError(404, e.code, explain(e, "")) : e;
            }
            setEditing(false);
            reload();
          }}
        />
      ) : (
        <InquiryBody content={q.content} imageUrls={q.imageUrls} answer={q.answer} answeredAt={q.answeredAt} />
      )}
    </div>
  );
}
