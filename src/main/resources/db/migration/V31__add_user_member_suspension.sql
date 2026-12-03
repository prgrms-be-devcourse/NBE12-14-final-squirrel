-- 관리자의 회원 정지(ADM-21)와 해제(ADM-22). 정지 시각과 사유를 회원 행에 둔다. (감사 로그에만 남기면 목록에서 사유를 보려고 조인해야 한다)
-- 정지(SUSPENDED)면 두 값이 모두 있고, 아니면 모두 없어야 한다. 정지·해제하는 코드가 빠뜨려도 DB 가 막는 마지막 방어선이다.
-- 빈 문자열은 CHECK 로 막지 않는다. 사유가 비지 않았는지는 요청 DTO 가 검사한다. (V13 원칙)
-- 기존에 SUSPENDED 인 회원은 없다. (정지 기능이 없어서 값을 바꾸는 코드가 없었다)
ALTER TABLE user_member
    ADD COLUMN suspended_at   TIMESTAMP,
    ADD COLUMN suspend_reason VARCHAR(500);

ALTER TABLE user_member
    ADD CONSTRAINT ck_user_member_suspension CHECK (
        (status = 'SUSPENDED' AND suspended_at IS NOT NULL AND suspend_reason IS NOT NULL)
        OR (status <> 'SUSPENDED' AND suspended_at IS NULL AND suspend_reason IS NULL)
    );
