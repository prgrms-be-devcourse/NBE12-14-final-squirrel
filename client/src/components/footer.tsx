"use client";

import Link from "next/link";
import { useAccount } from "@/lib/auth";
import { Logo } from "@/components/logo";

export function Footer() {
  const account = useAccount();
  return (
    <footer className="border-t border-line bg-deep">
      <div className="mx-auto grid max-w-[1248px] gap-8 px-4 py-12 text-sm sm:grid-cols-[1fr_auto_auto] sm:px-6">
        <div>
          <Logo size="sm" />
          <p className="mt-4 max-w-sm text-secondary">
            좌석을 직접 고르고, 7분 안에 결제하고, 공연일까지 남은 기간에 따라 수수료를 내고 취소하는 공연 예매 서비스입니다.
          </p>
        </div>
        <nav className="space-y-2">
          <p className="text-muted">공연</p>
          <Link href="/performances" className="block text-secondary hover:text-foreground">
            전체 공연
          </Link>
          <Link href="/performances?genre=CONCERT" className="block text-secondary hover:text-foreground">
            콘서트
          </Link>
          <Link href="/performances?genre=MUSICAL" className="block text-secondary hover:text-foreground">
            뮤지컬
          </Link>
        </nav>
        <nav className="space-y-2">
          <p className="text-muted">내 계정</p>
          <Link href="/bookings" className="block text-secondary hover:text-foreground">
            내 예매
          </Link>
          <Link href="/me" className="block text-secondary hover:text-foreground">
            내 정보
          </Link>
          {/* 로그인 여부를 읽기 전(undefined)에도 숨겨서 로그인한 사람에게 잠깐 보였다 사라지지 않게 한다 */}
          {account === null && (
            <Link href="/login" className="block text-secondary hover:text-foreground">
              로그인
            </Link>
          )}
          <Link href="/seller/login" className="block text-secondary hover:text-foreground">
            판매자 센터
          </Link>
        </nav>
      </div>
      <div className="space-y-1 border-t border-line px-4 py-6 text-center text-xs text-muted">
        <p>tickting · 취업 포트폴리오 프로젝트</p>
        {/* 시연 공연 일부의 정보·포스터를 공공누리 제1유형(출처표시) 데이터에서 가져와서 출처를 밝힌다 */}
        <p>
          공연 정보 출처:{" "}
          <a
            href="https://data.seoul.go.kr/dataList/OA-15486/S/1/datasetView.do"
            target="_blank"
            rel="noreferrer"
            className="underline underline-offset-2 hover:text-foreground"
          >
            서울특별시 서울 열린데이터광장 「서울시 문화행사 정보」
          </a>{" "}
          · 공공누리 제1유형
        </p>
      </div>
    </footer>
  );
}
