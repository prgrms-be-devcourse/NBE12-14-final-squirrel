#!/usr/bin/env bash
# EC2 에서 RDS 에 psql 로 접속한다. 서버에 psql 을 설치하지 않고 postgres 이미지를 잠깐 쓴다.
#   사용법: ./psql.sh <DB이름> [psql 옵션]      SQL 은 표준 입력으로 넣는다.
#   예)     ./psql.sh postgres -c "CREATE DATABASE loadtest"
#           ./psql.sh loadtest < sql/07_seller.sql
# 접속 정보는 서버의 .env 에서 읽는다. 비밀번호는 명령줄(ps)에 보이지 않게 환경변수로만 넘긴다.
# 서버 디스크가 작아서(16GB) 다 쓴 뒤 `docker rmi postgres:17` 로 이미지를 지운다.
set -euo pipefail
cd "${DEPLOY_DIR:-/opt/tickting}"

env_val() { grep -m1 "^$1=" .env | cut -d= -f2-; }
URL=$(env_val SPRING_DATASOURCE_URL)
DB_USER=$(env_val SPRING_DATASOURCE_USERNAME)
export PGPASSWORD
PGPASSWORD=$(env_val SPRING_DATASOURCE_PASSWORD)
[[ -n "$URL" && -n "$DB_USER" && -n "$PGPASSWORD" ]] || { echo ".env 에서 SPRING_DATASOURCE_* 값을 읽지 못했습니다."; exit 1; }

HOST=$(echo "$URL" | sed -E 's#^jdbc:postgresql://([^:/?]+).*#\1#')
PORT=$(echo "$URL" | sed -nE 's#^jdbc:postgresql://[^:/?]+:([0-9]+).*#\1#p')
DB="${1:?DB 이름을 주세요 (예: loadtest)}"; shift

exec docker run --rm -i -e PGPASSWORD -e PGSSLMODE=require postgres:17 \
	psql -h "$HOST" -p "${PORT:-5432}" -U "$DB_USER" -d "$DB" -v ON_ERROR_STOP=1 "$@"
