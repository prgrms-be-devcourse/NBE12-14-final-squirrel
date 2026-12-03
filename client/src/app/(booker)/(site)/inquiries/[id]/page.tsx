"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { loginHrefHere } from "@/lib/auth";
import { ApiError, api, useApi } from "@/lib/api";
import { dateTimeText } from "@/lib/format";
import { useRouteParams } from "@/lib/route-params";
import type { UserInquiryDetail } from "@/lib/types";
import { InquiryBody, InquiryForm, InquiryStatusBadge, useBookingOptions } from "@/components/inquiry";
import { ErrorBox, Loading } from "@/components/ui";

// 내 문의 상세 (INQ-04). 답변 전에만 고치고(INQ-05) 지울(INQ-06) 수 있다. 답변이 끝났는지는 서버가 다시 확인한다(409).
export default function MyInquiryDetailPage() {
  const { id } = useRouteParams<{ id: string }>("/inquiries/[id]");
  const router = useRouter();
  const path = `/api/v1/inquiries/${id}`;
  const { data: q, error, loading, reload } = useApi<UserInquiryDetail>(path);
  const [editing, setEditing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  const unauthorized = error?.status === 401;
  useEffect(() => {
    if (unauthorized) router.push(loginHrefHere());
  }, [unauthorized, router]);
  if (unauthorized) return null;

  async function remove() {
    if (!window.confirm("이 문의를 지웁니다. 되돌릴 수 없습니다")) return;
    setBusy(true);
    setMessage(null);
    try {
      await api(path, { method: "DELETE" });
      router.replace("/inquiries");
    } catch (e) {
      setMessage(e instanceof ApiError ? e.message : "지우지 못했습니다");
      setBusy(false);
      reload();
    }
  }

  if (loading) return <Loading />;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!q) return null;

  const waiting = q.status === "WAITING";

  return (
    <div className="mx-auto max-w-3xl">
      <Link href="/inquiries" className="mb-3 inline-block text-sm text-secondary hover:text-foreground">
        ← 문의 목록
      </Link>
      <div className="mb-6 flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2 text-sm text-muted">
            <InquiryStatusBadge status={q.status} />
            <span>{q.category.name}</span>
            <span>{dateTimeText(q.createdAt)}</span>
          </div>
          <h1 className="mt-3 text-2xl font-semibold break-words">{q.title}</h1>
          {q.booking && (
            <p className="mt-2 text-sm text-secondary">
              관련 예매{" "}
              <Link href={`/bookings/${q.booking.bookingId}`} className="underline underline-offset-4">
                {q.booking.performanceTitle} · {q.booking.bookingNo}
              </Link>
            </p>
          )}
        </div>
        {waiting && !editing && (
          <div className="flex gap-2">
            <button type="button" className="btn" onClick={() => setEditing(true)}>
              수정
            </button>
            <button type="button" className="btn" disabled={busy} onClick={remove}>
              삭제
            </button>
          </div>
        )}
      </div>

      {message && (
        <p role="alert" className="mb-5 rounded-xl bg-accent-soft px-4 py-3 text-sm text-accent-strong">
          {message}
        </p>
      )}

      {editing ? (
        <EditForm
          inquiry={q}
          onCancel={() => setEditing(false)}
          onSaved={() => {
            setEditing(false);
            reload();
          }}
          path={path}
        />
      ) : (
        <InquiryBody content={q.content} imageUrls={q.imageUrls} answer={q.answer} answeredAt={q.answeredAt} />
      )}
    </div>
  );
}

// 수정 화면에서만 예매 선택지를 읽는다. 상세를 보기만 하는 사람에게는 예매 목록 요청이 나가지 않는다.
function EditForm({
  inquiry,
  path,
  onCancel,
  onSaved,
}: {
  inquiry: UserInquiryDetail;
  path: string;
  onCancel: () => void;
  onSaved: () => void;
}) {
  const linked = inquiry.booking;
  const bookings = useBookingOptions(linked?.bookingId ?? null, linked ? `${linked.performanceTitle} · ${linked.bookingNo}` : undefined);
  return (
    <InquiryForm
      categoriesPath="/api/v1/inquiries/categories"
      imagePurpose="USER_INQUIRY"
      initial={{
        category: inquiry.category.code,
        title: inquiry.title,
        content: inquiry.content,
        images: inquiry.imageUrls.map((url) => ({ url })),
        bookingId: inquiry.booking?.bookingId ?? null,
      }}
      bookings={bookings}
      submitLabel="저장"
      onCancel={onCancel}
      onSubmit={async (body) => {
        // 수정은 통째로 바꾼다. 보내지 않은 사진·예매는 지운 것으로 본다. (INQ-05)
        await api(path, { method: "PUT", body });
        onSaved();
      }}
    />
  );
}
