"use client";

import { useState } from "react";
import { ApiError, api, useApi } from "@/lib/api";
import { dateTimeText } from "@/lib/format";
import type { CommonGuide } from "@/lib/types";
import { ConsoleTitle, Panel } from "@/components/console";
import { ErrorBox, Loading } from "@/components/ui";

// 공통 안내 (ADM-17·18). 모든 공연 상세의 "관람 안내"에 공연별 안내와 함께 보인다.
// 일반 텍스트만 받고 줄바꿈은 그대로 보인다. 길이 2000자는 서버의 임시 정책과 같다.
const GUIDE_MAX = 2000;

export default function AdminGuidesPage() {
  const { data, error, loading, reload } = useApi<CommonGuide[]>("/api/v1/admin/common-guides");
  // 저장하면 편집기가 새 수정 시각으로 다시 만들어져서, 성공 문구는 편집기 밖(이 화면)에 둔다.
  const [saved, setSaved] = useState<string | null>(null);

  return (
    <>
      <ConsoleTitle title="공통 안내" sub="모든 공연 상세에 함께 보이는 예매·환불 안내입니다. 공연 상세는 서버 캐시 때문에 몇 초 뒤에 바뀝니다" />
      {loading && <Loading />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {saved && (
        <p role="status" className="mb-6 rounded-xl bg-[var(--ok-soft)] px-4 py-3 text-sm text-ok">
          {saved}
        </p>
      )}
      <div className="grid gap-6 xl:grid-cols-2">
        {data?.map((guide) => (
          <GuideEditor
            key={`${guide.type}-${guide.updatedAt ?? "new"}`}
            guide={guide}
            onSaved={() => {
              setSaved(`${guide.typeName}을(를) 저장했습니다`);
              reload();
            }}
          />
        ))}
      </div>
    </>
  );
}

function GuideEditor({ guide, onSaved }: { guide: CommonGuide; onSaved: () => void }) {
  const [content, setContent] = useState(guide.content ?? "");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ text: string; error: boolean } | null>(null);
  const changed = content.trim() !== (guide.content ?? "");

  async function save(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      await api(`/api/v1/admin/common-guides/${guide.type}`, { method: "PUT", body: { content: content.trim() } });
      onSaved();
    } catch (e) {
      setMessage({ text: e instanceof ApiError ? e.message : "저장하지 못했습니다", error: true });
      setBusy(false);
    }
  }

  return (
    <Panel
      title={guide.typeName}
      sub={guide.updatedAt ? `마지막 수정 ${dateTimeText(guide.updatedAt)}` : "아직 넣지 않았습니다. 넣기 전에는 공연 상세에 보이지 않습니다"}
    >
      <form onSubmit={save} className="space-y-3">
        <textarea
          className="input h-56 py-3"
          aria-label={`${guide.typeName} 내용`}
          value={content}
          maxLength={GUIDE_MAX}
          onChange={(e) => setContent(e.target.value)}
          required
        />
        <div className="flex items-center justify-between gap-3">
          <span className="text-xs text-muted">
            {content.length}/{GUIDE_MAX}
          </span>
          <button type="submit" className="btn btn-primary" disabled={busy || !changed || !content.trim()}>
            {busy ? "저장 중" : "저장"}
          </button>
        </div>
        {message && (
          <p role="alert" className={`text-sm ${message.error ? "text-accent-strong" : "text-ok"}`}>
            {message.text}
          </p>
        )}
      </form>
    </Panel>
  );
}
