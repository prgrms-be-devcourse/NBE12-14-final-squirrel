"use client";

import { ChevronLeft, ChevronRight } from "lucide-react";
import { useState } from "react";
import { GENRE_COLOR, GENRE_LABEL } from "@/lib/format";
import type { ApiError } from "@/lib/api";
import type { Genre } from "@/lib/types";
import { SpotArt } from "@/components/spot-art";

// 포스터가 없거나 불러오지 못하면 장르 색 단색 타일에 제목을 보여 준다.
// 색은 제목이 아니라 장르마다 하나로 고정해야 목록이 산만하지 않다.
export function Poster({
  title,
  genre,
  url,
  className = "",
}: {
  title: string;
  genre?: Genre;
  url: string | null;
  className?: string;
}) {
  const [failed, setFailed] = useState(false);

  if (url && !failed) {
    return (
      // eslint-disable-next-line @next/next/no-img-element
      <img
        src={url}
        alt={title}
        onError={() => setFailed(true)}
        className={`aspect-[3/4] w-full rounded-2xl object-cover ${className}`}
      />
    );
  }
  return (
    <div
      className={`flex aspect-[3/4] w-full flex-col justify-between rounded-2xl p-5 text-white ${className}`}
      style={{ backgroundColor: genre ? GENRE_COLOR[genre] : "#4b5060" }}
      role="img"
      aria-label={title}
    >
      <span className="text-xs font-medium text-white/80">{genre ? GENRE_LABEL[genre] : "공연"}</span>
      <span className="text-xl leading-snug font-semibold break-keep">{title}</span>
    </div>
  );
}

export function Loading({ label = "불러오는 중" }: { label?: string }) {
  return <p className="py-16 text-center text-sm text-muted">{label}</p>;
}

// 공연 카드 자리. 포스터 비율(3:4)과 글 두 줄을 그대로 잡아서 불러온 뒤에 화면이 밀리지 않는다.
function CardSkeleton() {
  return (
    <div aria-hidden>
      <div className="skeleton aspect-[3/4] w-full rounded-2xl" />
      <div className="skeleton mt-4 h-4 w-3/4 rounded" />
      <div className="skeleton mt-2 h-3 w-1/2 rounded" />
    </div>
  );
}

export function PosterGridSkeleton({ count = 8 }: { count?: number }) {
  return (
    <ul className="grid grid-cols-2 gap-x-5 gap-y-10 md:grid-cols-3 lg:grid-cols-4" aria-label="불러오는 중">
      {Array.from({ length: count }, (_, i) => (
        <li key={i}>
          <CardSkeleton />
        </li>
      ))}
    </ul>
  );
}

export function PosterRowSkeleton() {
  return (
    <ul className="no-scrollbar -mx-4 flex gap-5 overflow-hidden px-4 pb-2 sm:-mx-6 sm:px-6" aria-label="불러오는 중">
      {Array.from({ length: 5 }, (_, i) => (
        <li key={i} className="w-40 shrink-0 sm:w-52">
          <CardSkeleton />
        </li>
      ))}
    </ul>
  );
}

// 카드 목록(예매·문의) 자리
export function ListSkeleton({ rows = 4 }: { rows?: number }) {
  return (
    <ul className="space-y-3" aria-label="불러오는 중">
      {Array.from({ length: rows }, (_, i) => (
        <li key={i} className="skeleton h-24 rounded-2xl" />
      ))}
    </ul>
  );
}

export function Empty({ children, action }: { children: React.ReactNode; action?: React.ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-3 py-16 text-center text-sm text-muted">
      <SpotArt name="empty" className="size-14" />
      <p>{children}</p>
      {action && <div className="mt-2">{action}</div>}
    </div>
  );
}

// 로그인·가입·비밀번호 찾기 화면의 공통 카드. 로고·제목·설명을 카드 머리에 두어 화면마다 같은 모양으로 보이게 한다.
export function AuthCard({
  title,
  sub,
  wide = false,
  footer,
  children,
}: {
  title: string;
  sub?: React.ReactNode;
  // 가입처럼 입력칸이 많은 화면은 조금 넓게 쓴다
  wide?: boolean;
  footer?: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <div className={`mx-auto w-full ${wide ? "max-w-[520px]" : "max-w-[420px]"}`}>
      <div className="card p-7 shadow-[0_12px_40px_rgba(25,27,33,0.06)] sm:p-9">
        <div className="mb-8 text-center">
          <h1 className="text-2xl font-bold">{title}</h1>
          {sub && <p className="mt-2 text-sm leading-relaxed text-secondary">{sub}</p>}
        </div>
        {children}
      </div>
      {footer && (
        <div className="mt-6 flex flex-wrap items-center justify-center gap-x-3 gap-y-2 text-sm text-muted">
          {footer}
        </div>
      )}
    </div>
  );
}

// 긴 입력 화면(가입 등)을 "계정 정보 / 본인 정보 / 약관"처럼 묶는 구역. 첫 구역 위에는 선을 긋지 않는다.
export function FormSection({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="space-y-4 border-t border-line pt-6 first:border-t-0 first:pt-0">
      <h2 className="text-sm font-semibold text-foreground">{title}</h2>
      {children}
    </section>
  );
}

export function ErrorBox({ error, onRetry }: { error: ApiError; onRetry?: () => void }) {
  return (
    <div className="rounded-xl border border-accent/30 bg-accent-soft px-4 py-3 text-sm text-accent-strong">
      <p>{error.message}</p>
      {onRetry && (
        <button type="button" onClick={onRetry} className="mt-2 underline">
          다시 시도
        </button>
      )}
    </div>
  );
}

export function Pagination({
  page,
  totalPages,
  onChange,
}: {
  page: number;
  totalPages: number;
  onChange: (page: number) => void;
}) {
  if (totalPages <= 1) return null;
  return (
    <div className="mt-10 flex items-center justify-center gap-4 text-sm">
      <button
        type="button"
        className="btn rounded-full"
        disabled={page === 0}
        onClick={() => onChange(page - 1)}
        aria-label="이전 페이지"
      >
        <ChevronLeft size={16} strokeWidth={1.5} />
      </button>
      <span className="text-secondary">
        {page + 1} / {totalPages}
      </span>
      <button
        type="button"
        className="btn rounded-full"
        disabled={page + 1 >= totalPages}
        onClick={() => onChange(page + 1)}
        aria-label="다음 페이지"
      >
        <ChevronRight size={16} strokeWidth={1.5} />
      </button>
    </div>
  );
}

export function PageTitle({ title, sub }: { title: string; sub?: string }) {
  return (
    <div className="mb-8">
      <h1 className="text-3xl leading-tight font-semibold">{title}</h1>
      {sub && <p className="mt-2 text-secondary">{sub}</p>}
    </div>
  );
}
