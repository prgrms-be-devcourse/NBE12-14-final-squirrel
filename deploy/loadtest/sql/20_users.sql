-- 테스트 예매자를 만든다. 사용법: psql -v users=5000 -v pw=비밀번호 -f 20_users.sql
-- 같은 비밀번호라 BCrypt 해시를 한 번만 계산해서 모두 같은 값을 쓴다. (사용자마다 계산하면 5,000명에 수 분이 걸린다)
-- 이미 있는 사용자(같은 이메일)는 건너뛴다. 상태·형식은 가입 API 가 만드는 행과 같게 맞춘다.
INSERT INTO user_member (email, password, name, nickname, phone, status, email_verified_at, created_at, updated_at)
SELECT 'load' || n || '@loadtest.local',
       (SELECT crypt(:'pw', gen_salt('bf', 10))),
       '부하' || n,
       'load' || n,
       '010' || lpad(n::text, 8, '0'),
       'ACTIVE', NOW(),
       NOW(), NOW()
FROM generate_series(1, :users) AS n
WHERE NOT EXISTS (SELECT 1 FROM user_member u WHERE u.email = 'load' || n || '@loadtest.local');

SELECT COUNT(*) AS load_users FROM user_member WHERE email LIKE 'load%@loadtest.local';
