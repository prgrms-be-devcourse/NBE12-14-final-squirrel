#!/bin/sh
# "끝남" 표시가 있는 로그인 세션만 Redis 에서 지운다. 표시가 없는 세션은 지우지 않아서, 로그인해 있는 사람은 다시 로그인하지 않는다.
#
# 언제: 세션 끝남 표시를 모르는 이전 버전으로 앱을 되돌릴 때. (deploy.sh 가 자동으로 되돌렸을 때도 포함)
#       이전 버전은 표시를 몰라서 로그아웃·비밀번호 변경·재설정으로 끝난 세션이 다시 통한다.
#
# 순서: 앱을 모두 멈춘다 → 이 스크립트 → 이전 버전을 띄운다. 끝난 세션이 통하는 틈이 없고, 요청이 쓰고 있는 키를 지우지 않는다.
#       (처리 중인 요청의 세션 키를 지우면 필수 값이 빠진 세션이 생길 수 있다. 전체 절차는 doc/seller-progress.md "세션 롤백 절차")
#
# 사용법: sh delete-ended-sessions.sh --dry-run   지울 개수만 센다 (아무것도 지우지 않는다)
#         sh delete-ended-sessions.sh --delete    지운다
#
# v1(Redis 가 서버 안 컨테이너): Redis 컨테이너 안에서 돌린다. 비밀번호는 컨테이너에 있는 REDISCLI_AUTH 를 redis-cli 가 읽는다.
#   cd /opt/tickting
#   docker compose -f compose.prod.yaml exec -T redis sh -s -- --dry-run < delete-ended-sessions.sh
# v2(Redis 가 ElastiCache): 앱 서버에서 redis 이미지를 잠깐 띄워 엔드포인트로 접속한다. (이 스크립트는 REDIS_HOST 환경 변수를 읽는다)
#   cd /opt/tickting-v2 && set -a && . ./.env && set +a
#   docker run --rm -i -e REDIS_HOST="$REDIS_HOST" redis:7-alpine sh -s -- --dry-run < delete-ended-sessions.sh
#
# 환경 변수(선택): REDIS_HOST(기본 127.0.0.1), REDIS_PORT(6379), SESSION_NAMESPACE(tickting:session), REDISCLI_AUTH
# Redis 한 대(클러스터가 아닌 구성)를 전제로 한다.
set -eu

case "${1:-}" in
	--dry-run) MODE=dry-run ;;
	--delete) MODE=delete ;;
	*) echo "사용법: sh delete-ended-sessions.sh --dry-run | --delete" >&2; exit 2 ;;
esac

PATTERN="${SESSION_NAMESPACE:-tickting:session}:sessions:*"
# 앱의 SessionAuthenticator 가 쓰는 필드 이름과 같아야 한다. (DeleteEndedSessionsScriptTest 가 확인한다)
FIELD="sessionAttr:tickting.ended"

# SCAN 한 번과 그 결과의 확인·삭제를 Redis 안에서 한 번에 한다. 키마다 명령을 보내면 느리고, KEYS 는 Redis 를 오래 멈춰서 쓰지 않는다.
STEP='
local page = redis.call("SCAN", ARGV[1], "MATCH", ARGV[2], "COUNT", 500)
local ended = 0
for _, key in ipairs(page[2]) do
	if redis.call("HEXISTS", key, ARGV[3]) == 1 then
		if ARGV[4] == "delete" then
			redis.call("DEL", key)
		end
		ended = ended + 1
	end
end
return {page[1], ended}
'

cursor=0
total=0
while :; do
	# 표준 입력을 막는다. 이 스크립트를 표준 입력으로 넘겨 실행할 때 redis-cli 가 남은 줄을 읽어 가면 안 된다.
	if ! reply=$(redis-cli -e --raw -h "${REDIS_HOST:-127.0.0.1}" -p "${REDIS_PORT:-6379}" \
		EVAL "$STEP" 0 "$cursor" "$PATTERN" "$FIELD" "$MODE" </dev/null 2>&1); then
		echo "Redis 명령이 실패했습니다. (지금까지 ${total}개) $reply" >&2
		exit 1
	fi
	cursor=$(printf '%s\n' "$reply" | sed -n 1p)
	count=$(printf '%s\n' "$reply" | sed -n 2p)
	case "$cursor" in '' | *[!0-9]*) echo "Redis 응답을 읽지 못했습니다. $reply" >&2; exit 1 ;; esac
	case "$count" in '' | *[!0-9]*) echo "Redis 응답을 읽지 못했습니다. $reply" >&2; exit 1 ;; esac
	total=$((total + count))
	[ "$cursor" = 0 ] && break
done

if [ "$MODE" = delete ]; then
	echo "끝난 세션 ${total}개를 지웠습니다."
else
	# SCAN 은 드물게 같은 키를 두 번 돌려줄 수 있어서 세기만 할 때는 조금 많을 수 있다.
	echo "지울 끝난 세션: ${total}개 (지우지 않았습니다)"
fi
