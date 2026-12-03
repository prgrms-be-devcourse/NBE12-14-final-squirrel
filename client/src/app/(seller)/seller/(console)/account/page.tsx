"use client";

import { useState } from "react";
import { ApiError, api, useApi } from "@/lib/api";
import { useAccount } from "@/lib/auth";
import { dateTimeText } from "@/lib/format";
import type { SellerMember } from "@/lib/types";
import { ConsoleTitle, Panel } from "@/components/console";
import { PasswordChangeForm } from "@/components/password-change-form";
import { ErrorBox, Loading } from "@/components/ui";

// 판매자 내 정보 (AUTH-31·32). 이름은 가입한 뒤 바꾸지 않는다.
// 휴대폰은 대표만 직접 바꾸고, 담당자 번호는 대표가 담당자 화면에서 바꾼다. 막는 것은 서버(@PreAuthorize)다.
export default function SellerAccountPage() {
  const account = useAccount();
  const owner = account?.role === "OWNER";
  const { data: me, error, loading, reload } = useApi<SellerMember>("/api/v1/seller/me");
  const [editing, setEditing] = useState(false);
  const [phone, setPhone] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ text: string; error: boolean } | null>(null);

  async function save(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      await api("/api/v1/seller/me", { method: "PATCH", body: { phone } });
      setEditing(false);
      setMessage({ text: "휴대폰 번호를 바꿨습니다", error: false });
      reload();
    } catch (e) {
      setMessage({ text: e instanceof ApiError ? e.message : "저장하지 못했습니다", error: true });
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="max-w-xl space-y-6">
      <ConsoleTitle title="내 계정" />
      <Panel
        title="내 정보"
        sub={owner ? undefined : "휴대폰 번호는 대표가 담당자 화면에서 바꿀 수 있습니다"}
        actions={
          owner &&
          me &&
          !editing && (
            <button
              type="button"
              className="btn"
              onClick={() => {
                setPhone(me.phone);
                setMessage(null);
                setEditing(true);
              }}
            >
              휴대폰 변경
            </button>
          )
        }
      >
        {loading && <Loading />}
        {error && <ErrorBox error={error} onRetry={reload} />}
        {message && (
          <p
            role="status"
            className={`mb-4 rounded-xl px-4 py-3 text-sm ${message.error ? "bg-accent-soft text-accent-strong" : "bg-[var(--ok-soft)] text-ok"}`}
          >
            {message.text}
          </p>
        )}
        {me && (
          <dl className="grid grid-cols-[96px_1fr] gap-x-4 gap-y-3 text-sm">
            <dt className="text-muted">이메일</dt>
            <dd>{me.email}</dd>
            <dt className="text-muted">이름</dt>
            <dd>{me.name}</dd>
            <dt className="text-muted">역할</dt>
            <dd>{me.role === "OWNER" ? "대표" : "담당자"}</dd>
            <dt className="text-muted">휴대폰</dt>
            <dd>
              {editing ? (
                <form onSubmit={save} className="flex flex-wrap gap-2">
                  <input
                    className="input min-w-0 flex-1"
                    inputMode="tel"
                    placeholder="01012345678"
                    aria-label="새 휴대폰 번호 (하이픈 없이)"
                    value={phone}
                    onChange={(e) => setPhone(e.target.value)}
                    required
                  />
                  <button type="button" className="btn" onClick={() => setEditing(false)}>
                    취소
                  </button>
                  <button type="submit" className="btn btn-primary" disabled={busy}>
                    저장
                  </button>
                </form>
              ) : (
                me.phone
              )}
            </dd>
            <dt className="text-muted">가입</dt>
            <dd>{dateTimeText(me.createdAt)}</dd>
          </dl>
        )}
      </Panel>
      <Panel title="비밀번호 변경">
        <PasswordChangeForm endpoint="/api/v1/seller/me/password" onSubmit={() => setMessage(null)} />
      </Panel>
    </div>
  );
}
