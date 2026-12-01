#!/usr/bin/env bash
# 시험 사이 초기화. 예매·결제·점유를 비우고(DB), 대기열·락·Mock 결제 기록 키를 지운다(Redis 1번 칸). (deploy-loadtest.sh 가 이미지에서 꺼내 놓는다)
#   사용법: ./reset.sh
# 로그인 세션 키(tickting:session:*)는 지우지 않는다. 지우면 미리 만들어 둔 세션이 모두 사라져 다시 로그인해야 한다.
# 그래서 Redis 1번 칸을 통째로 비우는 FLUSHDB 를 쓰지 않는다. (FLUSHALL 은 서비스의 0번 칸까지 지운다)
# .env 에 LOADTEST_REDIS_HOST 가 있으면 앱이 그 Redis(ElastiCache)를 쓰므로 거기서 지운다. 없으면 서버의 redis 컨테이너다.
#   (옛 컨테이너만 비우면 오류 없이 지나가고, 이전 시험의 대기열·락 키가 남아 다음 결과가 오염된다)
set -euo pipefail
cd "${DEPLOY_DIR:-/opt/tickting}"

./psql.sh loadtest < sql/30_reset.sql

RHOST="$(grep -m1 '^LOADTEST_REDIS_HOST=' .env | cut -d= -f2- || true)"
CLEAN='
	for p in "tickting:lock:*" "tickting:queue:*" "mock:toss:*"; do
		redis-cli $RC -n 1 --scan --pattern "$p" | xargs -r redis-cli $RC -n 1 del > /dev/null
	done
	echo "Redis 1번 칸 남은 키: $(redis-cli $RC -n 1 dbsize) (세션 키는 그대로)"'

if [[ -n "$RHOST" ]]; then
	# 서버에 이미 있는 redis 이미지(compose.prod.yaml 이 쓰는 것)로 redis-cli 만 잠깐 실행한다.
	docker run --rm -e RC="-h $RHOST" redis:7-alpine sh -c "$CLEAN"
else
	docker compose -f compose.prod.yaml exec -T -e RC="" redis sh -c "$CLEAN"
fi
