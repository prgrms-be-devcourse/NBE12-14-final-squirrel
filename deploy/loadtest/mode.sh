#!/usr/bin/env bash
# 서버(EC2)의 앱을 "운영" 또는 "운영 테스트(시험)"로 전환한다. /opt/tickting 에 둔다. (deploy-loadtest.sh 가 이 파일을 새 이미지에서 꺼내 갱신한다)
#   ./mode.sh status     지금 어느 모드인지
#   ./mode.sh test       시험 모드로: 서비스 앱이 멈추고 시험용 앱이 뜬다. (loadtest DB, Redis 1번 칸, Mock 결제·캡챠)
#   ./mode.sh prod       운영 모드로: 서비스 설정으로 되돌린다.
# 환경변수 MODE_YES=1 이면 확인 질문을 건너뛴다. (deploy-loadtest.sh 가 쓴다)
set -euo pipefail
cd "${DEPLOY_DIR:-/opt/tickting}"

COMPOSE_PROD=(docker compose -f compose.prod.yaml)
COMPOSE_TEST=(docker compose -f compose.prod.yaml -f compose.loadtest.yaml)
UP_TEST_ARGS=(up -d app)
# ALB·ElastiCache 로 시험하는 서버에는 compose.alb.yaml 이 있다. (앱 8080 공개, 새 Redis 주소, HTTP 시험용 쿠키)
# 이 파일을 빼먹으면 앱이 옛 Redis 컨테이너로 되돌아가므로 있으면 항상 얹는다. --no-deps 는 멈춰 둔 옛 Redis·Nginx 가 앱 때문에 다시 켜지지 않게 한다.
if [[ -f compose.alb.yaml ]]; then
	COMPOSE_TEST+=(-f compose.alb.yaml)
	UP_TEST_ARGS=(up -d --no-deps app)
fi

env_val() { grep -m1 "^$1=" .env | cut -d= -f2-; }

# 앱이 건강해질 때까지 기다린다. (Flyway 와 기동에 시간이 걸린다) 최대 5분
wait_healthy() {
	local cid status
	for _ in $(seq 1 60); do
		cid="$("${COMPOSE_PROD[@]}" ps -q app)"
		status="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$cid" 2>/dev/null || echo none)"
		[[ "$status" == "healthy" ]] && return 0
		sleep 5
	done
	return 1
}

current_mode() {
	local cid profile
	cid="$("${COMPOSE_PROD[@]}" ps -q app 2>/dev/null || true)"
	[[ -n "$cid" ]] || { echo "stopped"; return; }
	profile="$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$cid" | grep '^SPRING_PROFILES_ACTIVE=' | cut -d= -f2-)"
	case "$profile" in
		prod) echo "prod" ;;
		loadtest) echo "test" ;;
		*) echo "unknown($profile)" ;;
	esac
}

case "${1:-status}" in
	status)
		echo "모드: $(current_mode)"
		"${COMPOSE_PROD[@]}" ps
		;;
	test)
		[[ "$(current_mode)" == "test" && -z "${MODE_FORCE_RECREATE:-}" ]] && { echo "이미 시험 모드입니다."; exit 0; }
		# 시험 DB 가 서비스 DB 와 다른지 확인한다. 시험 프로필은 시연 시드를 적용하고 Mock 결제를 켜므로 서비스 DB 에 붙으면 안 된다.
		TEST_URL="$(env_val LOADTEST_DATASOURCE_URL)"
		PROD_URL="$(env_val SPRING_DATASOURCE_URL)"
		[[ -n "$TEST_URL" ]] || { echo "중단: .env 에 LOADTEST_DATASOURCE_URL 이 없습니다."; exit 1; }
		[[ "$TEST_URL" != "$PROD_URL" ]] || { echo "중단: 시험 DB 주소가 서비스 DB 주소와 같습니다."; exit 1; }
		[[ "$TEST_URL" =~ /loadtest(\?|$) ]] || { echo "중단: 시험 DB 이름이 loadtest 가 아닙니다. ($TEST_URL)"; exit 1; }
		[[ -n "$(env_val LOADTEST_IMAGE)" ]] || { echo "중단: .env 에 LOADTEST_IMAGE 가 없습니다."; exit 1; }
		HOUR="$(TZ=Asia/Seoul date +%H)"; HOUR=$((10#$HOUR))
		if (( HOUR >= 9 && HOUR < 18 )); then
			echo "경고: 지금은 서비스 운영 시간(09~18시)입니다. 서비스 앱이 멈춥니다."
		else
			echo "서비스 앱이 멈추고 시험용 앱이 뜹니다."
		fi
		if [[ -z "${MODE_YES:-}" ]]; then
			read -r -p "계속할까요? (yes 를 입력) " answer
			[[ "$answer" == "yes" ]] || { echo "취소했습니다."; exit 1; }
		fi
		"${COMPOSE_TEST[@]}" "${UP_TEST_ARGS[@]}"
		wait_healthy || { echo "시험용 앱이 건강해지지 않았습니다. 로그: docker compose -f compose.prod.yaml logs --tail 80 app"; exit 1; }
		echo "시험 모드 시작. 끝나면 ./mode.sh prod"
		;;
	prod)
		[[ "$(current_mode)" == "prod" ]] && { echo "이미 운영 모드입니다."; exit 0; }
		"${COMPOSE_PROD[@]}" up -d app
		wait_healthy || { echo "운영 앱이 건강해지지 않았습니다. 로그: docker compose -f compose.prod.yaml logs --tail 80 app"; exit 1; }
		echo "운영 모드로 돌아왔습니다."
		;;
	*)
		echo "사용법: ./mode.sh status|test|prod"; exit 1
		;;
esac
