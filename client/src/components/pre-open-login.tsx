"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { loginHref, useAccount } from "@/lib/auth";

// 오픈 순간에는 로그인이 서버 CPU 를 가장 많이 쓴다. (비밀번호 해시 한 번이 약 60ms 라서 오픈 때 로그인이 몰리면 일부가 거절된다)
// 그래서 오픈 전에 로그인해 두게 안내하고, 로그인한 사람은 세션이 만료되지 않게 5분마다 내 정보를 한 번 읽는다.
// 세션은 마지막 요청 뒤 30분이 지나면 풀리는데, 이 호출이 그 시간을 계속 늘린다. (서버는 그대로)
const KEEP_ALIVE_MS = 5 * 60 * 1000;

export function PreOpenLogin({ saleOpenAt }: { saleOpenAt: string }) {
  const account = useAccount();
  // 미리 로그인하고 이 공연 상세로 돌아오게 한다
  const pathname = usePathname();
  const [upcoming, setUpcoming] = useState(false);

  useEffect(() => {
    const open = new Date(saleOpenAt).getTime();
    const check = () => setUpcoming(Date.now() < open);
    check();
    const timer = window.setInterval(check, 30_000);
    return () => window.clearInterval(timer);
  }, [saleOpenAt]);

  const loggedIn = account?.accountType === "USER";

  useEffect(() => {
    if (!upcoming || !loggedIn) return;
    const timer = window.setInterval(() => {
      // 응답은 쓰지 않는다. 실패해도(401 등) 조용히 넘기고, 세션이 풀렸으면 오픈 때 로그인 화면으로 간다.
      void api("/api/v1/users/me").catch(() => undefined);
    }, KEEP_ALIVE_MS);
    return () => window.clearInterval(timer);
  }, [upcoming, loggedIn]);

  if (!upcoming || account === undefined) return null;

  if (loggedIn) {
    return (
      <p className="rounded-lg border border-line bg-surface px-4 py-3 text-sm text-secondary">
        오픈 전에 로그인해 두었습니다. 이 화면을 열어 두면 로그인이 유지됩니다.
      </p>
    );
  }
  return (
    <p className="rounded-lg border border-line bg-surface px-4 py-3 text-sm text-secondary">
      오픈 시각에는 접속자가 많아 로그인이 느릴 수 있습니다.{" "}
      <Link href={loginHref(pathname)} className="font-medium underline">
        지금 미리 로그인
      </Link>
      해 두세요.
    </p>
  );
}
