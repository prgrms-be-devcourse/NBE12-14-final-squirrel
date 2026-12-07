import Link from "next/link";
import { LoginForm } from "@/components/login-form";

// 판매자 로그인. /seller/** 콘솔의 가드와 다른 곳에 두어야 로그인하기 전에도 열린다. (route group 이 달라서 가드가 씌워지지 않는다)
export default function SellerLoginPage() {
  return (
    <LoginForm accountType="SELLER" title="판매자 로그인" sub="공연 등록과 예매 관리를 시작하세요" home="/seller">
      <Link href="/forgot-password?type=seller" className="hover:text-foreground">
        비밀번호 찾기
      </Link>
      <span aria-hidden className="h-3 w-px bg-line" />
      <span>
        판매자로 등록하려면{" "}
        <Link href="/seller/signup" className="font-semibold text-accent-strong hover:underline">
          가입 신청
        </Link>
      </span>
    </LoginForm>
  );
}
