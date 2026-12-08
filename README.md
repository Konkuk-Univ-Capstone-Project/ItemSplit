# ItemSplit
건국대 컴퓨터공학부 2026년 2학기 졸업프로젝트2 과목의 결과물임

ItemSplit은 모임/회식 지출을 영수증 단위로 등록하고, 품목별 참여자를 지정해 정산할 수 있는 졸업 프로젝트 웹앱입니다. Spring Boot 백엔드 API와 React + TypeScript + Vite 프론트엔드를 함께 제공합니다.

계정이 있는 사용자뿐 아니라 아직 가입하지 않은 수동 멤버도 방 안의 결제자/참여자로 다룰 수 있도록 `RoomMember`를 정산 기준으로 사용합니다. 초대 토큰으로 참여한 사용자는 기존 수동 멤버와 자신을 매칭하거나 새 멤버로 참여할 수 있고, 정산 결과는 읽기 전용 공유 토큰으로 조회할 수 있습니다.

## 주요 기능

- 이메일/비밀번호 회원가입, 로그인, JWT 기반 인증
- 방 생성/삭제, 방 멤버 조회, 초대 토큰 발급과 참여
- 수동 멤버 추가/이름 수정/삭제, 초대 참여 시 수동 멤버 매칭
- 이미지 영수증 업로드, 수동 영수증 생성/조회/수정/삭제
- 영수증 품목 추가/수정/삭제, 품목별 참여자 지정
- `RoomMember` 기준 결제자/참여자/정산 계산
- 멤버별 부담액/결제액/net과 송금 흐름 조회
- 읽기 전용 공유 토큰을 통한 인증 없는 정산 결과 조회
- React 대시보드와 Docker Compose 기반 전체 실행 환경

## 기술 스택

- Backend: Java 21, Spring Boot 3.5, Spring Security, Spring Data JPA, PostgreSQL
- Frontend: React 19, TypeScript, Vite, lucide-react
- Test: JUnit 5, Spring Boot Test, Testcontainers, H2
- Runtime: Docker, Docker Compose, Nginx(frontend Docker)

## Docker 실행

백엔드, 프론트엔드, DB를 함께 띄웁니다. DB 스키마는 앱이 시작할 때 Flyway가 만들고 갱신합니다. 기존 DB 볼륨을 쓰고 있다면 [DB 스키마 변경](#db-스키마-변경)의 기존 DB 항목을 먼저 확인합니다.

```bash
docker compose up -d --build
```

기본 API 포트는 `8080`, 프론트엔드 포트는 `3000`입니다. API(`8080`)와 PostgreSQL(`5432`)은 이 컴퓨터(`127.0.0.1`)에서만 접속할 수 있고, 다른 기기에서는 프론트엔드 포트로 접속합니다. 필요하면 `.env`에 `APP_PORT=18080`, `FRONTEND_PORT=13000`처럼 지정할 수 있습니다.

```bash
open http://localhost:3000
```

Docker 종료

```bash
docker compose down
```

Docker 종료 및 볼륨 삭제 — DB와 업로드 이미지가 삭제됩니다. 데이터가 필요 없는 경우에만 실행합니다.

```bash
docker compose down -v
```

## 로컬 실행

### 1. 환경 변수 준비

기본값으로도 실행할 수 있지만, 로컬 설정을 명시하려면 예시 파일을 복사해서 `.env`를 만듭니다.

macOS

```bash
cp .env.example .env
```

Windows PowerShell

```powershell
Copy-Item .env.example .env
```

### 2. DB 실행

```bash
docker compose up -d postgres
```

DB 상태 확인

```bash
docker compose ps
```

로컬 Docker 종료

```bash
docker compose down
```

로컬 Docker 종료 및 볼륨 삭제 — DB와 업로드 이미지가 삭제됩니다. 데이터가 필요 없는 경우에만 실행합니다.

```bash
docker compose down -v
```

### 3. 백엔드 실행

스키마는 시작할 때 Flyway가 적용합니다. 기존 DB가 있으면 [DB 스키마 변경](#db-스키마-변경)의 기존 DB 항목을 확인합니다.

macOS

```bash
./gradlew bootRun
```

Windows

```powershell
gradlew.bat bootRun
```

기본 프로파일은 `local`입니다. Compose는 `.env`를 읽지만, 기본 `bootRun`은 셸 환경 변수 또는 기본 DB 접속값을 사용합니다. `.env`의 DB 설정을 변경했다면 같은 `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`를 실행 환경에도 설정합니다. 실제 CLOVA OCR은 `local,ocr` 프로필로 실행하며 이 프로필에서는 루트 `.env`도 읽습니다. 키 설정과 실행 명령은 [CLOVA OCR 실행 안내](docs/ocr/clova-backend.md)를 참고합니다.

### 4. 프론트엔드 실행

```bash
cd frontend
npm install
npm run dev
```

Vite 개발 서버는 기본적으로 `http://localhost:5173`에서 실행되며, `/api` 요청은 `http://localhost:8080` 백엔드로 프록시됩니다.

### 5. 헬스 체크

macOS

```bash
curl http://localhost:8080/actuator/health
```

Windows PowerShell

```powershell
curl.exe http://localhost:8080/actuator/health
```

정상 실행 시 `{"status":"UP"}` 응답을 확인할 수 있습니다.

## DB 스키마 변경

스키마는 Flyway가 관리합니다. 앱이 시작할 때 `src/main/resources/db/migration`의 스크립트를 버전 순서로 적용하고, 그 뒤 Hibernate가 엔티티와 스키마가 맞는지 검사합니다(`ddl-auto=validate`). 맞지 않으면 앱이 시작하지 않습니다. Hibernate는 테이블이나 컬럼을 자동으로 만들지 않습니다.

| 스크립트 | 내용 |
|---|---|
| `V1__baseline.sql` | 사용자·방·영수증·이미지·OCR 및 금액 제약을 포함한 통합 기준선 |
| `V2__ocr_daily_usage.sql` | 영속 사용량 카운터와 사진별 예약·호출 상태 |
| `V3__assignment_member_required.sql` | 기존 배정 데이터 점검과 방 멤버 필수 관계 |
| `V4__settlement_snapshots.sql` | 정산 확정본·송금 상태·확정본 공유 저장 구조 |

출시 전 개발 기준선으로 기존 스키마와 OCR 초안 편집·정산 반영 구조를 하나의 V1로 통합했습니다. 통합 전의 옛 V1 또는 V1+V2를 적용한 DB는 그대로 시작할 수 없으며, 필요한 데이터를 백업한 뒤 새 DB에 이관해야 합니다. 이 기준선은 **빈 DB 전용**이며 기존 DB 자동 업그레이드를 지원하지 않습니다. `baseline-on-migrate=false`로 기존 구조를 잘못 버전 1로 표시하는 것을 막습니다.

현재 통합 V1을 적용한 DB는 초기화 없이 V2→V3→V4 순서로 업그레이드합니다. V3에서 기존 배정 점검이 실패하면 [복구 절차](docs/database-migration-reservations.md#v3-적용이-멈췄을-때)를 따릅니다. 적용된 SQL은 수정하지 않습니다.

### 스키마를 바꿀 때

1. 엔티티를 수정합니다.
2. [버전 예약표](docs/database-migration-reservations.md)를 확인하고 가장 최근 버전 다음 번호(현재 V4 다음은 V5)를 예약한 뒤 새 스크립트를 추가합니다.
3. 이번 개발 초기화 이후에는 공유·적용된 스크립트를 수정하지 않습니다. 고칠 내용은 새 스크립트로 추가합니다.

### 이전 개발 DB 초기화

기존 V1~V4를 적용한 팀원도 처음 한 번 DB를 초기화해야 합니다. 앱만 재시작하거나 `flyway repair`로 checksum만 바꾸면 안 됩니다. 보존할 데이터가 있는 DB에는 이 절차를 실행하지 않습니다.

아래는 기본 Compose 프로젝트 이름 `itemsplit`의 PostgreSQL 볼륨만 지우는 명령입니다. 다른 프로젝트 이름을 사용했다면 해당 볼륨 이름을 먼저 확인합니다. 이미지 저장소 볼륨까지 지우는 `docker compose down -v`는 사용하지 않습니다.

```bash
docker compose stop app postgres
docker compose rm -f postgres
docker volume rm itemsplit_itemsplit-postgres-data
docker compose up -d --wait postgres
./gradlew bootRun
```

앱 시작 시 빈 DB에 통합 V1이 실행되고 Hibernate 검증을 통과해야 합니다. DB 초기화로 기존 이미지 행도 사라지지만 로컬/S3 이미지 객체는 자동 삭제되지 않습니다. 필요 없는 개발 이미지 정리는 별도로 수행합니다.

금액 데이터 점검 SQL은 `db/migrations/001_common_contract_audit.sql`에 있습니다.

## 테스트

```bash
./gradlew test
```

일반 테스트는 H2에서 Hibernate가 만든 스키마로 실행하며 Flyway를 쓰지 않습니다. PostgreSQL 마이그레이션 테스트는 Docker가 켜져 있으면 격리된 `postgres:16-alpine` 컨테이너에서 실행되고, Docker가 없으면 건너뜁니다. 스크립트나 엔티티를 바꿨을 때는 Docker를 켜고 `FlywayStartupTest`(빈 DB에서 기동)와 `BaselineMigrationTest`(테이블·제약·중복 실행·기존 DB 자동 baseline 차단)와 `OcrMigrationTest`(OCR 연쇄 삭제)가 건너뛰어지지 않았는지 확인합니다. S3 저장은 `S3StorageServiceTest`가 LocalStack 컨테이너(`localstack/localstack:3.8`)에서 검증하며 AWS 계정이 필요하지 않습니다.

프론트엔드 타입 검사와 빌드는 아래 명령으로 실행합니다.

```bash
cd frontend
npm run build
```

## 환경 설정

### local profile

- 기본 프로파일입니다.
- PostgreSQL에 연결합니다.
- 시작할 때 Flyway가 스키마를 적용하고 `spring.jpa.hibernate.ddl-auto=validate`로 검사합니다. 엔티티와 스키마가 다르면 앱 시작을 중단합니다.

### prod profile

운영 환경에서는 `prod` 프로파일을 사용하며 아래 환경 변수를 반드시 주입해야 합니다.

- `SPRING_PROFILES_ACTIVE=prod`
- `DB_URL`
- `DB_USER`
- `DB_PASSWORD`
- `JWT_SECRET`

운영 프로파일도 로컬과 같이 Flyway 적용 후 `ddl-auto=validate`로 동작합니다.

서버 준비, 실행, 도메인·HTTPS 설정은 [운영 배포](docs/deployment.md)를 따릅니다. 운영 실행은 `docker-compose.prod.yml`을 함께 사용하고, 값은 `.env.production.example`을 복사해 채웁니다.

`JWT_SECRET`은 로그인 토큰 서명 키입니다. 운영 프로파일에서는 다음 경우에 앱이 시작하지 않습니다. 오류 메시지에 키 값은 나오지 않습니다.

- 값이 없거나 공백인 경우
- 저장소에 공개된 예시 값(`change-me-...`)인 경우
- 32바이트보다 짧은 경우 (HS256 최소 길이)

키는 아래처럼 무작위로 만들어 운영 서버의 환경 변수로만 넣고, 저장소에는 올리지 않습니다. 키를 바꾸면 이미 발급된 로그인 토큰은 모두 무효가 됩니다.

```bash
openssl rand -base64 48
```

요청 제한(`RATE_LIMIT_*`)은 접속 IP별로 셉니다. 앱은 내부망 주소(nginx, 사설망의 로드밸런서)에서 온 요청에서만 `X-Forwarded-For`를 사용하고, 그 안에서도 프록시가 붙인 가장 오른쪽 주소를 접속자로 봅니다. 그래서 사용자가 헤더를 직접 보내도 다른 접속자로 취급되지 않습니다. 함께 배포하는 nginx(`frontend/nginx.conf`)는 이 헤더를 실제 접속 IP로 덮어씁니다. 그래서 `docker-compose.yml`은 앱(8080)과 DB(5432) 포트를 `127.0.0.1`에만 열고, 외부에는 nginx(프론트엔드 포트)만 공개합니다. 사설망에서 앱 포트로 바로 접근할 수 있으면 그 요청은 신뢰된 주소에서 온 것으로 보여 헤더를 바꿔 제한을 피할 수 있으므로, 배포할 때도 앱 포트를 nginx 외에는 열지 않습니다.

### 정산 확정 API 개발 설정

확정본 저장·조회 API와 확정 화면·편집 제한·재개방·송금 완료 표시/취소·공유 링크를 구현했습니다. 정산 확정 API는 기본 활성화되며, 아래 명령으로 실행합니다(Java 21 필요). DB에는 V3·V4를 포함한 마이그레이션을 순서대로 적용해야 합니다.

```sh
./gradlew bootRun --args='--spring.profiles.active=local'
```

필요하면 서버 환경변수 `SETTLEMENT_SNAPSHOTS_ENABLED=false` 또는 실행 인자 `--app.settlement.snapshots.enabled=false`로 확정·완료·공유 API를 비활성화할 수 있습니다. Docker Compose는 `.env`의 같은 변수를 컨테이너에 전달하며, 생략하면 `true`를 사용합니다. 설정 변경 후 서버를 재시작하고, Compose 환경은 `docker compose up -d --build app`으로 반영합니다. 비활성화해도 이미 확정된 방의 편집 제한은 유지되며, 재개방하려면 API를 다시 활성화해야 합니다. 이 설정은 Flyway 실행을 끄지 않습니다.

활성화하면 정산 화면에서 미리보기를 확인하고 방장이 확정·재개방할 수 있습니다. 확정된 방은 영수증·품목·배정·멤버·OCR 입력 변경과 방 삭제를 제한합니다. 재개방 후 수정·재확정하면 이전 기록을 보존한 새 버전을 만듭니다. 방장은 현재 확정본의 송금 건별 완료 표시/취소를 할 수 있고 멤버는 상태를 조회합니다. 완료 표시는 수동 기록이며 실제 은행 입금 확인이 아닙니다. 응답을 받지 못한 요청은 같은 완료 상태로 재시도하며, 과거 확정본의 완료 기록은 수정할 수 없습니다. 방장은 현재 확정본의 공유 링크를 발급·복사할 수 있습니다. 공유 링크는 로그인 없이 확정 당시 이름·금액과 해당 버전의 현재 송금 완료 상태만 보여 줍니다. 링크는 기본 14일 동안 유효하며 재발급하면 같은 확정본의 이전 링크가 폐기됩니다. 재개방된 확정본의 기존 링크는 만료 전까지 과거 버전 안내와 함께 유지되며 새 버전으로 이동하지 않습니다. 5단계 서버 회귀 검증은 `SettlementLifecyclePostgresApiTest`에서 격리된 실제 PostgreSQL과 보안 필터를 통과하는 MockMvc 요청으로 수기 입력→확정→편집 차단→완료/취소→공유/재발급→재개방→수정/재확정→만료→방 삭제를 재현합니다. 실제 nginx·API·PostgreSQL을 연결한 브라우저에서도 확정·완료/취소·공유/재발급·익명 직접 열기/새로고침·재개방·입력 변경 후 재확정·과거 기록 보존·삭제 후 링크 404를 검증했습니다. PR #28의 서버 방 목록·멤버 연결·V3와 통합한 뒤 같은 흐름을 다시 검증했습니다. 빈 DB의 V1→V4와 기존 V2 데이터의 V3→V4 적용도 실제 PostgreSQL에서 확인했습니다.

공유 발급은 방장 전용 `POST /api/rooms/{roomId}/settlement-snapshots/{snapshotId}/share-token`, 공개 조회는 `GET /api/shared/settlements/{token}`, 화면은 `/share/settlements/{token}`입니다. 재개방된 과거 버전의 신규 발급은 409입니다. 서버는 원문 토큰 대신 SHA-256 해시만 저장하고 이메일·계정 ID·영수증·이미지를 공개하지 않습니다. 토큰은 링크를 가진 사람에게 읽기 권한을 주므로 공유 대상에게만 전달합니다. 운영 nginx는 공유 화면 직접 접속·새로고침에 SPA fallback을 제공하고, 화면·공개 API URL의 access/error 로그를 끕니다. 공유 응답은 `no-store`, 공유 화면은 `no-referrer`를 사용합니다. 별도 프록시·분석 도구를 추가할 때도 토큰 URL과 응답 본문을 수집하지 않도록 같은 정책을 유지합니다.

이 설정은 API 노출만 제어하며 Flyway 실행을 끄지 않습니다. 설정을 다시 꺼도 이미 확정된 방의 서버 편집 제한은 유지됩니다. 재개방하려면 API를 다시 활성화해야 합니다. V3 및 멤버 연결 변경의 통합 검증은 완료했으며, 공유·운영 DB 배포와 API 활성화는 별도 작업입니다. 실행 전에 [DB 적용 순서와 주의사항](docs/database-migration-reservations.md#독립-개발과-통합-적용-순서)을 확인합니다. 구현 상태와 후속 작업은 [공통 개발 계약](docs/development-handoff.md)을 따릅니다.

### 이미지 저장소

- 영수증 이미지는 JPEG·PNG만 받으며 파일 내용으로 형식을 확인합니다. 실제 이미지 해석 가능 여부도 검사하며, 한 장에 10MB·한 변 16,384픽셀·총 4,000만 픽셀, 영수증 하나에 3장까지입니다.
- `STORAGE_TYPE=local`(기본)은 `LOCAL_STORAGE_ROOT` 아래에 저장합니다.
- `STORAGE_TYPE=s3`는 `S3_BUCKET`의 비공개 객체로 저장합니다. `S3_BUCKET`이 없으면 앱이 시작하지 않습니다. 리전은 `AWS_REGION`(기본 `ap-northeast-2`)입니다.
- AWS 자격 증명은 SDK 기본 체인(인스턴스 역할, 환경 변수, 로컬 프로필)에서 읽습니다. 저장소와 `.env`에 키를 두지 않습니다.
- 삭제에 실패한 파일의 재시도 기록은 `STORAGE_CLEANUP_QUEUE`(기본 `LOCAL_STORAGE_ROOT/.cleanup-pending`)에 둡니다. S3를 쓸 때도 컨테이너를 다시 만들어도 남는 볼륨 경로여야 합니다.

### 레이트리밋

- 모든 `/api/**` 요청에는 기본 레이트리밋이 적용됩니다.
- 기본값은 `60초 동안 IP당 120회`입니다.
- 조정 환경 변수: `RATE_LIMIT_ENABLED`, `RATE_LIMIT_CAPACITY`, `RATE_LIMIT_WINDOW_SECONDS`
- 제한 초과 시 `429 TOO_MANY_REQUESTS`와 공통 에러 응답 포맷이 반환됩니다.

## API 요약

### Auth

- `POST /api/auth/signup`
- `POST /api/auth/login`
- `GET /api/auth/me`

### Room / Member

- `POST /api/rooms`
- `GET /api/rooms/{roomId}/members`
- `DELETE /api/rooms/{roomId}`
- `POST /api/rooms/{roomId}/members/manual`
- `PUT /api/rooms/{roomId}/members/{memberId}`
- `DELETE /api/rooms/{roomId}/members/{memberId}`
- `POST /api/rooms/{roomId}/invite-token`
- `GET /api/rooms/join-options?token={inviteToken}`
- `POST /api/rooms/join?token={inviteToken}`

### Receipt / Item

- `GET /api/rooms/{roomId}/receipts`
- `GET /api/rooms/{roomId}/receipts/{receiptId}`
- `POST /api/rooms/{roomId}/receipts/image`
- `POST /api/rooms/{roomId}/receipts/{receiptId}/images`
- `POST /api/rooms/{roomId}/receipts/manual`
- `PUT /api/rooms/{roomId}/receipts/{receiptId}`
- `DELETE /api/rooms/{roomId}/receipts/{receiptId}`
- `POST /api/rooms/{roomId}/receipts/{receiptId}/items`
- `PUT /api/rooms/{roomId}/receipts/{receiptId}/items/{itemId}`
- `DELETE /api/rooms/{roomId}/receipts/{receiptId}/items/{itemId}`

### Assignment / Settlement / Share

- `GET /api/rooms/{roomId}/receipts/{receiptId}/items/{itemId}/assignees`
- `PUT /api/rooms/{roomId}/receipts/{receiptId}/items/{itemId}/assignees`
- `GET /api/rooms/{roomId}/settlements`
- `POST /api/rooms/{roomId}/share-token`
- `GET /api/shared/rooms/{token}/settlements`

## 정산 규칙

- 품목 금액은 해당 품목에 배정된 멤버 수로 나누어 부담액을 계산합니다.
- 1원 단위 나머지는 `roomId`와 `itemId` 기반의 고정 seed로 참여자에게 분배해 조회마다 같은 결과를 보장합니다.
- 결제액은 영수증의 결제자로 지정된 멤버에게 합산됩니다.
- `net = paid - burden`이며, 양수면 받을 금액, 음수면 보낼 금액입니다.
- 명시적으로 제외한 품목만 정산에서 제외됩니다. 제외하지 않은 미배정 품목은 참여자를 지정한 후 정산할 수 있습니다.
- 수기·OCR 영수증 모두 별도 총액 입력 없이 품목 합계로 정산합니다. OCR 총액 후보와 `OCR_TOTAL_MISMATCH`는 검토용 경고이며 정산을 막지 않습니다.
- OCR은 사진당 최초 포함 최대 3회(재시도 최대 2회), 영수증당 하루 15회·요청 사용자당 하루 60회로 제한합니다. 일일 사용량은 한국 시간 자정 기준으로 DB에 보존하며 삭제·재시작으로 초기화되지 않습니다. 최대 3장 정책상 영수증 누적 최대는 9회여서 일일 15회는 추가 안전장치입니다. 상세 예약·중복·반환 규칙은 [OCR 호출 한도](docs/ocr/mock-backend.md#호출-한도)를 참고하세요.

## 프로젝트 구조

```text
src/main/java/com/capstone/itemsplit
├── auth          # 회원가입, 로그인, JWT 인증
├── room          # 방, 멤버, 초대/공유 토큰
├── receipt       # 영수증 생성/조회/수정/삭제
├── item          # 영수증 품목 관리
├── assignment    # 품목별 참여자 지정
├── settlement    # 정산 계산
├── storage       # 이미지 파일 저장
├── common        # 공통 응답, 예외, 레이트리밋
└── config        # 보안 및 애플리케이션 설정

frontend
└── src           # React + TypeScript 웹 클라이언트
```

## 보존된 OCR E2E 실행

기존 로그인·참여자·사진·OCR·정산 데이터를 재사용하려면 `./scripts/e2e.sh up` 후 `./scripts/e2e.sh test`를 실행합니다. [환경 보존 및 반복 테스트 안내](docs/testing/local-e2e.md)를 참고하세요.
