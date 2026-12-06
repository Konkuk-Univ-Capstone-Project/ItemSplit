# 의존성 취약점 검사 — 2026-12-06

## 범위와 방법

- 프론트엔드: `frontend/package-lock.json` 기준 `npm audit --package-lock-only --json`. 빌드·개발 도구를 포함한다.
- 백엔드: Gradle `runtimeClasspath`와 `testRuntimeClasspath`에서 실제 해석된 Maven 좌표를 중복 제거한 뒤 [OSV querybatch API](https://google.github.io/osv.dev/post-v1-querybatch/)에 패키지명·버전을 조회했다. 전이 의존성·개발 도구·테스트 라이브러리를 포함하며, 소스나 비밀값은 전송하지 않았다.
- 버전 일치 결과는 실행 가능한 취약점의 수와 같지 않다. OSV 외에 아래 Spring 공식 공지를 확인했다.
- Docker 기본 이미지·호스트 OS·JDK·Gradle 플러그인의 취약점 스캔, 운영 서버 침투 검사는 이번 결과에 포함하지 않는다.

## 결과와 변경

- npm: 취약점이 보고된 패키지 6개(high 5, moderate 1) → 0개. `npm audit fix --ignore-scripts`로 선언된 버전 범위 내 잠금 파일을 갱신했다. Vite 6.4.3 → 6.4.6 및 PostCSS·nanoid·Browserslist 등의 전이 의존성이 갱신됐다. 이는 nginx가 제공하는 정적 파일에서 모든 권고가 악용 가능했다는 뜻이 아니다.
- Maven: 174개 좌표의 권고 102건(패키지/권고 조합 103개) → 176개 좌표의 권고 3건. 새 전이 의존성이 생겨 좌표 수는 증가했다.
- Spring Boot는 공개 저장소에서 제공하는 같은 3.5 계열 패치로 갱신했다. BOM에 아직 반영되지 않은 수정은 `build.gradle`의 버전 속성으로 같은 라이브러리 계열을 맞췄다. Commons Compress는 Testcontainers의 테스트 의존성에 제약을 추가했다.

| 대표 의존성 | 이전 | 변경 후 |
| --- | --- | --- |
| `org.springframework.boot:spring-boot` | 3.5.13 | 3.5.16 |
| `org.springframework:spring-core` | 6.2.17 | 6.2.19 |
| `org.springframework.security:spring-security-core` | 6.5.9 | 6.5.11 |
| `org.apache.tomcat.embed:tomcat-embed-core` | 10.1.53 | 10.1.59 |
| `com.fasterxml.jackson.core:jackson-databind` | 2.21.2 | 2.21.7 |
| `io.netty:netty-handler` | 4.1.132.Final | 4.1.137.Final |
| `org.postgresql:postgresql` | 42.7.10 | 42.7.12 |
| `org.apache.httpcomponents.client5:httpclient5` | 5.5.2 | 5.6.3 |
| `org.apache.httpcomponents.core5:httpcore5` | 5.3.6 | 5.4.3 |
| `ch.qos.logback:logback-core` | 1.5.32 | 1.5.34 |
| `org.apache.logging.log4j:log4j-api` | 2.24.3 | 2.25.5 |
| `org.apache.commons:commons-compress` | 1.24.0 | 1.28.0 |
| `org.apache.commons:commons-lang3` | 없음 | 3.18.0 |

## 남은 OSV 권고와 현재 사용 여부

| 권고 | 조건 | 코드 점검 결과 |
| --- | --- | --- |
| [CVE-2026-47890](https://spring.io/security/cve-2026-47890/) / GHSA-j9f9-w8pj-32f8 | SSE로 화면 조각을 전송 | SSE·FragmentsRendering 사용 없음 |
| [CVE-2026-47884](https://spring.io/security/cve-2026-47884/) / GHSA-pc63-qcmh-9cmg | XsltView와 암시적 뷰 이름 처리 | XsltView 사용 없음. 애플리케이션 컨트롤러는 REST 응답 |
| [CVE-2026-59281](https://spring.io/security/cve-2026-59281/) / GHSA-549f-4rpc-3rw9 | HTML escaping된 Errors를 취약한 방식으로 렌더링 | EscapedErrors·서버 HTML 뷰 사용 없음. 오류는 JSON 응답이며 프론트엔드에 raw HTML 삽입 코드 없음 |

위 3건은 현재 사용 경로에서는 공격 전제조건을 확인하지 못했지만 **수정 완료나 오탐으로 제거하지 않는다**. 공식 수정판은 Framework 7.0.9 또는 유료 지원 6.2.20이다. 현재 Boot 3.5에 Framework 7만 강제 삽입하지 않는다. 기능 추가 시 재평가하고, 지원되는 Boot 메이저 버전 이전 또는 유료 패치 적용을 별도 작업으로 진행해야 한다.

## OSV 결과 외에 확인한 공식 공지

- [CVE-2026-59413](https://spring.io/security/cve-2026-59413/): Actuator selector를 쿼리로 변경할 수 있다. 현재 `SecurityConfig`는 `/actuator/health`와 하위 경로를 모두 공개하고, 설정은 health/info만 노출한다. 구성요소별로 다른 접근 권한을 부여한 상태가 아니므로 현재 권한 우회 경로는 확인하지 못했다. 라이브러리 버전은 영향 범위에 있으므로 health 그룹·세부정보·경로별 인증을 바꾸기 전에 재검토해야 한다. Boot 3.5 수정판 3.5.18은 유료 지원이고 OSS 수정판은 4.0.10/4.1.3이다.
- [CVE-2026-59373](https://spring.io/security/cve-2026-59373/): Jedis Redis TLS 호스트명 검증. 현재 Redis/Jedis 의존성·설정 없음.
- [CVE-2026-59331](https://spring.io/security/cve-2026-59331/): RSocket Basic 인증 메모리 할당. 현재 RSocket 의존성·엔드포인트 없음.
- [CVE-2026-59330](https://spring.io/security/cve-2026-59330/), [CVE-2026-59333](https://spring.io/security/cve-2026-59333/): 공식 영향 범위가 각각 Security 7.0/7.1 및 7.1이며 현재 6.5 계열과 다르다.

공식 공지와 OSV 반영 시점이 다르므로 OSV의 잔여 3건을 전체 취약점 목록으로 해석하지 않는다.

## 재검증

- `cd frontend && npm audit --package-lock-only --json && npm test && npm run build`
- Java 21 및 Docker 환경에서 `./gradlew test bootJar`
- `./gradlew dependencies --configuration runtimeClasspath`와 `--configuration testRuntimeClasspath`로 실제 버전을 확인하고, 해당 Maven 좌표를 OSV에 다시 조회한다.
- Boot 갱신 시 위 버전 재정의가 더 오래된 라이브러리를 고정하지 않도록 비교하고 제거·갱신한다.

최종 검증: 백엔드 486개 테스트(실패·오류·건너뜀 0), 프론트엔드 84개 테스트 통과. `bootJar` 및 Vite 배포 빌드 성공. PostgreSQL·로컬 S3 대체 환경의 통합 테스트를 포함하며 실제 AWS 서버 검증은 아니다.
