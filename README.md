# spring-dev-mcp

[![Java](https://img.shields.io/badge/Java-17%2B-blue.svg)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.x%20%7C%204.x-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

[//]: # ([![JitPack]&#40;https://jitpack.io/v/sky7214sky72/spring-dev-mcp.svg&#41;]&#40;https://jitpack.io/#sky7214sky72/spring-dev-mcp&#41;)


로컬에서 실행 중인 Spring Boot 애플리케이션의 API별 SQL 실행 내역(N+1 의심 구간, 호출 자바 파일 및 줄 번호, 트랜잭션 활성 여부)과
프로퍼티 최종 적용 출처를 Claude Desktop, Gemini CLI 같은 로컬 MCP 클라이언트가 직접 조회해 원인과 수정 코드를 제시할 수 있도록 연결하는 개발 전용 Spring Boot Starter입니다.

---

## 왜 필요한가

- **콘솔 SQL 로그 추적 한계 해소**: 단일 API 요청에서 수십 건의 쿼리가 발생할 때 반복 실행(N+1) 원인과 발생 지점을 로그만으로 찾기 어렵습니다.
- **디버깅 컨텍스트 수동 복사 제거**: SQL 로그와 해당 쿼리를 유발한 Java 클래스를 일일이 찾아 AI 클라이언트에 붙여넣는 반복 작업을 없앱니다.
- **설정 덮어쓰기 원인 즉시 파악**: `application.yml`, 프로필별 설정, 환경변수가 혼재할 때 특정 키가 어느 파일에서 최종 적용되었는지 한 번에 조회합니다.
- **의존성 충돌 제로**: Spring AI나 외부 MCP SDK를 포함하지 않고 순수 Spring Web 기반 JSON-RPC 2.0 엔드포인트로 구현해 기존 프로젝트의
  라이브러리 버전을 건드리지 않습니다.

---

## 빠른 시작 (3단계)

### 1. 의존성 추가 (`build.gradle`)

운영 빌드 산출물(JAR)에 포함되지 않도록 `developmentOnly`로 선언하는 것을 권장합니다.

```groovy
repositories {
    mavenCentral()
    maven { url '[https://jitpack.io](https://jitpack.io)' }
}

dependencies {
    developmentOnly 'com.github.sky7214sky72.spring-dev-mcp:spring-dev-mcp-starter:v0.1.0'
}
```

### 2. 로컬 프로필 활성화 (`application-local.yml`)

기본값은 비활성화(`false`)이므로 로컬 설정 파일에서 명시적으로 활성화해야 동작합니다.

```yaml
dev:
  mcp:
    enabled: true
    base-package: com.example.myproject # 호출 코드 줄 번호를 추적할 루트 패키지
```

### 3. 로컬 AI 클라이언트 연결

애플리케이션 실행(기본 `8080` 포트) 후 사용하는 MCP 클라이언트에 아래 설정을 추가합니다.

**Claude Desktop (`claude_desktop_config.json`)**

```json
{
  "mcpServers": {
    "spring-dev-mcp": {
      "command": "npx",
      "args": [
        "-y",
        "mcp-remote",
        "[http://127.0.0.1:8080/dev-mcp/mcp](http://127.0.0.1:8080/dev-mcp/mcp)"
      ]
    }
  }
}
```

**Gemini CLI (`.gemini/settings.json`)**

```json
{
  "mcpServers": {
    "spring-dev-mcp": {
      "httpUrl": "[http://127.0.0.1:8080/dev-mcp/mcp](http://127.0.0.1:8080/dev-mcp/mcp)"
    }
  }
}
```

---

## 실전 질문 예시

API를 한 번 호출한 뒤 AI 클라이언트에서 아래와 같이 바로 질문할 수 있습니다.

> "방금 호출한 API 중 N+1이 의심되는 트레이스를 상세 조회해 줘. 어떤 자바 파일 몇 번째 줄 때문에 쿼리가 반복됐는지 짚어주고, Fetch Join으로 개선한 코드까지
> 작성해 줘."

> "최근 API 기록 20개를 확인해서 `@Transactional` 밖(OSIV 구간)에서 지연 로딩 쿼리가 실행된 API가 있는지 찾아줘."

> "현재 `spring.datasource.url`과 `spring.jpa.open-in-view` 값이 어느 yml 파일에서 최종 적용됐는지 출처를 표로 정리해 줘."

---

## 제공 MCP 도구 (`POST /dev-mcp/mcp`)

| 도구명                  | 입력 파라미터                            | 반환 정보                                                                                       |
|:------------------------|:-----------------------------------------|:------------------------------------------------------------------------------------------------|
| `getRecentApiTraces`    | `limit` (int), `onlySuspected` (boolean) | 최근 호출된 API URI, HTTP 상태 코드, 소요 시간(ms), 총 쿼리 수, N+1 의심 여부 목록              |
| `inspectTraceDetail`    | `traceId` (string)                       | 해당 요청의 실행 SQL 전체 순서, 동일 구문 반복 횟수, 호출 자바 파일·줄 번호, 트랜잭션 활성 여부 |
| `explainPropertyOrigin` | `propertyKey` (string)                   | 전체 `PropertySources`를 탐색해 최종 적용된 설정 출처(1순위)와 덮어씌워진 하위 출처 목록        |
| `clearTraces`           | 없음                                     | 코드 수정 후 재테스트를 위한 인메모리 트레이스 버퍼 초기화                                      |

---

## 운영 환경 안전장치 및 설계 원칙

실수로 운영 환경에 라이브러리가 포함되더라도 서비스에 영향을 주지 않도록 3단계 방어 구조를 적용했습니다.

1. **Opt-In 화이트리스트 활성화**:
   `@ConditionalOnProperty(prefix = "dev.mcp", name = "enabled", havingValue = "true", matchIfMissing = false)`
   로 설정되어 `dev.mcp.enabled=true`가 없으면 관련 빈을 전혀 생성하지 않습니다.
2. **루프백 IP 외 전면 차단**: `/dev-mcp/**` 엔드포인트는 `127.0.0.1` 및 `::1` 이외의 외부 IP 요청을 `403 Forbidden`으로 즉시
   거부합니다.
3. **민감정보 자동 마스킹**: 프로퍼티 출처 조회 시 키 이름에 `password`, `secret`, `key`, `token`, `credential`이 포함된 값과
   `jdbc:` 연결 문자열의 호스트·계정 정보를 `******`로 마스킹합니다.
4. **고정 메모리 상한**: 장시간 로컬 서버 구동 시에도 OOM이 발생하지 않도록 최근 요청 트레이스는 최대 50건, 단일 요청당 SQL 상세 기록은 최대 200건으로
   제한합니다.

---

## 설정 옵션 레퍼런스

| 프로퍼티                       | 기본값  | 설명                                                           |
|:-------------------------------|:--------|:---------------------------------------------------------------|
| `dev.mcp.enabled`              | `false` | 스타터 기능 활성화 여부                                        |
| `dev.mcp.base-package`         | `""`    | `StackWalker`가 호출 줄 번호를 추출할 애플리케이션 기본 패키지 |
| `dev.mcp.max-traces`           | `50`    | 인메모리 링 버퍼에 보관할 최대 API 요청 수                     |
| `dev.mcp.max-sql-per-trace`    | `200`   | 단일 API 요청당 상세 기록할 최대 SQL 개수                      |
| `dev.mcp.n-plus-one-threshold` | `3`     | 동일 SQL + 동일 호출 지점 반복 시 N+1로 판별할 최소 실행 횟수  |

---

## 개발 로드맵

- [x] 멀티모듈 Gradle 구성 (`spring-dev-mcp-starter`, `sample-app`)
- [x] 코어 모델 및 `ThreadLocal` 기반 요청 컨텍스트 (`CapturedSql`, `CompletedTrace`, `RequestTraceContext`)
- [x] 스레드 안전 고정 크기 링 버퍼 (`BoundedTraceRingBuffer`)
- [x] 정규화 SQL + 호출 위치 조합 N+1 판별기 (`NPlusOneDetector`)
- [ ] Hibernate `StatementInspector` 및 `StackWalker` 호출 위치 추적 (`SqlCaptureInspector`,
  `RequestTraceFilter`)
- [ ] 루프백 IP 가드 및 민감정보 마스킹 (`LoopbackIpGuard`, `SensitiveDataMasker`)
- [ ] MCP JSON-RPC 2.0 컨트롤러 및 도구 4종 (`DevMcpToolService`, `McpJsonRpcController`)
- [ ] 조건부 자동 설정 및 기존 `StatementInspector` 체이닝 (`DevMcpAutoConfiguration`, `DevMcpProperties`)
- [ ] `sample-app` N+1 재현 예제 및 JitPack `v0.1.0` 첫 릴리즈

---

## 기여 및 라이선스

버그 리포트, 기능 제안, Pull Request 모두 환영합니다. 본 프로젝트는 [MIT License](LICENSE)를 따릅니다.