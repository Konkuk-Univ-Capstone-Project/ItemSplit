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

3. EC2 → 인스턴스 → 작업 → 보안 → IAM 역할 수정에서 이 역할을 연결한다.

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

```bash
git pull
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build
```

스키마 변경은 앱 시작 시 Flyway가 적용한다. 적용하거나 검증하는 중 실패하면 앱이 시작하지 않는다.
