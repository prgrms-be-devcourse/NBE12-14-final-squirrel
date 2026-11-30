-- 사용자 비밀번호 해시(pgcrypto)와 느린 쿼리 확인(pg_stat_statements)에 쓴다.
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;
