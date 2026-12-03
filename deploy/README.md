# deploy/ 안내

운영 배포 파일이다. 구조는 **ALB 뒤 앱 서버 여러 대 + 서버 밖 Redis(ElastiCache) + RDS**다. 서버에는 앱 컨테이너만 뜬다.

```
인터넷 → ALB(HTTPS) → 앱 서버 1..N (EC2, 컨테이너 1개, 8080)
                        ├→ ElastiCache(Redis): 세션·좌석 락·대기열
                        └→ RDS(PostgreSQL)
```

| 파일 | 하는 일 |
|---|---|
| `compose.prod.yaml` | 서버에서 앱 컨테이너를 띄우는 설계도. `.env`에 필요한 키 이름이 맨 위 주석에 있다 |
| `deploy.sh` | 서버에서 실행하는 배포 스크립트. 이미지 태그 하나를 받아 새 이미지로 교체하고, 건강해지지 않으면 이전 이미지로 되돌린다 |
| `delete-ended-sessions.sh` | 세션 끝남 표시를 모르는 버전으로 되돌릴 때 쓴다. (`doc/seller-progress.md` "세션 롤백 절차") |

앱 설정은 `src/main/resources/application-prod.yaml`이다. 톰캣 유휴 연결 시간(65초)과 우아한 종료를 켠다. 이유는 그 파일의 주석에 있다.

## 왜 이 구조인가

- 서버를 여러 대로 늘리려면 세션·락·대기열을 담은 Redis와 로드밸런서가 서버 밖에 있어야 한다. 서버 안의 Nginx·Redis는 앱과 메모리·연결 한도를 나눠 쓰다 먼저 막혔다. (부하 시험 기록: `doc/load-test-plan.md` 30·31절)
- ALB가 HTTPS와 연결 관리를 맡는다. 서버는 ALB에서 오는 8080만 받는다.
- 옛 구조(EC2 한 대에 앱 + Redis + Nginx)는 2026-12-03에 지웠다. 필요하면 git 이력(`deploy/prod-v1/`, PR #198)에서 찾는다.

## 파일이 서버에 가는 방법

`Dockerfile`이 이 `deploy/` 폴더 전체를 이미지의 `/opt/deploy`에 넣는다. 서버의 `deploy.sh`가 새 이미지를 받은 뒤 `docker cp`로 `compose.prod.yaml`을 꺼내 쓴다.
SSH로 설정 파일을 보내지 않는다. 배포 전용 SSH 키는 서버의 `deploy.sh` 하나만 실행하게 제한되어 있다.

**서버의 `deploy.sh`는 이미지 안에 있지만 서버에서 자동으로 바뀌지 않는다.** (자기 자신을 바꾸게 하면 제한이 무의미해진다) 고치면 서버의 파일을 직접 다시 놓는다.

## 서버를 처음 만들 때

1. 서버에 Docker와 Compose를 설치하고 `/opt/tickting`을 만든다. (이전 구조의 컨테이너가 있으면 `docker compose down`으로 내린다)
2. 그 폴더에 `.env`를 둔다. 필요한 키 이름은 `compose.prod.yaml` 맨 위 주석에 있다. 값은 서버에서 직접 넣고 git에는 올리지 않는다. `REDIS_HOST`는 ElastiCache 주소다.
3. `deploy.sh`를 이 폴더에 놓고(`chmod 755`), 배포 전용 SSH 키를 `authorized_keys`에 이 스크립트만 실행하도록 등록한다. (`deploy.sh` 맨 위 주석)
4. 서버의 보안 그룹이 로드밸런서에서 오는 8080만 열도록 하고, ElastiCache의 보안 그룹은 앱 서버에서 오는 6379만 열도록 한다. 로드밸런서의 건강 확인 경로는 `/actuator/health`다.
5. GitHub의 Secrets(`DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `DEPLOY_SSH_KEY`, `DEPLOY_KNOWN_HOSTS`)와 Variables(`DOCKERHUB_REPOSITORY`, `DEPLOY_HOSTS`=서버 주소를 공백으로 구분, `DEPLOY_HEALTH_URL`=바깥에서 확인할 주소)를 넣고 `deploy.yml`을 수동 실행한다.

ALB·ElastiCache 같은 AWS 리소스는 이 저장소에 두지 않는다.

## 알아둘 것

- `deploy.yml`은 Actions 탭에서 "Run workflow"로 직접 실행할 때만 돈다. `main`에 머지해도 자동으로 배포되지 않는다. 도메인을 로드밸런서로 옮기고 안정화한 뒤 워크플로의 `push` 줄 주석을 풀면 `main` 머지마다 돈다.
- `.env`에 `REDIS_HOST`가 없으면 compose가 시작하지 않고 어떤 값이 없는지 알려 준다. 운영 프로필은 메일·reCAPTCHA·토스 값이 없어도 앱이 뜨지 않는다.
- 서버를 여러 대 두면 서버 수 × 30(DB 연결 풀)이 RDS의 최대 연결 수를 넘지 않게 한다.
