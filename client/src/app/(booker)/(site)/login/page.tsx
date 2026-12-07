import Link from "next/link";
import { LoginForm } from "@/components/login-form";

// 예매자 로그인. 판매자·관리자 로그인은 이 화면에 두지 않고 각자의 주소로 따로 둔다.
export default function LoginPage() {
  return (
    <LoginForm accountType="USER" title="로그인" sub="로그인하고 원하는 좌석을 예매하세요" home="/">
      <Link href="/forgot-password" className="hover:text-foreground">
        비밀번호 찾기
      </Link>
      <span aria-hidden className="h-3 w-px bg-line" />
      <span>
        계정이 없나요?{" "}
        <Link href="/signup" className="font-semibold text-accent-strong hover:underline">
          가입하기
        </Link>
      </span>
    </LoginForm>
  );
}
