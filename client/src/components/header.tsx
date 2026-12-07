"use client";

import { CalendarClock, MessageCircle, Search, Ticket, User } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { Fragment, useState } from "react";
import { api } from "@/lib/api";
import { clearAccount, loginHref, useAccount } from "@/lib/auth";
import { GENRE_LABEL } from "@/lib/format";
import { Logo } from "@/components/logo";
import type { Genre } from "@/lib/types";

// 메인의 장르 바로가기와 같은 순서·같은 목록을 쓴다
const TAB_GENRES: Genre[] = ["CONCERT", "MUSICAL", "PLAY", "CLASSIC", "ETC"];

// 메뉴 줄 오른쪽 바로가기. 목록 화면의 판매 상태 필터로 바로 들어간다
const QUICK_LINKS = [
  { saleStatus: "UPCOMING", label: "오픈 예정", icon: CalendarClock },
  { saleStatus: "ON_SALE", label: "지금 예매 중", icon: Ticket },
] as const;

export function Header() {
  const account = useAccount();
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const [keyword, setKeyword] = useState(searchParams.get("keyword") ?? "");
  const [searchOpen, setSearchOpen] = useState(false);

  const genre = searchParams.get("genre");
  const saleStatus = searchParams.get("saleStatus");
  const onList = pathname === "/performances";

  // 이 머리글은 예매자 화면 전용이다. 판매자·관리자는 루트 레이아웃이 달라서 (seller)·(admin) 쪽 상단 바를 쓴다.
  async function logout() {
    try {
      await api("/api/v2/auth/logout", { method: "POST" });
    } finally {
      clearAccount();
      router.push("/");
    }
  }

  function search(event: React.FormEvent) {
    event.preventDefault();
    const text = keyword.trim();
    setSearchOpen(false);
    router.push(text ? `/performances?keyword=${encodeURIComponent(text)}` : "/performances");
  }

  const tabs: { href: string; label: string; active: boolean }[] = [
    { href: "/", label: "홈", active: pathname === "/" },
    { href: "/performances", label: "전체 공연", active: onList && !genre && !saleStatus },
    ...TAB_GENRES.map((g) => ({
      href: `/performances?genre=${g}`,
      label: GENRE_LABEL[g],
      active: onList && genre === g,
    })),
  ];

  const iconLink =
    "flex flex-col items-center gap-1 text-xs text-secondary transition-colors duration-150 hover:text-foreground";

  return (
    <header className="sticky top-0 z-20 border-b border-line bg-background/95 backdrop-blur">
      <div className="mx-auto flex max-w-[1248px] flex-wrap items-center gap-x-4 px-4 sm:h-20 sm:flex-nowrap sm:gap-8 sm:px-6">
        <Link href="/" aria-label="tickting 홈" className="shrink-0">
          <Logo />
        </Link>

        {/* 검색이 공연을 찾는 첫 길이라, 흰 바탕 위에서 묻히지 않게 연한 빨강 테두리와 버튼으로 드러낸다.
            좁은 화면은 머리글이 높아지지 않게 돋보기로 접어 두고, 펼치면 로고 아래 한 줄을 다 쓴다 */}
        <form
          onSubmit={search}
          className={`relative order-last mb-3 w-full sm:order-none sm:mb-0 sm:block sm:w-auto sm:max-w-xl sm:flex-1 ${searchOpen ? "block" : "hidden"}`}
        >
          <input
            className="input h-12 rounded-full border-2 border-[#e5674f] pr-16 pl-6 focus:border-accent focus:outline-none"
            placeholder="공연 제목이나 출연진을 검색하세요"
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            aria-label="공연 검색"
          />
          <button
            type="submit"
            aria-label="검색"
            className="absolute top-1/2 right-1.5 flex size-9 -translate-y-1/2 items-center justify-center rounded-full bg-[#e5674f] text-white transition-colors duration-150 hover:bg-accent"
          >
            <Search size={18} strokeWidth={2.2} />
          </button>
        </form>

        {/* 좁은 화면은 로그인하면 아이콘이 늘어 로고와 한 줄에 안 들어가서, 글자를 숨기고 간격을 줄인다 */}
        <div className="ml-auto flex h-16 items-center gap-3.5 text-sm sm:h-auto sm:gap-5">
          <button
            type="button"
            onClick={() => setSearchOpen((open) => !open)}
            aria-label="공연 검색 열기"
            aria-expanded={searchOpen}
            className="text-secondary transition-colors duration-150 hover:text-foreground sm:hidden"
          >
            <Search size={22} strokeWidth={1.8} />
          </button>
          {account?.accountType === "USER" && (
            <>
              <Link href="/bookings" className={iconLink} aria-label="내 예매">
                <Ticket size={20} strokeWidth={1.5} />
                <span className="hidden sm:inline">내 예매</span>
              </Link>
              <Link href="/inquiries" className={iconLink} aria-label="문의">
                <MessageCircle size={20} strokeWidth={1.5} />
                <span className="hidden sm:inline">문의</span>
              </Link>
              <Link href="/me" className={iconLink} aria-label="마이">
                <User size={20} strokeWidth={1.5} />
                <span className="hidden sm:inline">마이</span>
              </Link>
            </>
          )}
          {account === undefined ? null : account ? (
            <button
              type="button"
              onClick={logout}
              className="text-secondary transition-colors duration-150 hover:text-foreground"
            >
              로그아웃
            </button>
          ) : (
            <>
              <Link
                href={loginHref(`${pathname}${searchParams.size ? `?${searchParams.toString()}` : ""}`)}
                className="text-secondary transition-colors duration-150 hover:text-foreground"
              >
                로그인
              </Link>
              <Link href="/signup" className="btn btn-dark rounded-full">
                가입
              </Link>
            </>
          )}
        </div>
      </div>

      <nav
        className="mx-auto flex max-w-[1248px] items-center justify-between gap-6 overflow-x-auto px-4 no-scrollbar sm:px-6"
        aria-label="공연 메뉴"
      >
        <ul className="flex items-center gap-5 text-base font-semibold sm:gap-7">
          {tabs.map((tab, i) => (
            <Fragment key={tab.href}>
              {/* 홈과 장르 메뉴를 나눠 장르가 한 묶음으로 읽히게 한다 */}
              {i === 1 && <li aria-hidden className="h-3.5 w-px bg-[rgba(25,27,33,0.15)]" />}
              <li>
                <Link
                  href={tab.href}
                  aria-current={tab.active ? "page" : undefined}
                  className={`relative block py-3.5 whitespace-nowrap transition-colors duration-150 after:absolute after:inset-x-0 after:bottom-0 after:h-[3px] after:rounded-full ${
                    tab.active ? "text-foreground after:bg-accent" : "text-secondary hover:text-foreground"
                  }`}
                >
                  {tab.label}
                </Link>
              </li>
            </Fragment>
          ))}
        </ul>
        {/* 장르 메뉴와 한 줄에 다 들어가는 넓은 화면에서만 보인다. 좁으면 줄이 옆으로 넘쳐 버튼이 잘려 보인다 */}
        <ul className="hidden shrink-0 items-center gap-2 lg:flex">
          {QUICK_LINKS.map(({ saleStatus: value, label, icon: Icon }) => {
            const active = onList && saleStatus === value;
            return (
              <li key={value}>
                <Link
                  href={`/performances?saleStatus=${value}`}
                  aria-current={active ? "page" : undefined}
                  className={`inline-flex h-8 items-center gap-1.5 rounded-full px-3.5 text-sm font-medium transition-colors duration-150 ${
                    active ? "bg-accent-soft text-accent-strong" : "bg-deep text-secondary hover:text-foreground"
                  }`}
                >
                  <Icon size={15} strokeWidth={1.8} />
                  {label}
                </Link>
              </li>
            );
          })}
        </ul>
      </nav>
    </header>
  );
}
