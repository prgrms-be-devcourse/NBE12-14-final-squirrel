"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { ApiError, api } from "@/lib/api";
import type { SellerInvitationAccepted, SellerInvitationValidity } from "@/lib/types";
import { Loading } from "@/components/ui";

// 담당자 초대 메일의 링크({프론트 주소}/seller/invitation#token=…)가 여는 화면. (AUTH-24·25)
// 비밀번호 재설정과 같이 토큰은 # 뒤로 와서 서버 로그에 남지 않고, 읽은 뒤 주소창에서 지운다.
// 확인(validate)은 토큰을 쓰지 않아서 메일 미리보기가 링크를 열어도 링크가 죽지 않는다.

type Phase =
  | { kind: "checking" }
  | { kind: "invalid" }
  | { kind: "form"; token: string; email: string; companyName: string }
  | { kind: "done"; result: SellerInvitationAccepted };

const EMPTY = { password: "", passwordConfirm: "", name: "", phone: "" };

export default function SellerInvitationPage() {
  const [phase, setPhase] = useState<Phase>({ kind: "checking" });
  const [form, setForm] = useState(EMPTY);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  // 개발 모드는 효과를 두 번 돌린다. 첫 번째에서 주소창의 토큰을 지우므로 처음 읽은 값을 둔다.
  const tokenRef = useRef<string | null | undefined>(undefined);

  useEffect(() => {
    let cancelled = false;
    async function check() {
      if (tokenRef.current === undefined) {
        tokenRef.current = new URLSearchParams(window.location.hash.replace(/^#/, "")).get("token");
        window.history.replaceState(null, "", window.location.pathname);
      }
      const token = tokenRef.current;
      if (!token) {
        setPhase({ kind: "invalid" });
        return;
      }
      try {
        const result = await api<SellerInvitationValidity>("/api/v1/auth/sellers/invitations/validate", {
          method: "POST",
          body: { token },
        });
        if (cancelled) return;
        setPhase(
          result.valid && result.email && result.companyName
            ? { kind: "form", token, email: result.email, companyName: result.companyName }
            : { kind: "invalid" },
        );
      } catch {
        if (!cancelled) setPhase({ kind: "invalid" });
      }
    }
    void check();
    return () => {
      cancelled = true;
    };
  }, []);

  const set = (key: keyof typeof EMPTY) => (e: React.ChangeEvent<HTMLInputElement>) => setForm({ ...form, [key]: e.target.value });

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    if (phase.kind !== "form") return;
    if (form.password !== form.passwordConfirm) {
      setMessage("비밀번호와 비밀번호 확인이 다릅니다");
      return;
    }
    setBusy(true);
    setMessage(null);
    try {
      const result = await api<SellerInvitationAccepted>("/api/v1/auth/sellers/invitations/accept", {
        method: "POST",
        body: { token: phase.token, ...form, name: form.name.trim() },
      });
      // 비밀번호가 화면 상태에 남지 않게 지운다
      setForm(EMPTY);
      setPhase({ kind: "done", result });
    } catch (e) {
      if (e instanceof ApiError && e.code === "SELLER008") {
        setPhase({ kind: "invalid" });
        return;
      }
      setMessage(e instanceof ApiError ? e.message : "가입하지 못했습니다");
    } finally {
      setBusy(false);
    }
  }

  if (phase.kind === "checking") return <Loading label="초대 링크를 확인하는 중" />;

  if (phase.kind === "invalid") {
    return (
      <div className="card space-y-4 p-8 text-center">
        <h1 className="text-xl font-semibold">쓸 수 없는 초대 링크입니다</h1>
        <p className="text-sm text-secondary">
          만료되었거나 이미 사용했거나, 다시 초대해서 예전 링크가 된 경우입니다. 대표에게 다시 초대를 요청해 주세요
        </p>
        <Link href="/seller/login" className="btn">
          로그인 화면으로
        </Link>
      </div>
    );
  }

  if (phase.kind === "done") {
    return (
      <div className="card space-y-4 p-8 text-center">
        <h1 className="text-xl font-semibold">담당자 가입을 마쳤습니다</h1>
        <p className="text-sm text-secondary">
          {phase.result.companyName}의 담당자로 {phase.result.reactivated ? "예전 계정을 다시 사용합니다" : "계정이 만들어졌습니다"}.{" "}
          {phase.result.email}로 로그인하세요
        </p>
        <Link href="/seller/login" className="btn btn-primary">
          로그인하기
        </Link>
      </div>
    );
  }

  return (
    <>
      <h1 className="mb-2 text-3xl font-semibold">담당자 가입</h1>
      <p className="mb-8 text-sm text-secondary">
        {phase.companyName}에서 초대했습니다. 이름과 비밀번호를 정하면 바로 로그인할 수 있습니다
      </p>
      <form onSubmit={submit} className="card space-y-4 p-6">
        <div>
          <span className="label">로그인 이메일</span>
          <p className="input flex items-center bg-raised text-secondary">{phase.email}</p>
        </div>
        <div>
          <label className="label" htmlFor="password">
            비밀번호 (8~25자, 영문·숫자·특수문자)
          </label>
          <input id="password" type="password" autoComplete="new-password" className="input" value={form.password} onChange={set("password")} required />
        </div>
        <div>
          <label className="label" htmlFor="passwordConfirm">
            비밀번호 확인
          </label>
          <input
            id="passwordConfirm"
            type="password"
            autoComplete="new-password"
            className="input"
            value={form.passwordConfirm}
            onChange={set("passwordConfirm")}
            required
          />
        </div>
        <div>
          <label className="label" htmlFor="name">
            이름
          </label>
          <input id="name" className="input" maxLength={50} value={form.name} onChange={set("name")} required />
        </div>
        <div>
          <label className="label" htmlFor="phone">
            휴대폰 (하이픈 없이)
          </label>
          <input id="phone" className="input" inputMode="tel" placeholder="01012345678" value={form.phone} onChange={set("phone")} required />
        </div>
        {message && (
          <p role="alert" className="text-sm text-accent-strong">
            {message}
          </p>
        )}
        <button type="submit" className="btn btn-primary btn-lg w-full" disabled={busy}>
          {busy ? "가입 중" : "가입하기"}
        </button>
      </form>
    </>
  );
}
