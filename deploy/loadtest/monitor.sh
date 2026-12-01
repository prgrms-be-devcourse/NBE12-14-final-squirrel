#!/usr/bin/env bash
# EC2 에서 시험하는 동안 서버 상태를 CSV 한 파일에 쌓는다. (설명은 README.md 의 "모니터링")
#   사용법: ./monitor.sh <초> [파일]            예) ./monitor.sh 600 monitor.csv
#   앱 지표(풀 대기·톰캣 스레드·힙)까지 보려면 로그인한 세션 쿠키 값을 SESSION 에 넣는다.
#           SESSION=세션값 ./monitor.sh 600 monitor.csv
# 서버의 compose 폴더(/opt/tickting)에서 실행한다. 시험 부하에 영향을 덜 주려고 기본은 10초마다 한 번만 잰다. (INTERVAL=5 로 바꿀 수 있다)
#
# Redis 위치: .env 에 LOADTEST_REDIS_HOST 가 있으면 앱이 쓰는 ElastiCache 에서 INFO 를 읽는다. (서버의 redis 컨테이너는 멈춰 있고 쓰이지 않는다)
#   이때 redis_cpu 는 컨테이너 CPU 가 아니라 INFO 의 used_cpu_sys+used_cpu_user 증가분으로 계산한 값(명령 처리 CPU 사용률, 대략치)이다.
#   ElastiCache 의 정확한 CPU·네트워크는 AWS 콘솔(CloudWatch)에서 본다.
#   없으면 예전처럼 서버의 redis 컨테이너를 본다.
set -u
cd "${DEPLOY_DIR:-/opt/tickting}" || exit 1

DURATION="${1:-600}"
OUT="${2:-monitor.csv}"
INTERVAL="${INTERVAL:-10}"
COMPOSE=(docker compose -f compose.prod.yaml)

RHOST="$(grep -m1 '^LOADTEST_REDIS_HOST=' .env | cut -d= -f2- || true)"
APP=$("${COMPOSE[@]}" ps -q app)
NGINX=$("${COMPOSE[@]}" ps -q nginx)
if [[ -n "$RHOST" ]]; then
	REDIS=""
else
	REDIS=$("${COMPOSE[@]}" ps -q redis)
	[[ -n "$REDIS" ]] || { echo "redis 컨테이너를 찾지 못했습니다."; exit 1; }
fi
[[ -n "$APP" ]] || { echo "app 컨테이너를 찾지 못했습니다."; exit 1; }

# "512.3MiB / 1.172GiB" 같은 값에서 앞쪽(사용량)을 MB 숫자로 바꾼다.
to_mb() { awk '{u=$1; v=u+0; if (u ~ /GiB/) v*=1024; else if (u ~ /KiB/) v/=1024; else if (u ~ /B$/ && u !~ /MiB/) v/=1048576; printf "%.0f", v}'; }

# 앱 지표 한 개를 읽는다. Nginx 가 떠 있으면 그 컨테이너(busybox wget)로, 멈춰 있으면 서버 자신의 8080(compose.alb.yaml 이 연다)을 curl 로 읽는다.
metric() {
	[[ -n "${SESSION:-}" ]] || { echo ""; return; }
	if [[ -n "$NGINX" ]]; then
		docker exec "$NGINX" wget -qO- --header "Cookie: SESSION=$SESSION" "http://app:8080/actuator/metrics/$1$2" 2>/dev/null \
			| grep -o '"value":[0-9.E+]*' | head -1 | cut -d: -f2
	else
		curl -s -m 3 -H "Cookie: SESSION=$SESSION" "http://127.0.0.1:8080/actuator/metrics/$1$2" 2>/dev/null \
			| grep -o '"value":[0-9.E+]*' | head -1 | cut -d: -f2
	fi
}

redis_info() {
	if [[ -n "$RHOST" ]]; then
		docker run --rm redis:7-alpine redis-cli -h "$RHOST" INFO 2>/dev/null | tr -d '\r'
	else
		docker exec "$REDIS" sh -c 'redis-cli INFO' 2>/dev/null | tr -d '\r'
	fi
}
info_val() { echo "$1" | grep "^$2:" | head -1 | cut -d: -f2; }

echo "time,app_cpu,app_mem_mb,redis_cpu,redis_mem_mb,nginx_cpu,host_mem_available_mb,host_load1,redis_used_mb,redis_max_mb,redis_clients,redis_ops_per_sec,redis_rejected_conn,redis_db0_keys,redis_db1_keys,hikari_active,hikari_pending,tomcat_busy,heap_used_mb" > "$OUT"

prev_cpu=""; prev_t=""
END=$((SECONDS + DURATION))
while [[ $SECONDS -lt $END ]]; do
	STATS=$(docker stats --no-stream --format '{{.ID}} {{.CPUPerc}} {{.MemUsage}}' "$APP" ${REDIS:+"$REDIS"} ${NGINX:+"$NGINX"} 2>/dev/null)
	row() { echo "$STATS" | grep "^${1:0:12} "; }
	A=$(row "$APP"); R=$( [[ -n "$REDIS" ]] && row "$REDIS" || true); N=$( [[ -n "$NGINX" ]] && row "$NGINX" || true)
	app_cpu=$(echo "$A" | awk '{print $2}' | tr -d '%'); app_mem=$(echo "$A" | cut -d' ' -f3- | to_mb)
	redis_cpu=$(echo "$R" | awk '{print $2}' | tr -d '%'); redis_mem=$(echo "$R" | cut -d' ' -f3- | to_mb)
	nginx_cpu=$(echo "$N" | awk '{print $2}' | tr -d '%')
	mem_avail=$(awk '/MemAvailable/ {printf "%.0f", $2/1024}' /proc/meminfo)
	load1=$(cut -d' ' -f1 /proc/loadavg)

	INFO=$(redis_info)
	used=$(info_val "$INFO" used_memory); max=$(info_val "$INFO" maxmemory)
	used_mb=$(awk -v v="${used:-0}" 'BEGIN{printf "%.1f", v/1048576}'); max_mb=$(awk -v v="${max:-0}" 'BEGIN{printf "%.0f", v/1048576}')
	clients=$(info_val "$INFO" connected_clients); ops=$(info_val "$INFO" instantaneous_ops_per_sec); rejected=$(info_val "$INFO" rejected_connections)
	db0=$(echo "$INFO" | grep '^db0:' | sed 's/.*keys=\([0-9]*\).*/\1/'); db1=$(echo "$INFO" | grep '^db1:' | sed 's/.*keys=\([0-9]*\).*/\1/')

	if [[ -n "$RHOST" ]]; then
		# 컨테이너가 없으니 Redis CPU 는 누적 CPU 시간의 증가분을 지난 측정 이후 흐른 시간으로 나눠 구한다. 메모리는 INFO 의 사용량이다.
		cpu_now=$(awk -v a="$(info_val "$INFO" used_cpu_sys)" -v b="$(info_val "$INFO" used_cpu_user)" 'BEGIN{printf "%.3f", a+b}')
		t_now=$(date +%s.%N)
		redis_cpu=""
		if [[ -n "$prev_cpu" ]]; then
			redis_cpu=$(awk -v c="$cpu_now" -v p="$prev_cpu" -v t="$t_now" -v q="$prev_t" 'BEGIN{d=t-q; if (d>0) printf "%.1f", (c-p)/d*100}')
		fi
		prev_cpu="$cpu_now"; prev_t="$t_now"
		redis_mem="$used_mb"
	fi

	hik_a=$(metric hikaricp.connections.active ""); hik_p=$(metric hikaricp.connections.pending ""); tom=$(metric tomcat.threads.busy "")
	heap=$(metric jvm.memory.used "?tag=area:heap" | awk '{if ($1!="") printf "%.0f", $1/1048576}')

	echo "$(date +%T),$app_cpu,$app_mem,$redis_cpu,$redis_mem,$nginx_cpu,$mem_avail,$load1,$used_mb,$max_mb,$clients,$ops,$rejected,${db0:-0},${db1:-0},$hik_a,$hik_p,$tom,$heap" >> "$OUT"
	sleep "$INTERVAL"
done
echo "저장: $OUT ($(wc -l < "$OUT") 줄)"
