"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { ApiError, api } from "@/lib/api";
import type { PasswordResetSent } from "@/lib/types";
import { AuthCard } from "@/components/ui";

// 비밀번호 찾기 요청. 같은 이메일이 예매자·판매자 양쪽에 있을 수 있어서 종류를 여기서 고른다. (api-spec AUTH-19·20)
// 200 은 "접수했다"는 뜻이지 메일이 도착했다는 뜻이 아니다.
const TABS = [
  { label: "예매자", path: "users" },
  { label: "판매자", path: "sellers" },
];

export default function ForgotPasswordPage() {
  // 판매자 로그인 화면에서 왔으면(?type=seller) 판매자 탭으로 시작한다.
  const initialTab = useSearchParams().get("type") === "seller" ? TABS[1] : TABS[0];
  const [tab, setTab] = useState(initialTab);
  const [email, setEmail] = useState("");
  const [sent, setSent] = useState<PasswordResetSent | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    if (!sent) return;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [sent]);

  const resendIn = sent ? Math.max(0, Math.ceil((new Date(sent.resendAvailableAt).getTime() - now) / 1000)) : 0;

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      const result = await api<PasswordResetSent>(`/api/v1/auth/${tab.path}/password-reset/request`, {
        method: "POST",
        body: { email: email.trim() },
      });
      setNow(Date.now());
      setSent(result);
    } catch (error) {
      if (error instanceof ApiError && error.code === "AUTH308") {
        setMessage(`${error.message} 계정 종류와 이메일을 확인해 주세요`);
      } else if (error instanceof ApiError && error.code === "AUTH302") {
        setMessage("잠시 후 다시 보낼 수 있습니다");
      } else if (error instanceof ApiError && error.code === "AUTH303") {
        setMessage("오늘은 더 보낼 수 없습니다. 내일 다시 시도해 주세요");
      } else if (error instanceof ApiError && error.code === "AUTH304") {
        setMessage("요청이 많습니다. 잠시 후 다시 시도해 주세요");
      } else {
        setMessage(error instanceof ApiError ? error.message : "메일을 보내지 못했습니다");
      }
    } finally {
      setBusy(false);
    }
  }

  function chooseTab(next: (typeof TABS)[number]) {
    setTab(next);
    setEmail("");
    setSent(null);
    setMessage(null);
  }

  return (
    <AuthCard
     
      title="비밀번호 찾기"
      sub="가입한 이메일로 비밀번호를 다시 정하는 링크를 보내 드립니다"
      footer={
        <Link href={tab.path === "sellers" ? "/seller/login" : "/login"} className="hover:text-foreground">
          로그인으로 돌아가기
        </Link>
      }
    >
      {/* 예매자·판매자 계정 고르기 */}
      <div className="mb-6 flex rounded-xl bg-raised p-1">
        {TABS.map((t) => (
          <button
            key={t.path}
            type="button"
            onClick={() => chooseTab(t)}
            className={`h-10 flex-1 rounded-lg text-sm font-medium transition-colors duration-150 ${
              tab.path === t.path
                ? "bg-surface text-foreground shadow-[0_1px_2px_rgba(25,27,33,0.08)]"
                : "text-secondary hover:text-foreground"
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>
      <form onSubmit={submit} className="space-y-4">
        <div>
          <label className="label" htmlFor="email">
            가입한 이메일
          </label>
          <input
            id="email"
            type="email"
            autoComplete="email"
            className="input h-12"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            required
          />
        </div>
        {sent && (
          <div role="status" className="space-y-1 rounded-xl bg-[var(--ok-soft)] px-4 py-3 text-sm text-ok">
            <p>{sent.email}로 재설정 링크를 보냈습니다. 링크는 15분 동안 유효합니다</p>
            <p className="text-xs">메일이 오지 않으면 스팸함을 확인하고, 60초 뒤 다시 받아 주세요</p>
          </div>
        )}
        {message && (
          <p role="alert" className="text-sm text-accent-strong">
            {message}
          </p>
        )}
        <button type="submit" className="btn btn-primary btn-lg mt-2 w-full" disabled={busy || resendIn > 0}>
          {busy ? "보내는 중" : resendIn > 0 ? `${resendIn}초 후 다시 받기` : sent ? "다시 받기" : "재설정 링크 받기"}
        </button>
      </form>
    </AuthCard>
  );
}
