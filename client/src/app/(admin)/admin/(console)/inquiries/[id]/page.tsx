"use client";

import Link from "next/link";
import { useState } from "react";
import { ApiError, api, useApi } from "@/lib/api";
import { dateTimeText } from "@/lib/format";
import { useRouteParams } from "@/lib/route-params";
import type { AdminInquiryDetail, InquiryHistory } from "@/lib/types";
import { ConsoleTitle, Panel } from "@/components/console";
import { INQUIRY_CONTENT_MAX, InquiryBody, InquiryStatusBadge } from "@/components/inquiry";
import { ErrorBox, Loading } from "@/components/ui";

const ACTION_LABEL: Record<InquiryHistory["action"], string> = {
  CREATED: "작성",
  UPDATED: "수정",
  DELETED: "삭제",
  ANSWERED: "답변",
};
const ACTOR_LABEL = { USER: "예매자", SELLER: "판매자", ADMIN: "관리자" } as const;

// 문의 상세 (ADM-15)와 답변 (ADM-16). 이력에는 답변 전에 고친 내용과 지운 문의의 내용이 남는다.
export default function AdminInquiryDetailPage() {
  const { id } = useRouteParams<{ id: string }>("/admin/inquiries/[id]");
  const path = `/api/v1/admin/inquiries/${id}`;
  const { data: q, error, loading, reload } = useApi<AdminInquiryDetail>(path);
  const [answer, setAnswer] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ text: string; error: boolean } | null>(null);

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    if (!answer.trim()) return;
    if (!window.confirm("답변을 보냅니다. 보낸 뒤에는 고치거나 지울 수 없습니다")) return;
    setBusy(true);
    setMessage(null);
    try {
      await api(`${path}/answer`, { method: "POST", body: { answer: answer.trim() } });
      setAnswer("");
      setMessage({ text: "답변을 등록했습니다", error: false });
      reload();
    } catch (e) {
      // 그 사이 작성자가 지웠거나 다른 관리자가 먼저 답했으면 409 다. 최신 상태를 다시 읽는다.
      setMessage({ text: e instanceof ApiError ? e.message : "답변하지 못했습니다", error: true });
      reload();
    } finally {
      setBusy(false);
    }
  }

  if (loading) return <Loading />;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!q) return null;
  const canAnswer = q.status === "WAITING" && !q.deletedAt;

  return (
    <>
      <ConsoleTitle
        title={q.title}
        sub={`${q.categoryName} · ${dateTimeText(q.createdAt)}`}
        back={{ href: "/admin/inquiries", label: "문의 목록" }}
        actions={
          <>
            <InquiryStatusBadge status={q.status} />
            {q.deletedAt && <span className="badge">작성자 삭제 {dateTimeText(q.deletedAt)}</span>}
          </>
        }
      />
      {message && (
        <p
          role="status"
          className={`mb-5 rounded-xl px-4 py-3 text-sm ${message.error ? "bg-accent-soft text-accent-strong" : "bg-[var(--ok-soft)] text-ok"}`}
        >
          {message.text}
        </p>
      )}

      <div className="grid gap-6 xl:grid-cols-[1fr_320px]">
        <div className="min-w-0">
          <InquiryBody content={q.content} imageUrls={q.imageUrls} answer={q.answer} answeredAt={q.answeredAt} emptyAnswerText="아직 답변하지 않았습니다" />
          {canAnswer && (
            <form onSubmit={submit} className="card mt-6 space-y-4 p-6">
              <label className="block">
                <span className="label">
                  답변 작성 <span className="font-normal text-muted">{answer.length}/{INQUIRY_CONTENT_MAX}</span>
                </span>
                <textarea
                  className="input h-40 py-3"
                  value={answer}
                  maxLength={INQUIRY_CONTENT_MAX}
                  onChange={(e) => setAnswer(e.target.value)}
                  required
                />
              </label>
              <div className="flex justify-end">
                <button type="submit" className="btn btn-primary" disabled={busy || !answer.trim()}>
                  {busy ? "보내는 중" : "답변 보내기"}
                </button>
              </div>
            </form>
          )}
        </div>

        <div className="space-y-6">
          <Panel title="작성자">
            <dl className="grid grid-cols-[72px_1fr] gap-x-3 gap-y-2 text-sm">
              <dt className="text-muted">종류</dt>
              <dd>{q.authorType === "USER" ? "예매자" : "판매자"}</dd>
              <dt className="text-muted">이름</dt>
              <dd>{q.authorName}</dd>
              <dt className="text-muted">이메일</dt>
              <dd className="break-all">{q.authorEmail}</dd>
              {q.businessId !== null && (
                <>
                  <dt className="text-muted">사업체</dt>
                  <dd>
                    <Link href={`/admin/businesses/${q.businessId}`} className="underline underline-offset-4">
                      사업체 {q.businessId}
                    </Link>
                  </dd>
                </>
              )}
              {q.booking && (
                <>
                  <dt className="text-muted">예매</dt>
                  <dd>
                    <Link href={`/admin/bookings/${q.booking.bookingId}`} className="underline underline-offset-4">
                      {q.booking.bookingNo}
                    </Link>
                    <span className="block text-xs text-muted">{q.booking.performanceTitle}</span>
                  </dd>
                </>
              )}
            </dl>
          </Panel>
          <Panel title="이력">
            <ol className="space-y-4 text-sm">
              {q.histories.map((h, index) => (
                <li key={index} className="border-l-2 border-line pl-3">
                  <p className="font-medium">
                    {ACTION_LABEL[h.action]} <span className="font-normal text-muted">· {ACTOR_LABEL[h.actorType]}</span>
                  </p>
                  <p className="text-xs text-muted">{dateTimeText(h.createdAt)}</p>
                  {h.action !== "ANSWERED" && (
                    <details className="mt-1 text-xs text-secondary">
                      <summary className="cursor-pointer">그때 내용 보기</summary>
                      <p className="mt-1 font-medium">{h.title}</p>
                      <p className="mt-1 whitespace-pre-line">{h.content}</p>
                    </details>
                  )}
                </li>
              ))}
            </ol>
          </Panel>
        </div>
      </div>
    </>
  );
}
