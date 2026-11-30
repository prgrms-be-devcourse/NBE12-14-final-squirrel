#!/usr/bin/env bash
# EC2 에서 시험하는 동안 서버 상태를 CSV 한 파일에 쌓는다. (설명은 README.md 의 "모니터링")
#   사용법: ./monitor.sh <초> [파일]            예) ./monitor.sh 600 monitor.csv
#   앱 지표(풀 대기·톰캣 스레드·힙)까지 보려면 로그인한 세션 쿠키 값을 SESSION 에 넣는다.
#           SESSION=세션값 ./monitor.sh 600 monitor.csv
# 서버의 compose 폴더(/opt/tickting)에서 실행한다. 시험 부하에 영향을 덜 주려고 기본은 10초마다 한 번만 잰다. (INTERVAL=5 로 바꿀 수 있다)
set -u
cd "${DEPLOY_DIR:-/opt/tickting}" || exit 1

DURATION="${1:-600}"
OUT="${2:-monitor.csv}"
INTERVAL="${INTERVAL:-10}"
COMPOSE=(docker compose -f compose.prod.yaml)

APP=$("${COMPOSE[@]}" ps -q app)
REDIS=$("${COMPOSE[@]}" ps -q redis)
NGINX=$("${COMPOSE[@]}" ps -q nginx)
[[ -n "$APP" && -n "$REDIS" ]] || { echo "app 또는 redis 컨테이너를 찾지 못했습니다."; exit 1; }

# "512.3MiB / 1.172GiB" 같은 값에서 앞쪽(사용량)을 MB 숫자로 바꾼다.
to_mb() { awk '{u=$1; v=u+0; if (u ~ /GiB/) v*=1024; else if (u ~ /KiB/) v/=1024; else if (u ~ /B$/ && u !~ /MiB/) v/=1048576; printf "%.0f", v}'; }

# 앱 지표 한 개를 읽는다. 앱 이미지에 curl 이 없어서 같은 네트워크의 Nginx 컨테이너(busybox wget)로 읽는다.
metric() {
	[[ -n "${SESSION:-}" && -n "$NGINX" ]] || { echo ""; return; }
	docker exec "$NGINX" wget -qO- --header "Cookie: SESSION=$SESSION" "http://app:8080/actuator/metrics/$1$2" 2>/dev/null \
		| grep -o '"value":[0-9.E+]*' | head -1 | cut -d: -f2
}

redis_info() { docker exec "$REDIS" sh -c 'redis-cli INFO' 2>/dev/null | tr -d '\r'; }
info_val() { echo "$1" | grep "^$2:" | head -1 | cut -d: -f2; }

echo "time,app_cpu,app_mem_mb,redis_cpu,redis_mem_mb,nginx_cpu,host_mem_available_mb,host_load1,redis_used_mb,redis_max_mb,redis_clients,redis_ops_per_sec,redis_rejected_conn,redis_db0_keys,redis_db1_keys,hikari_active,hikari_pending,tomcat_busy,heap_used_mb" > "$OUT"

END=$((SECONDS + DURATION))
while [[ $SECONDS -lt $END ]]; do
	STATS=$(docker stats --no-stream --format '{{.ID}} {{.CPUPerc}} {{.MemUsage}}' "$APP" "$REDIS" ${NGINX:+"$NGINX"} 2>/dev/null)
	row() { echo "$STATS" | grep "^${1:0:12} "; }
	A=$(row "$APP"); R=$(row "$REDIS"); N=$( [[ -n "$NGINX" ]] && row "$NGINX" || true)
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

	hik_a=$(metric hikaricp.connections.active ""); hik_p=$(metric hikaricp.connections.pending ""); tom=$(metric tomcat.threads.busy "")
	heap=$(metric jvm.memory.used "?tag=area:heap" | awk '{if ($1!="") printf "%.0f", $1/1048576}')

	echo "$(date +%T),$app_cpu,$app_mem,$redis_cpu,$redis_mem,$nginx_cpu,$mem_avail,$load1,$used_mb,$max_mb,$clients,$ops,$rejected,${db0:-0},${db1:-0},$hik_a,$hik_p,$tom,$heap" >> "$OUT"
	sleep "$INTERVAL"
done
echo "저장: $OUT ($(wc -l < "$OUT") 줄)"
