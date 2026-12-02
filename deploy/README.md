# deploy/ 안내

운영 배포 파일이 두 벌이다. **옛것(v1)과 지금 것(v2)을 폴더로 나눠서** 헷갈리지 않게 한다.

| 폴더 | 구조 | 상태 |
|---|---|---|
| `prod-v1/` | EC2 한 대에 **앱 + Redis + Nginx** (Let's Encrypt HTTPS) | **LEGACY.** 고치지 않고 두었다가 지운다 |
| `prod-v2/` | **ALB** 뒤 앱 서버 여러 대 + 서버 밖 **ElastiCache(Redis)**. 서버에는 앱 컨테이너만 | **지금 쓰는 것** |
| `common/` | v1·v2가 같이 쓰는 스크립트 (`delete-ended-sessions.sh`) | |

## 왜 나눴나

- 서버를 여러 대로 늘리려면 세션·락·대기열을 담은 Redis와 로드밸런서가 서버 밖에 있어야 한다. (부하 시험 기록: `doc/load-test-plan.md` 30·31절)
- 같은 서버 안의 Nginx는 메모리·연결 한도에서 먼저 막혔다. ALB가 HTTPS와 연결 관리를 맡는다.
- 옛 파일을 지우지 않고 폴더로 남겨 둔다. v2가 자리 잡으면 `prod-v1/`을 폴더째 지운다. (삭제 시한은 `doc/project-log.md`)

## 무엇이 어디에 있나

| | v1 | v2 |
|---|---|---|
| 서버 폴더 | `/opt/tickting` | `/opt/tickting-v2` |
| compose | `prod-v1/compose.prod.yaml` | `prod-v2/compose.app.yaml` |
| 서버의 배포 스크립트 | `prod-v1/deploy.sh` | `prod-v2/deploy.sh` |
| 앱 프로필 | `prod` | `prod-v2` (`prod` 도 함께 켜짐, `application-prod-v2.yaml`) |
| Nginx 설정 | `prod-v1/nginx/` | 없음 (ALB) |
| Redis | 서버 안 컨테이너 | `.env` 의 `REDIS_HOST` (ElastiCache) |
| GitHub Actions | `deploy.yml` (수동 실행) | `deploy-v2.yml` (수동 실행) |

## 파일이 서버에 가는 방법 (v1·v2 같음)

`Dockerfile`이 이 `deploy/` 폴더 전체를 이미지의 `/opt/deploy`에 넣는다. 서버의 `deploy.sh`가 새 이미지를 받은 뒤 `docker cp`로 자기 폴더(`prod-v1/` 또는 `prod-v2/`)의 파일만 꺼내 쓴다.
SSH로 설정 파일을 보내지 않는다. 배포 전용 SSH 키는 서버의 `deploy.sh` 하나만 실행하게 제한되어 있다.

**서버의 `deploy.sh`는 이미지 안에 있지만 서버에서 자동으로 바뀌지 않는다.** (자기 자신을 바꾸게 하면 제한이 무의미해진다) 고치면 서버의 파일을 직접 다시 놓는다.

## v2 서버를 처음 만들 때

1. 서버에 Docker와 Compose를 설치하고 `/opt/tickting-v2`를 만든다.
2. 그 폴더에 `.env`를 둔다. 필요한 키 이름은 `prod-v2/compose.app.yaml` 맨 위 주석에 있다. 값은 서버에서 직접 넣고 git에는 올리지 않는다.
3. `prod-v2/deploy.sh`를 이 폴더에 `deploy.sh`로 놓고(`chmod 755`), 배포 전용 SSH 키를 `authorized_keys`에 이 스크립트만 실행하도록 등록한다. (`deploy.sh` 맨 위 주석)
4. 서버의 보안 그룹이 로드밸런서에서 오는 8080만 열도록 하고, 로드밸런서의 건강 확인 경로를 `/actuator/health`로 한다.
5. GitHub의 Variables에 `DEPLOY_HOSTS_V2`(서버 주소, 공백으로 구분), `DEPLOY_HEALTH_URL_V2`를 넣고 `deploy-v2.yml`을 수동 실행한다.

ALB·ElastiCache 같은 AWS 리소스는 이 저장소에 두지 않는다.

## 알아둘 것

- 새 서버를 올리고 처음 돌릴 때는 서버의 `.env`에 `REDIS_HOST`가 있어야 한다. 없으면 compose가 시작하지 않고 어떤 값이 없는지 알려 준다.
- v2는 앱 설정(`application-prod-v2.yaml`)으로 톰캣 유휴 연결 시간(65초)과 우아한 종료를 켠다. 이유는 그 파일의 주석에 있다.
- v1을 되돌려 써야 하는 일이 생기면 `prod-v1/deploy.sh`를 서버에 새로 놓은 뒤 `deploy.yml`을 수동 실행한다.
