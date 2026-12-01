# 서버 부하 테스트 배포 (loadtest 브랜치)

`loadtest` 브랜치에 push 하면 시험용 이미지를 만들어 서버에 올리고, **서비스 앱을 멈추고 시험용 앱(Mock 결제, 별도 DB)으로 바꾼다.**
서비스 배포(main → `deploy.yml`)와 별개다. 서비스 이미지(`<커밋>`)와 시험 이미지(`loadtest-<커밋>`)는 같은 Docker Hub 저장소의 태그로 구분한다.

```
loadtest 브랜치 push → Actions(jar·이미지 빌드, Docker Hub 에 loadtest-<커밋> 푸시) → SSH 로 deploy-loadtest.sh → mode.sh test
```

## 안전장치

- 서버의 `deploy-loadtest.sh`는 **서비스 시간(09~18시)이면 거절**한다. 꼭 하려면 Actions 의 "Run workflow"에서 `force`를 켠다.
- `mode.sh test`는 시험 DB 주소가 서비스 DB 와 같거나 DB 이름이 `loadtest`가 아니면 거절한다. (시험 프로필은 시연 시드를 적용하고 Mock 결제를 켜서 서비스 DB 에 붙으면 안 된다)
- 시험 전용 SSH 키는 `deploy-loadtest.sh` 하나만 실행하고 태그(와 `force`)만 넘길 수 있다. 서비스 배포 키와 다른 키라서 이 키로 서비스를 배포할 수 없다.
- 서비스 배포(`deploy.yml`)와 같은 동시 실행 그룹과 같은 서버 잠금(`.deploy.lock`)을 쓴다.
- 서비스로 되돌리려면 서버에서 `./mode.sh prod`. main 에 머지해 서비스 배포가 돌아도 앱이 서비스 설정으로 돌아온다.

## 처음 한 번 해 둘 것

1. **서버 `.env`에 한 줄**: `LOADTEST_DATASOURCE_URL=jdbc:postgresql://RDS엔드포인트:5432/loadtest?sslmode=require` (서비스용 `SPRING_DATASOURCE_URL`에서 DB 이름만 바꾼 것. 비밀 값이 아니다) `LOADTEST_IMAGE`는 배포 스크립트가 채운다.
2. **RDS 에 시험 DB 를 만든다.** `CREATE DATABASE loadtest;` (서비스 DB 사용자가 `CREATEDB` 권한이 있어야 한다. 새 인스턴스가 아니라 같은 RDS 안의 데이터베이스다)
3. **시험 전용 SSH 키를 만든다.** 내 PC 에서 `ssh-keygen -t ed25519 -f loadtest_key -C github-actions-loadtest` 후 공개 키를 서버 `~/.ssh/authorized_keys`에 한 줄로 더한다.
   `command="/opt/tickting/deploy-loadtest.sh",restrict ssh-ed25519 AAAA... github-actions-loadtest`
4. **GitHub 에 Secret 을 더한다.** `DEPLOY_LOADTEST_SSH_KEY` = 위 개인 키 전체. (`DOCKERHUB_*`, `DEPLOY_KNOWN_HOSTS`, `DOCKERHUB_REPOSITORY`, `DEPLOY_HOST`는 서비스 배포와 같은 것을 쓴다)
5. **서버에 `deploy-loadtest.sh` 를 놓는다.** (이 스크립트 하나만 서버에 직접 놓는다. 나머지 `mode.sh`, `compose.loadtest.yaml`, `psql.sh`, `monitor.sh`, `sql/`은 배포할 때마다 이미지에서 꺼내 갱신된다)
   첫 push 로 이미지가 Docker Hub 에 올라가면(서버 단계는 스크립트가 없어서 실패해도 된다) 서버에서 이미지에서 꺼낸다.
   ```
   cd /opt/tickting
   docker pull <저장소>:loadtest-<커밋>
   CID=$(docker create <저장소>:loadtest-<커밋>) && docker cp "$CID:/opt/deploy/loadtest/deploy-loadtest.sh" . && docker rm "$CID"
   chmod +x deploy-loadtest.sh
   ```
   그다음 Actions 의 "Run workflow"로 다시 돌리면 끝까지 간다.

## 시험 데이터 (처음 시험 배포가 끝난 뒤 한 번)

시험 앱이 뜨면 Flyway 가 `loadtest` DB 에 스키마와 데모 시드를 만든다. 그다음 서버에서:
```
cd /opt/tickting
./psql.sh loadtest < sql/05_extensions.sql
./psql.sh loadtest < sql/07_seller.sql
./psql.sh loadtest < sql/10_extra_schedules.sql
./psql.sh loadtest -v users=21000 -v pw='시험 유저 비밀번호' < sql/20_users.sql
```
시험 유저 비밀번호는 시험 도구(k6)가 로그인에 쓰는 값과 같아야 한다. 시험 사이의 초기화는 `./reset.sh`(DB 예매·결제와 Redis 대기열·락 키를 비운다). **세션 키는 지우지 않는다.** Redis 1번 칸을 `FLUSHDB`로 비우면 미리 만든 로그인 세션이 모두 사라진다.

## 쓰는 법

- 시험할 코드를 `loadtest` 브랜치에 맞춰서 push 한다. push 하면 위 흐름이 돈다.
- 끝나면 서버에서 `./mode.sh prod`. 시험 DB 는 `./psql.sh postgres -c "DROP DATABASE loadtest"`.
- 새 이미지가 필요 없으면(같은 이미지로 설정만 다시) 서버에서 `./mode.sh test`.
