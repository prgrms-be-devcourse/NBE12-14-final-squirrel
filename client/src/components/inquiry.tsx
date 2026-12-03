"use client";

import { X } from "lucide-react";
import { useState } from "react";
import { ApiError, type ImagePurpose, useApi } from "@/lib/api";
import { dateText, dateTimeText } from "@/lib/format";
import type { BookingSummary, InquiryCategory, InquiryStatus, Page } from "@/lib/types";
import { ImageUpload } from "@/components/image-upload";

// 1:1 문의는 예매자·판매자가 같은 모양으로 쓰고 관리자가 답한다. (api-spec INQ-*, doc/inquiry-design.md)
// 길이·사진 수는 서버의 임시 정책(제목 100자, 내용 2000자, 사진 3장)과 같게 막는다. 실제 판단은 서버가 한다.
export const INQUIRY_TITLE_MAX = 100;
export const INQUIRY_CONTENT_MAX = 2000;
export const INQUIRY_IMAGE_MAX = 3;

export const INQUIRY_STATUS_LABEL: Record<InquiryStatus, string> = { WAITING: "답변 대기", ANSWERED: "답변 완료" };

export function InquiryStatusBadge({ status }: { status: InquiryStatus }) {
  return <span className={status === "ANSWERED" ? "badge badge-ok" : "badge badge-warn"}>{INQUIRY_STATUS_LABEL[status]}</span>;
}

export type InquiryFormValue = {
  category: string;
  title: string;
  content: string;
  images: { url: string }[];
  bookingId?: number | null;
};

export type BookingOption = { bookingId: number; label: string };

// 예매자 문의의 "관련 예매" 선택지. 최근 예매 20개만 한 번 읽는다. (서버 최대 크기가 20이다)
// 예매 상세에서 넘어온 예매가 그 안에 없으면 번호만으로 선택지를 하나 더 둔다.
export function useBookingOptions(preset: number | null, presetLabel?: string): BookingOption[] {
  const recent = useApi<Page<BookingSummary>>("/api/v1/bookings", { size: 20 });
  const options = (recent.data?.content ?? []).map((b) => ({
    bookingId: b.bookingId,
    label: `${b.performanceTitle} · ${dateText(b.scheduleStartAt)} · ${b.bookingNo}`,
  }));
  if (preset !== null && !options.some((o) => o.bookingId === preset)) {
    options.unshift({ bookingId: preset, label: presetLabel ?? `선택한 예매 (내부 번호 ${preset})` });
  }
  return options;
}

export function InquiryForm({
  categoriesPath,
  imagePurpose,
  initial,
  bookings,
  submitLabel,
  onSubmit,
  onCancel,
}: {
  // 계정 종류마다 고를 수 있는 유형이 달라서 서버의 유형 목록을 읽는다
  categoriesPath: string;
  imagePurpose: ImagePurpose;
  initial?: Partial<InquiryFormValue>;
  // 예매자 문의만 관련 예매를 고른다. 주지 않으면 칸을 그리지 않는다
  bookings?: BookingOption[];
  submitLabel: string;
  onSubmit: (value: InquiryFormValue) => Promise<void>;
  onCancel?: () => void;
}) {
  // 유형 목록은 거의 바뀌지 않아서 한 번 읽은 값을 오래 쓴다.
  const categories = useApi<InquiryCategory[]>(categoriesPath, undefined, { staleMs: 10 * 60_000 });
  const [category, setCategory] = useState(initial?.category ?? "");
  const [title, setTitle] = useState(initial?.title ?? "");
  const [content, setContent] = useState(initial?.content ?? "");
  const [images, setImages] = useState<string[]>(initial?.images?.map((image) => image.url) ?? []);
  const [bookingId, setBookingId] = useState(initial?.bookingId ? String(initial.bookingId) : "");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      await onSubmit({
        category,
        title: title.trim(),
        content: content.trim(),
        images: images.map((url) => ({ url })),
        ...(bookings ? { bookingId: bookingId ? Number(bookingId) : null } : {}),
      });
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : "저장하지 못했습니다");
      setBusy(false);
    }
  }

  return (
    <form onSubmit={submit} className="card space-y-5 p-6">
      <div className="grid gap-5 sm:grid-cols-2">
        <label className="block">
          <span className="label">문의 유형</span>
          <select className="input" value={category} onChange={(e) => setCategory(e.target.value)} required>
            <option value="">{categories.loading ? "불러오는 중" : "선택하세요"}</option>
            {categories.data?.map((c) => (
              <option key={c.code} value={c.code}>
                {c.name}
              </option>
            ))}
          </select>
        </label>
        {bookings && (
          <label className="block">
            <span className="label">관련 예매 (선택)</span>
            <select className="input" value={bookingId} onChange={(e) => setBookingId(e.target.value)}>
              <option value="">고르지 않음</option>
              {bookings.map((b) => (
                <option key={b.bookingId} value={b.bookingId}>
                  {b.label}
                </option>
              ))}
            </select>
          </label>
        )}
      </div>
      <label className="block">
        <span className="label">제목</span>
        <input
          className="input"
          value={title}
          maxLength={INQUIRY_TITLE_MAX}
          onChange={(e) => setTitle(e.target.value)}
          required
        />
      </label>
      <label className="block">
        <span className="label">
          내용 <span className="font-normal text-muted">{content.length}/{INQUIRY_CONTENT_MAX}</span>
        </span>
        <textarea
          className="input h-48 py-3"
          value={content}
          maxLength={INQUIRY_CONTENT_MAX}
          onChange={(e) => setContent(e.target.value)}
          required
        />
      </label>
      <div>
        <span className="label">사진 (최대 {INQUIRY_IMAGE_MAX}장)</span>
        {images.length > 0 && (
          <ul className="mb-3 flex flex-wrap gap-3">
            {images.map((url, index) => (
              <li key={url} className="relative">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img src={url} alt={`첨부 사진 ${index + 1}`} className="h-28 w-[84px] rounded-xl border border-line object-cover" />
                <button
                  type="button"
                  aria-label={`첨부 사진 ${index + 1} 지우기`}
                  className="absolute -top-2 -right-2 flex size-6 items-center justify-center rounded-full bg-foreground text-white"
                  onClick={() => setImages(images.filter((_, i) => i !== index))}
                >
                  <X size={14} strokeWidth={2} />
                </button>
              </li>
            ))}
          </ul>
        )}
        {images.length < INQUIRY_IMAGE_MAX && (
          <ImageUpload key={images.length} value="" purpose={imagePurpose} label="사진" onChange={(url) => setImages([...images, url])} />
        )}
        <p className="mt-2 text-xs text-muted">
          올린 사진은 주소를 아는 사람이 볼 수 있습니다. 신분증·카드 번호처럼 개인정보가 담긴 사진은 올리지 마세요
        </p>
      </div>
      {message && (
        <p role="alert" className="text-sm text-accent-strong">
          {message}
        </p>
      )}
      <div className="flex justify-end gap-2">
        {onCancel && (
          <button type="button" className="btn" onClick={onCancel}>
            취소
          </button>
        )}
        <button type="submit" className="btn btn-primary" disabled={busy}>
          {busy ? "저장 중" : submitLabel}
        </button>
      </div>
    </form>
  );
}

// 문의 본문과 답변. 예매자·판매자·관리자 상세가 함께 쓴다.
export function InquiryBody({
  content,
  imageUrls,
  answer,
  answeredAt,
  emptyAnswerText = "아직 답변이 없습니다. 답변이 달리면 이 화면에서 확인할 수 있습니다",
}: {
  content: string;
  imageUrls: string[];
  answer: string | null;
  answeredAt: string | null;
  emptyAnswerText?: string;
}) {
  return (
    <>
      <div className="card p-6">
        <p className="leading-7 break-words whitespace-pre-line">{content}</p>
        {imageUrls.length > 0 && (
          <ul className="mt-5 flex flex-wrap gap-3">
            {imageUrls.map((url, index) => (
              <li key={url}>
                <a href={url} target="_blank" rel="noreferrer">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={url} alt={`첨부 사진 ${index + 1}`} loading="lazy" className="h-32 w-24 rounded-xl border border-line object-cover" />
                </a>
              </li>
            ))}
          </ul>
        )}
      </div>
      <section className="mt-6">
        <h2 className="mb-3 font-semibold">답변</h2>
        {answer ? (
          <div className="card border-l-4 border-l-[var(--ok)] p-6">
            <p className="leading-7 break-words whitespace-pre-line">{answer}</p>
            {answeredAt && <p className="mt-4 text-xs text-muted">{dateTimeText(answeredAt)} 답변</p>}
          </div>
        ) : (
          <p className="card p-6 text-sm text-muted">{emptyAnswerText}</p>
        )}
      </section>
    </>
  );
}
