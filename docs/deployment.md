# 운영 배포

EC2 한 대에서 `docker-compose.yml`과 `docker-compose.prod.yml`을 함께 실행한다.

## 구성

```
사용자 ──HTTPS(443)/HTTP(80)──▶ nginx (frontend 컨테이너) ──▶ app (Spring Boot, 127.0.0.1:8080) ──▶ PostgreSQL (127.0.0.1:5432)
                                     │                               │
                                     └─ certbot (인증서 발급·갱신)     └─ Amazon S3 (EC2 IAM 역할로 접근)
```

- 외부에 공개하는 포트는 nginx의 80, 443뿐이다. app과 PostgreSQL은 서버 안(`127.0.0.1`)에서만 접근할 수 있다.
- S3 접근 키는 서버에 두지 않는다. EC2 인스턴스에 IAM 역할을 연결하고, 앱은 AWS SDK 기본 체인으로 역할의 임시 자격 증명을 사용한다.
- nginx는 인증서가 없으면 HTTP로만 서비스하고, 인증서가 있으면 HTTP를 HTTPS로 전환한다. 인증서를 발급한 뒤 frontend 컨테이너를 재시작하면 바뀐다.

## 1. 서버 준비

### EC2

| 항목 | 값 |
|---|---|
| 리전 | 아시아 태평양(서울) `ap-northeast-2` |
| AMI | Ubuntu Server 24.04 LTS (x86_64) |
| 인스턴스 유형 | `t3.small` (메모리 2GB) |
| 스토리지 | gp3 20GB |
| 고급 세부 정보 → 메타데이터 응답 홉 제한 | `2` (컨테이너 안의 앱이 IAM 역할 자격 증명을 받으려면 필요) |

보안 그룹 인바운드 규칙:

| 포트 | 소스 | 용도 |
|---|---|---|
| 22 | 내 IP | SSH |
| 80 | 0.0.0.0/0 | HTTP, 인증서 발급·갱신 |
| 443 | 0.0.0.0/0 | HTTPS |

8080, 5432는 열지 않는다. 인스턴스에 탄력적 IP를 할당해 재시작 후에도 주소가 바뀌지 않게 한다.

### IAM 역할

1. IAM → 역할 → 역할 생성 → 신뢰할 수 있는 엔터티 `AWS 서비스`, 사용 사례 `EC2`
2. 인라인 정책으로 영수증 경로에만 업로드·조회·삭제를 허용한다.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["s3:PutObject", "s3:GetObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::<버킷 이름>/receipts/*"
    }
  ]
}
```

3. DB 백업용 인라인 정책을 하나 더 추가한다. `backups/` 경로에 올리기·읽기·목록 보기만 허용하고 삭제는 허용하지 않는다. 오래된 백업은 수명 주기 규칙이 지운다(5장).

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["s3:PutObject", "s3:GetObject"],
      "Resource": "arn:aws:s3:::<버킷 이름>/backups/*"
    },
    {
      "Effect": "Allow",
      "Action": "s3:ListBucket",
      "Resource": "arn:aws:s3:::<버킷 이름>",
      "Condition": { "StringLike": { "s3:prefix": ["backups/*"] } }
    }
  ]
}
```

4. EC2 → 인스턴스 → 작업 → 보안 → IAM 역할 수정에서 이 역할을 연결한다.

버킷은 퍼블릭 액세스 차단, ACL 비활성화, 기본 암호화(SSE-S3)를 유지한다.

### Docker 설치

`docker-compose.prod.yml`은 Compose 2.24.4 이상이 필요하다(`!override`). Ubuntu 기본 패키지 대신 Docker 공식 저장소에서 설치한다.

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl git
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo usermod -aG docker "$USER"
```

마지막 명령 후 SSH에 다시 접속해야 `sudo` 없이 `docker`를 쓸 수 있다.

## 2. 첫 배포

```bash
git clone https://github.com/Konkuk-Univ-Capstone-Project/ItemSplit.git
cd ItemSplit
cp .env.production.example .env
chmod 600 .env
```

`.env`의 빈 값을 채운다. 비밀값은 서버에서 생성하고 저장소·채팅·문서에 남기지 않는다.

```bash
openssl rand -base64 32   # DB_PASSWORD
openssl rand -base64 48   # JWT_SECRET
```

실행한다. 필수 값이 비어 있으면 `docker compose`가 어떤 값이 없는지 알려주고 멈춘다.

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build
docker compose -f docker-compose.yml -f docker-compose.prod.yml ps
curl -s http://127.0.0.1:8080/actuator/health
```

`{"status":"UP"...}`이 나오면 브라우저에서 `http://<탄력적 IP>`로 접속한다. 이 단계는 인증서 발급 전이라 HTTP로만 동작한다.

## 3. 도메인과 HTTPS

1. 도메인의 A 레코드를 탄력적 IP로 지정한다. DuckDNS는 사이트에서 하위 도메인의 `current ip`를 탄력적 IP로 바꾼다.
2. `nslookup <도메인>`으로 탄력적 IP가 나오는지 확인한다.
3. 인증서를 발급한다. 실행하면 Let's Encrypt 이용 약관에 동의하게 된다. 먼저 `--dry-run`으로 시험 서버에서 절차를 확인한다. 실제 발급은 같은 도메인의 실패 횟수 제한이 있으므로, 시험이 성공한 뒤에 한 번 실행한다.

```bash
C="docker compose -f docker-compose.yml -f docker-compose.prod.yml"
DOMAIN=$(grep '^DOMAIN=' .env | cut -d= -f2)
$C run --rm --entrypoint certbot certbot certonly --webroot -w /var/www/certbot -d "$DOMAIN" \
  --register-unsafely-without-email --agree-tos --non-interactive --dry-run
$C run --rm --entrypoint certbot certbot certonly --webroot -w /var/www/certbot -d "$DOMAIN" \
  --register-unsafely-without-email --agree-tos --non-interactive
$C restart frontend
$C logs frontend | grep itemsplit
```

로그에 `certificate found ... serving HTTPS`가 나오면 전환된 것이다. 확인할 것:

```bash
curl -sI http://$DOMAIN | head -3          # 301, Location: https://...
curl -sI https://$DOMAIN | head -1         # 200
curl -s --max-time 5 http://$DOMAIN:8080   # 연결 실패해야 한다
```

인증서는 90일 동안 유효하다. certbot 컨테이너가 하루 두 번 만료 임박 여부를 확인해 갱신하고, nginx는 6시간마다 설정을 다시 읽어 새 인증서를 사용한다. 갱신 절차는 `$C run --rm --entrypoint certbot certbot renew --dry-run`으로 확인할 수 있다.

## 4. 다시 배포

되돌릴 때 쓸 현재 커밋을 기록하고, DB를 백업한 뒤 배포한다.

```bash
cd ~/ItemSplit
git rev-parse HEAD > ~/itemsplit-previous-commit
scripts/backup-db.sh
git pull
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build
curl -s http://127.0.0.1:8080/actuator/health
```

스키마 변경은 앱 시작 시 Flyway가 적용한다. 적용하거나 검증하는 중 실패하면 앱이 시작하지 않는다. 컨테이너를 새로 만들면 이전 로그는 사라지므로, 조사 중인 문제가 있으면 배포 전에 로그를 저장한다(6장).

## 5. DB 백업과 복원

`scripts/backup-db.sh`가 PostgreSQL을 `pg_dump` custom 형식(압축 포함)으로 받아 `s3://<버킷 이름>/backups/itemsplit-<UTC 시각>.dump`에 올린다. 덤프를 `pg_restore`로 읽을 수 있는지 확인한 뒤에만 올린다. S3 접근은 EC2 IAM 역할을 쓰고, AWS CLI는 `amazon/aws-cli` 컨테이너로 실행한다.

### 설정

1. S3 버킷 → 관리 → 수명 주기 규칙 생성: 접두사 `backups/`로 범위를 제한하고, `객체의 현재 버전 만료`를 14일로 지정한다. 접두사 없이 만들면 영수증 이미지도 지워진다.
2. 서버에서 매일 03:00(KST)에 실행되도록 등록한다. 서버 시간은 UTC다.

```bash
crontab -e
# 아래 한 줄 추가
0 18 * * * $HOME/ItemSplit/scripts/backup-db.sh >> $HOME/itemsplit-backup.log 2>&1
```

### 확인

```bash
tail -3 ~/itemsplit-backup.log     # 매일 uploaded ... 한 줄씩 추가된다
scripts/restore-db.sh list         # S3에 있는 백업 목록
scripts/restore-db.sh check        # 최신 백업을 임시 DB에 복원해 운영 DB와 테이블별 행 수를 비교하고 임시 DB를 지운다
```

`check`는 행 수 조회가 실패하면 오류로 종료한다. 한쪽에만 존재하는 테이블은 `MISSING`으로 표시한다. 운영 DB는 백업 이후 변경될 수 있으므로 행 수 차이는 참고 정보이며 자동 실패 조건이 아니다.

`check`는 운영 DB를 건드리지 않는다. 특정 백업을 확인하려면 `list`에 나온 이름을 넘긴다(`scripts/restore-db.sh check backups/itemsplit-....dump`).

### 운영 DB를 백업으로 되돌리기

복원 시점 이후의 데이터는 사라진다. 지금 상태를 먼저 백업하고, 앱을 멈춘 상태에서 진행한다.

```bash
(
set -euo pipefail
C="docker compose -f docker-compose.yml -f docker-compose.prod.yml"
scripts/backup-db.sh
scripts/restore-db.sh download backups/itemsplit-<시각>.dump restore.dump
# 다운로드와 아카이브 전체 읽기 검증이 성공한 뒤에만 앱 중지·DB 삭제를 진행한다.
docker exec -i itemsplit-postgres pg_restore --list < restore.dump > /dev/null
docker exec -i itemsplit-postgres pg_restore --file=/dev/null < restore.dump
$C stop app
docker exec itemsplit-postgres sh -c 'dropdb -U "$POSTGRES_USER" "$POSTGRES_DB" && createdb -U "$POSTGRES_USER" "$POSTGRES_DB"'
docker exec -i itemsplit-postgres sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner --exit-on-error' < restore.dump
$C start app
rm restore.dump
)
```

위 블록은 괄호를 포함해 Bash에서 실행한다. 어느 단계든 실패하면 다음 명령을 실행하지 않는다. 복원 실패 시 앱은 중지 상태로 두고 `restore.dump`를 보존한다. 오류를 해결하고 복원을 완료한 뒤 앱을 시작한다. 아카이브 읽기 검증은 실제 DB 복원 성공까지 보장하지 않으므로 임시 DB 복원 점검도 사전에 수행한다.

앱이 시작하면서 Flyway가 복원된 스키마를 검증한다. `curl -s http://127.0.0.1:8080/actuator/health`로 확인한다.

영수증 이미지는 이 백업에 포함되지 않는다. 백업 이후 삭제된 방의 이미지는 DB를 되돌려도 다시 보이지 않는다.

## 6. 운영

아래 명령은 `~/ItemSplit`에서 실행한다.

```bash
C="docker compose -f docker-compose.yml -f docker-compose.prod.yml"
```

### 상태와 로그

```bash
$C ps                                  # 4개 컨테이너가 Up인지, postgres가 healthy인지
$C logs --tail 200 app                 # app, frontend, postgres, certbot
$C logs -f --since 10m app             # 실시간으로 보기 (Ctrl+C로 종료)
$C logs app | grep -E " (ERROR|WARN) "
$C logs --no-color app > ~/app-$(date +%F).log   # 파일로 저장
tail -3 ~/itemsplit-backup.log         # DB 백업 결과
```

로그는 컨테이너마다 10MB 파일 5개까지 보관하고, 넘으면 오래된 것부터 지운다. 컨테이너를 다시 만들면(이미지를 새로 빌드하거나 설정을 바꾼 뒤 `up -d`) 이전 로그도 사라진다.

| 증상 | 먼저 볼 것 |
|---|---|
| 사이트가 열리지 않음 | `$C ps`, `$C logs frontend` |
| 화면은 열리지만 API가 502 | `$C logs app`, `curl -s http://127.0.0.1:8080/actuator/health` |
| 앱이 계속 재시작됨 | `$C logs app`에서 시작 실패 원인(필수 설정 누락, Flyway 검증 실패, DB 연결) |
| 인증서 경고 | `$C logs certbot`, `$C logs frontend \| grep itemsplit` |
| 영수증 업로드·인식 실패 | `$C logs app \| grep -iE "s3\|ocr"` |

### 재시작

```bash
$C restart app        # 설정 변경 없이 다시 시작
$C up -d              # .env를 바꾼 뒤: 바뀐 설정을 쓰는 컨테이너만 다시 만든다
$C down               # 전부 멈추고 컨테이너 삭제 (DB·인증서 볼륨은 유지)
```

`.env`를 바꾼 뒤 `restart`만 하면 새 값이 반영되지 않는다. `$C down -v`는 DB와 인증서 볼륨까지 지우므로 쓰지 않는다.

서버를 재부팅하면 Docker가 자동으로 시작되고, 컨테이너는 `restart: unless-stopped` 설정으로 함께 올라온다. `$C stop`으로 직접 멈춘 컨테이너는 재부팅 뒤에도 멈춰 있다.

### 배포 되돌리기

새 버전에 문제가 있으면 배포 전에 기록한 커밋으로 돌아가 다시 빌드한다.

```bash
git checkout "$(cat ~/itemsplit-previous-commit)"
$C up -d --build
curl -s http://127.0.0.1:8080/actuator/health
```

- 새 버전에 DB 마이그레이션이 없었다면 여기서 끝난다.
- 마이그레이션이 있었다면 이전 버전도 대부분 그대로 시작한다. Flyway는 모르는 다음 버전 기록을 무시한다. 다만 컬럼 삭제처럼 스키마가 바뀌어 앱이 시작하지 않으면, 배포 직전 백업으로 DB를 되돌린다(5장). 배포 이후 생긴 데이터는 사라진다.
- 문제를 고친 뒤에는 `git switch <브랜치>`로 돌아와 4장 절차로 다시 배포한다.

### 배포 안전장치 로컬 회귀 테스트

```bash
# Docker·AWS 없이 복원 절차의 실패 시 중단 및 조회 오류 처리를 검사한다.
python3 -m unittest discover -s scripts/tests -v
# 로컬 Docker에서 nginx 로그와 PostgreSQL 복원을 추가 검증한다.
RUN_DOCKER_TESTS=1 python3 -m unittest discover -s scripts/tests -v
```

Docker 통합 테스트는 별도 컨테이너와 테스트 데이터를 생성하고 종료 시 정리한다. S3 다운로드는 로컬 덤프 파일로 대체하며 운영 서버·운영 DB·AWS에는 접근하지 않는다. PostgreSQL 테스트는 포트를 공개하지 않고, nginx 테스트는 임의의 로컬 포트만 사용한다.
