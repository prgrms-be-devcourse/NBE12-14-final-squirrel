#!/usr/bin/env bash
# 서버(EC2)에서 실행하는 "시험 배포" 스크립트. loadtest 브랜치에 push 하면 GitHub Actions 가 SSH 로 이 스크립트를 부른다.
#   사용법: /opt/tickting/deploy-loadtest.sh <이미지 태그> [force]      예) /opt/tickting/deploy-loadtest.sh loadtest-a1b2c3d4e5f6
#
# 하는 일: 시험용 이미지를 받고 → 이미지 안의 시험 설정(compose.loadtest.yaml, mode.sh, psql.sh, monitor.sh, sql)을 꺼내 놓고 → .env 의 LOADTEST_IMAGE 를 바꾸고
#          → 서비스 앱을 멈추고 시험용 앱으로 교체한다. 시험용 앱이 건강해지지 않으면 서비스 앱으로 되돌리고 실패로 끝낸다.
#
# 서비스 시간(09~18시)에는 거절한다. 서비스 앱이 멈추기 때문이다. 그래도 하려면 태그 뒤에 force 를 붙인다. (Actions 의 "Run workflow"에 입력이 있다)
#
# 처음 한 번 서버에서 해 둘 것 (deploy/loadtest/README.md)
#   1. 이 스크립트와 mode.sh 를 /opt/tickting 에 놓고 실행 권한을 준다.
#   2. .env 에 LOADTEST_DATASOURCE_URL 을 적고, RDS 에 loadtest 데이터베이스를 만든다.
#   3. 시험 전용 SSH 키(서비스 배포 키와 다른 키)를 만들어 authorized_keys 에서 이 스크립트 하나만 실행하도록 제한한다.
#        command="/opt/tickting/deploy-loadtest.sh",restrict ssh-ed25519 AAAA... github-actions-loadtest
#      그러면 SSH 로 넘길 수 있는 것은 이미지 태그뿐이고, 이 키로는 서비스 배포(deploy.sh)를 할 수 없다.
#
# 이 스크립트 자체는 서버에서 자동으로 바뀌지 않는다. 고치면 서버의 파일을 직접 다시 놓는다. (deploy.sh 와 같은 방식)
set -Eeuo pipefail

DIR="${DEPLOY_DIR:-/opt/tickting}"
cd "$DIR"

# 서비스 배포(deploy.sh)와 같은 잠금을 쓴다. 둘이 겹치면 .env 와 컨테이너가 꼬인다.
exec 9>"$DIR/.deploy.lock"
flock -n 9 || { echo "다른 배포가 진행 중입니다."; exit 1; }

# 인자는 "태그" 또는 "태그 force" 만 받는다. 형식을 엄격히 검사해서 .env 나 명령에 이상한 문자가 들어가지 못하게 한다.
ARGS="${SSH_ORIGINAL_COMMAND:-${*:-}}"
read -r TAG FORCE EXTRA <<<"$ARGS"
if [[ ! "$TAG" =~ ^loadtest-[A-Za-z0-9][A-Za-z0-9_.-]{0,110}$ || -n "${EXTRA:-}" || ( -n "${FORCE:-}" && "$FORCE" != "force" ) ]]; then
	echo "이미지 태그가 올바르지 않습니다. (loadtest- 로 시작하는 태그만 받습니다)"
	exit 1
fi

HOUR="$(TZ=Asia/Seoul date +%H)"; HOUR=$((10#$HOUR))
if (( HOUR >= 9 && HOUR < 18 )) && [[ "${FORCE:-}" != "force" ]]; then
	echo "거절: 지금은 서비스 운영 시간(09~18시)입니다. 시험 배포는 서비스 앱을 멈춥니다. 꼭 해야 하면 force 를 붙이세요."
	exit 1
fi

# 이미지 저장소는 서비스용 APP_IMAGE 에서 읽는다. (태그만 바꾼다. 다른 저장소로 배포할 수 없다)
APP_IMAGE="$(grep -m1 '^APP_IMAGE=' .env | cut -d= -f2-)"
[[ -n "$APP_IMAGE" ]] || { echo ".env 에 APP_IMAGE 가 없습니다."; exit 1; }
REPO="${APP_IMAGE%:*}"
NEW="$REPO:$TAG"
echo "시험 배포: $NEW"

docker pull "$NEW"

# 이미지 안의 /opt/deploy/loadtest 에 이 커밋의 시험 설정이 들어 있다. 꺼내서 서버의 파일을 바꾼다.
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
CID="$(docker create "$NEW")"
docker cp "$CID:/opt/deploy/loadtest/." "$TMP"
docker rm "$CID" >/dev/null
install -m 644 "$TMP/compose.loadtest.yaml" "$DIR/compose.loadtest.yaml"
install -m 755 "$TMP/mode.sh" "$DIR/mode.sh"
# 시험 도우미(psql 접속, 모니터링)와 시험 데이터 SQL 도 같이 꺼내 놓는다. 서버에 따로 파일을 올릴 필요가 없다.
install -m 755 "$TMP/psql.sh" "$DIR/psql.sh"
install -m 755 "$TMP/monitor.sh" "$DIR/monitor.sh"
install -m 755 "$TMP/reset.sh" "$DIR/reset.sh"
install -d "$DIR/sql"
install -m 644 "$TMP"/sql/*.sql "$DIR/sql/"

# .env 의 LOADTEST_IMAGE 를 바꾼다. 없으면 추가한다.
if grep -q '^LOADTEST_IMAGE=' .env; then
	sed -i "s|^LOADTEST_IMAGE=.*|LOADTEST_IMAGE=$NEW|" .env
else
	printf '\nLOADTEST_IMAGE=%s\n' "$NEW" >> .env
fi

# 시험 모드로 바꾼다. (서비스 앱이 멈추고 시험용 앱이 뜬다) 건강해지지 않으면 서비스 앱으로 되돌린다.
if ! MODE_YES=1 MODE_FORCE_RECREATE=1 "$DIR/mode.sh" test; then
	echo "시험용 앱이 뜨지 않았습니다. 서비스 앱으로 되돌립니다."
	"$DIR/mode.sh" prod || true
	exit 1
fi

# 디스크가 작아서(16GB) 옛 이미지가 쌓이지 않게 정리한다. 이틀 안에 만든 이미지는 남긴다.
docker image prune -af --filter "until=48h" >/dev/null || true

echo "시험 배포 완료: $NEW"
