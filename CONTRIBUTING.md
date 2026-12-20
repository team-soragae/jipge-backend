# 협업 가이드 (jipge-backend)

> 팀 공통 규칙은 「집게(Jipge) Git 협업 규칙」과 「집게(Jipge) 코드 컨벤션」([jipge-docs](https://github.com/team-soragae/jipge-docs))을 따릅니다. 이 문서는 jipge-backend에 적용하는 방법을 정리한 것입니다.
>
> **표기 안내**: ✅ 확정 = 팀에서 이미 정한 규칙, 💡 제안 = 팀 합의가 필요한 권장안

## 1. 기본 원칙

- 모든 작업은 **Issue를 기준**으로 관리합니다. 작은 수정도 관련 Issue에 연결하거나 새 Issue를 만듭니다.
- **하나의 PR은 하나의 목적**만 담습니다. 리팩토링과 기능 변경을 섞지 않습니다.
- 다른 담당자의 코드나 공통 인터페이스를 바꿀 때는 해당 담당자와 먼저 협의합니다.
- 실제 개인정보, 등기부 원본, 인증 토큰, API Key, 운영 DB 덤프는 커밋하지 않습니다.
  모든 Repository가 Public이므로 테스트 데이터도 합성·비식별 데이터만 사용합니다.

## 2. GitHub Projects

- **Project**: [[집게] 주거 AI 에이전트](https://github.com/orgs/team-soragae/projects/1)
- Issue의 진행 상태와 관리 정보는 모두 Project 필드로 관리합니다. **Issue와 PR 본문에는 중복해서 적지 않습니다.**

| 필드 | 값 | 설정 시점 |
|---|---|---|
| Status | Backlog / Todo / In progress / In review / Done | 작업 흐름에 따라 변경 |
| Priority | P0 / P1 / P2 | Issue 등록 시 |
| Part | 추천 / 정책 / 계약 / 에이전트 / 플랫폼 / 공통 | Issue 등록 시 |
| Iteration | Project에 설정된 기존 반복 주기 사용 | 스프린트 계획 시 |
| Assignees | 작업 담당자 | Todo로 옮길 때 |
| Parent issue / Sub-issues | 큰 작업은 하위 Issue로 분할 | 필요 시 |

💡 작업이 막힌 상태(Blocked)는 Status가 아니라 라벨로 표시합니다. (라벨 정책 확정 후 적용)

### Part와 담당자 ✅

jipge-backend는 Project의 **플랫폼** Part이며, 담당은 **현식**입니다.

### 디렉터리와 커밋 scope 💡

| 디렉터리 | 내용 | 커밋 scope |
|---|---|---|
| `src/main/java/com/soragae/jipge/domain/<도메인>/` | 도메인별 Controller, Service, Repository, DTO, Entity | 도메인 이름 (예: `member`) |
| `src/main/java/com/soragae/jipge/global/` | 공통 설정(`config`), 공통 Entity(`entity`), 예외 처리(`exception`), 공통 응답(`response`) | `global` |
| `src/main/resources/db/migration/` | Flyway 마이그레이션 SQL | `db` |
| `src/test/java/com/soragae/jipge/` | 테스트 (`src/main`과 같은 패키지 구조) | 테스트 대상의 scope |

## 3. 작업 흐름

```
Issue 생성 → Project 등록·필드 설정 → 담당자 할당(Todo) → 브랜치 생성(In progress)
→ PR 생성(In review) → 리뷰·승인 → Squash and merge → Issue 종료(Done)
```

### ① Issue 생성
1. `jipge-backend` → **Issues → New issue**에서 템플릿을 선택합니다.
   - `[FEAT]` 기능 개발 / `[BUG]` 오류 수정 / `[TASK]` 설계·조사·환경 설정·리팩토링·문서
   - 영역은 제목에 쓰지 않고 Project의 **Part** 필드로 구분합니다.
2. 관련 요구사항 ID, 작업 내용, 완료 조건, 산출물을 적습니다.
   - 🔴 표시는 **요구사항 정의서에서 필수로 지정된 산출물에만** 붙입니다.

### ② Project 등록 및 필드 설정
1. Issue 오른쪽 사이드바의 **Projects**에서 `[집게] 주거 AI 에이전트`를 선택합니다.
2. **Part**는 **플랫폼**으로 설정하고 **Priority**를 정합니다. Status는 **Backlog**로 둡니다.
3. 스프린트에 포함되면 **Iteration**을 지정하고 Status를 **Todo**로 바꿉니다.

### ③ 담당자 할당
- 사이드바 **Assignees**에 담당자를 지정합니다. 원칙적으로 백엔드 담당(현식)이 맡습니다.
- 다른 Part 담당자가 jipge-backend를 수정해야 하면 Issue 댓글로 먼저 협의합니다.

### ④ 브랜치 생성 → Status: In progress
항상 최신 `dev`에서 분기합니다.

```bash
git switch dev
git pull --ff-only origin dev
git switch -c feat/12-member-signup
```

브랜치 이름: `<type>/<issue-number>-<short-description>` (영문 소문자와 하이픈, Issue 번호는 jipge-backend 기준)

| 브랜치 | 용도 |
|---|---|
| `main` | 검수된 통합 코드, 배포 기준 브랜치 (직접 Push 금지) ✅ |
| `dev` | 기본 브랜치, 개발 통합 (직접 Push 금지) ✅ |
| `feat/*` | 기능 개발 |
| `fix/*` | 버그 수정 |
| `refactor/*` | 동작 변경 없는 구조 개선 |
| `docs/*` | 문서 수정 |
| `test/*` | 테스트 추가 |
| `chore/*` | 설정·의존성·CI 등 관리 작업 |
| `hotfix/*` | 긴급 운영 장애 수정 |

```
feat/12-member-signup
fix/23-duplicate-email-error
refactor/31-common-error-response
test/30-member-service
chore/1-init-project
```

### ⑤ 커밋

형식: `<type>(<scope>): <subject>`

- scope는 선택입니다. 사용한다면 2장의 "디렉터리와 커밋 scope" 표를 따릅니다.
- 제목은 한글 또는 영어로 구체적으로 작성합니다. 72자 이내를 권장하고 마침표는 생략합니다.
- 변경 이유가 복잡하면 본문에 작성하고, 관련 Issue는 `Refs #12`로 연결합니다.
- 하나의 커밋에는 논리적으로 독립된 변경 하나만 담습니다.

| Type | 의미 |
|---|---|
| `feat` | 기능 추가·변경 |
| `fix` | 버그 수정 |
| `refactor` | 동작 변경 없는 구조 개선 |
| `docs` | 문서 변경 |
| `test` | 테스트 추가·수정 |
| `style` | 포맷 등 동작과 무관한 변경 |
| `perf` | 성능 개선 |
| `build` | 빌드·의존성 변경 (`build.gradle`, Gradle Wrapper) |
| `ci` | CI/CD 설정 변경 |
| `chore` | 기타 관리 작업 |
| `revert` | 기존 변경 되돌리기 |

```
feat(member): 회원 가입 API 추가
fix(member): 중복 이메일 가입 시 409 응답 반환
perf(db): 회원 이메일 검색 인덱스 추가
build: springdoc-openapi 버전 변경
feat(global)!: 공통 오류 응답 형식 변경
```

호환성이 깨지는 변경은 type 뒤에 `!`를 붙이고, PR에 변경 영향을 설명합니다. 필요하면 커밋 본문에 `BREAKING CHANGE: ...`를 남깁니다.

### ⑥ PR 생성 → Status: In review
1. 최신 `dev`를 반영하고 로컬 검사를 통과시킵니다.
   ```bash
   git fetch origin
   git merge origin/dev          # 충돌 해결 후 다시 테스트
   ./gradlew build               # 컴파일 + 테스트
   git push -u origin feat/12-member-signup
   ```
   - 테스트는 실제 DB에 접속합니다. jipge-infra의 DB를 켜고 `.env`를 준비한 뒤 실행합니다. (README 참고)
   - 들여쓰기·줄바꿈 등 편집기 설정은 `.editorconfig`를 따릅니다. IntelliJ IDEA는 기본 지원하고, VS Code는 EditorConfig 확장을 설치합니다.
   - 💡 포맷 자동 검사(Spotless 등)는 CI 구성 때 함께 검토합니다.
2. 💡 완료 기준(Definition of Done)을 확인합니다.
   - [ ] 요구사항과 검수 기준 충족
   - [ ] 정상·오류·경계값 테스트 완료
   - [ ] 바뀐 API 계약 문서(jipge-docs) 갱신
   - [ ] 민감정보 미포함, 권한 검증 완료
3. **base 브랜치를 `dev`** 로 지정해 PR을 만들고 템플릿을 작성합니다.
   - **PR 제목은 커밋 형식을 따릅니다.** (예: `feat(member): 회원 가입 API 추가`) Squash merge하면 PR 제목이 그대로 `dev`의 커밋 메시지가 됩니다.
   - 같은 Repository의 Issue는 `Closes #12`로 연결합니다. `dev`가 기본 브랜치이므로 Merge되면 Issue가 자동으로 닫힙니다.
   - 다른 Repository의 Issue는 `Refs team-soragae/jipge-ai#5` 형식으로 연결합니다.
   - 여러 PR이 필요한 Issue는 마지막 PR에서만 `Closes`를 사용하고, 나머지는 `Refs #12`를 씁니다.
   - 진행 중인 작업을 공유할 때는 Draft PR을 사용합니다.
4. 사이드바 **Reviewers**에 리뷰어를 지정합니다.

💡 PR은 가능한 한 작게 유지합니다. 자동 생성 파일(Gradle Wrapper 등)을 제외하고 400줄 이하를 권장합니다. (절대 기준은 아님)

### ⑦ 리뷰
- PR 작성자 외 **최소 1명 승인**이 필요합니다. ✅
- 승인 후 코드가 바뀌면 **다시 승인**받아야 합니다. ✅
- 모든 리뷰 대화(Conversation)를 **해결(Resolve)** 해야 Merge할 수 있습니다. ✅
- 다른 Repository와 맞물리는 인터페이스(7장)나 DB 스키마를 바꾸는 PR은 **영향받는 담당자의 리뷰**를 추가로 받습니다.
- 미해결 리뷰 의견, 테스트 실패, 보안 문제가 있으면 Merge하지 않습니다.
- 운영 장애 수정(`hotfix/*`)도 가능한 한 같은 리뷰·검사 절차를 따릅니다. 불가피하게 예외로 처리했다면 사유와 사후 검증 결과를 PR에 기록합니다.
- 💡 CI를 추가하면 CI 통과도 Merge 조건으로 둡니다.
  - 백엔드 최소 CI: 빌드, 테스트, 팀에서 정한 Java 포맷 검사
  - CI는 외부 API Key 없이 돌아가야 합니다. 외부 API는 Mock으로 대체하고(6장 테스트 참고), 테스트에 필요한 DB(PostGIS·pgvector)는 CI에서 따로 준비합니다.
- 💡 리뷰어 선정: 백엔드 담당 외 1명 이상을 지정합니다. API를 바꾸는 PR은 그 API를 사용하는 프론트엔드·AI 담당자를 포함합니다.

### ⑧ Merge ✅
- Feature 브랜치 → `dev`: **Squash and merge**
- `dev` → `main`: **Merge commit** (배포 시점)
- Rebase merge와 Auto-merge는 사용하지 않습니다.
- `main`, `dev`에는 직접 Push하지 않습니다.
- Merge 후 작업 브랜치는 삭제하고, 로컬 `dev`를 갱신합니다.
- 💡 최종 Merge 담당자는 팀 합의 후 적습니다. (jipge-ai는 소민)

### ⑨ Done 처리
- Merge되면 연결된 Issue가 닫힙니다.
- Project의 Status가 자동으로 **Done**이 되는지는 Project의 Workflows 설정(`Item closed`, `Pull request merged`)에 따라 다릅니다. 자동으로 바뀌지 않았다면 직접 **Done**으로 변경합니다.

## 4. Git 사용 주의 사항

- 공용 브랜치(`main`, `dev`)에는 강제 Push하지 않습니다. 개인 작업 브랜치의 rebase가 꼭 필요하면 협의 후 `--force-with-lease`만 사용합니다.
- 충돌은 작업자가 해결합니다. 다른 사람의 변경을 지우는 방식으로 해결하지 않습니다.
- `git add .` 전에 `git status`로 변경 목록과 민감정보 포함 여부를 확인합니다.
- 빌드 결과물(`build/` 등) 같은 자동 생성 파일과 개인정보가 담긴 파일은 커밋하지 않습니다.

## 5. 충돌과 오류를 줄이는 규칙

- **기능은 해당 도메인 패키지(`domain/<도메인>`) 안에서 작업합니다.** `global` 패키지(공통 설정·예외·응답)를 바꾸면 PR에 영향 범위를 적습니다.
- 💡 **다른 도메인의 Repository와 Entity를 직접 사용하지 않습니다.** 다른 도메인의 데이터가 필요하면 그 도메인의 Service를 통해 접근합니다.
- **의존성 추가는 작은 PR로 분리**합니다(`build: ...`). 필요성, 라이선스, Java·Spring Boot 버전 호환성을 검토하고 PR 본문에 추가 이유를 적습니다.
- **Java, Spring Boot, Gradle 버전**은 jipge-infra의 [VERSIONS.md](https://github.com/team-soragae/jipge-infra/blob/main/VERSIONS.md)를 따릅니다. 바꾸고 싶으면 배포 담당(혜빈)과 먼저 협의합니다. ✅
- **DB 마이그레이션(Flyway)**
  - `src/main/resources/db/migration/`에 `V<번호>__<설명>.sql` 형식으로 만듭니다. (예: `V1__create_member.sql`)
  - `dev`에 Merge된 마이그레이션 파일은 수정하지 않습니다. 이미 적용된 파일을 바꾸면 Flyway 검증이 실패해 서버가 시작되지 않습니다. 변경이 필요하면 새 버전 파일을 추가합니다.
  - `dev`를 반영했을 때 다른 PR과 버전 번호가 겹치면 자기 파일의 번호를 올립니다.
  - Entity를 바꾸면 같은 PR에 마이그레이션도 추가합니다. `ddl-auto: validate` 설정이라 Entity에 맞는 테이블·컬럼이 없거나 타입이 다르면 서버가 시작되지 않습니다.
  - 테이블은 `jipge_back` 스키마에 만들어집니다. PostGIS와 pgvector 확장은 jipge-infra가 DB를 처음 만들 때 설치합니다. `jipge_back` 계정은 확장을 설치할 권한이 없으므로, 새 확장이 필요하면 마이그레이션에 넣지 말고 배포 담당(혜빈)과 협의합니다.
- **환경 변수**는 `.env`에 두고 `application.yaml`에서 `${변수}`로 읽습니다. 이름에는 용도별 접두사(`DB_` 등)를 붙입니다.
  - 새 변수는 `.env.example`에도 추가합니다. 비밀번호·API Key 같은 비밀값은 `changethis` 같은 가상 값만 적습니다.
  - 기본값 없이 읽는 변수가 `.env`에 없으면 서버가 시작되지 않습니다. 새 변수를 추가한 PR은 본문에 적어 팀원이 자기 `.env`에 추가하게 합니다.
- 작업이 길어지면 `dev`를 자주 반영합니다. (`git fetch origin && git merge origin/dev`)

## 6. 코드 규칙 💡

「집게(Jipge) 코드 컨벤션」 v1.0(제안) 가운데 jipge-backend에 해당하는 규칙을 백엔드에 맞게 정리했습니다. 팀 합의에 따라 바뀔 수 있습니다.

### 코드 작성 원칙

- 가독성, 일관성, 테스트 가능성을 우선합니다. 포맷은 자동화하고, 리뷰에서는 설계와 동작에 집중합니다.
- 변수·메서드·클래스 이름은 영문으로 작성합니다. 주석과 문서는 한국어로 써도 됩니다.
- 이름은 역할이 드러나게 짓습니다. `data`, `temp`, `result` 같은 포괄적인 이름은 의미가 분명한 좁은 범위에서만 씁니다.
- 메서드 하나는 책임 하나만 갖습니다. 중첩 분기보다 조기 반환을 우선하고, 필요할 때만 추상화합니다.
- 매직 넘버 대신 의미 있는 상수나 설정을 사용합니다.
- 주석은 코드가 무엇을 하는지 반복하지 않고, 왜 그렇게 구현했는지 설명합니다.
- 공개 API는 입력, 출력, 주요 예외와 부작용을 문서화합니다. API 문서는 springdoc으로 만듭니다.
- 외부 입력과 LLM이 생성한 입력은 신뢰하지 않고 서버에서 검증합니다.
- 기존 코드의 대규모 포맷 변경은 기능 PR에 넣지 않고 별도 PR(`style: ...`)로 분리합니다.

### Java / Spring Boot

| 항목 | 규칙 | 예시 |
|---|---|---|
| 패키지 | 영문 소문자, 도메인별 패키지 | `com.soragae.jipge.domain.member` |
| 클래스·인터페이스 | PascalCase | `MemberService` |
| 메서드·변수 | camelCase | `getUserProfile` |
| 상수 | UPPER_SNAKE_CASE | `MAX_UPLOAD_SIZE` |
| 클래스 역할 | 역할 접미사 | `Controller`, `Service`, `Repository`, `Request`, `Response` |
| 테스트 클래스 | `<대상>Test` | `MemberServiceTest` |
| 들여쓰기 | 탭 (Spring 공식 스타일) | `.editorconfig`가 편집기에 자동 적용 |
| 줄 길이 | 120자 권장 | 포맷터를 정하면 그 설정 우선 |
| 설정 파일(YAML) | 공백 2칸, 탭 금지 | `application.yaml` |

- Controller는 HTTP 요청 처리, Service는 비즈니스 로직, Repository는 데이터 접근을 담당합니다.
- 생성자 주입을 우선하고 필드 주입은 피합니다.
- Entity를 API 응답에 직접 노출하지 않고 DTO를 사용합니다.
- 입력값 검증은 Bean Validation과 서비스 규칙을 함께 적용합니다.
- 인증 사용자 ID는 검증된 인증 컨텍스트에서 가져옵니다. 요청 본문에 있는 ID만으로 권한을 판단하지 않습니다.
- 회원·비회원 접근 제한은 화면 표시와 별개로 서버에서도 검증합니다.
- 공통 예외 처리기는 내부 스택 트레이스 대신 공통 오류 형식으로 응답합니다.
- 트랜잭션 경계를 명확히 합니다. 외부 AI 요청을 긴 DB 트랜잭션에 포함하지 않도록 주의합니다.
- 민감 필드가 DTO의 `toString()`이나 로그에 노출되지 않도록 합니다.
- record 사용 여부와 Lombok 사용 규칙은 백엔드 담당(현식)과 협의합니다.

### API와 데이터

| 항목 | 규칙 |
|---|---|
| HTTP API | 리소스 중심 URL, 알맞은 HTTP method와 status |
| JSON 필드 | camelCase (jipge-docs API 명세서 v2.0). 다른 표기를 쓰는 외부 API와는 경계의 DTO에서 명시적으로 매핑 |
| Enum | UPPER_SNAKE_CASE (예: `NEED_MORE_INFO`) |
| ID | 문자열로 전달하고 서버에서 생성·검증. 요청은 `X-Request-ID` 헤더(오류 응답의 `requestId`)로 추적 |
| 날짜 | `YYYY-MM-DD` (`LocalDate`) |
| 시간 | ISO 8601, offset 포함. 저장은 UTC, 화면 표시는 KST. DB는 `timestamptz`, Java는 `OffsetDateTime`이나 `Instant`를 쓰고, offset이 없는 `LocalDateTime`은 API·DB의 시간 값에 쓰지 않음 |
| 금액 | 정수 원 단위 (`Long`, DB `bigint`). 단위가 다른 기존 계약(추천 모듈의 만원 단위 등)과는 경계에서 변환 |
| 누락값 | null, 빈 배열, 필드 생략의 의미를 구분. 0과 false는 누락으로 보지 않음 |
| 오류 응답 | Problem Details(`application/problem+json`): `type`, `title`, `status`, `code`, `detail`(사용자용 문구, 정책정의서 13절), `retryable`, `requestId`. 검증 실패는 `errors`에 필드 목록. AI 서버와 같은 형식이며 명세는 jipge-docs API 명세서 |

- 기존 도메인 입출력 명세를 임의로 바꾸지 않습니다. 요청·응답 스키마는 `jipge-docs/interfaces/`에 기록하고 코드와 함께 변경합니다.

### AI 서버 연동

AI 서버(jipge-ai)는 프론트엔드가 직접 호출하기도 하고, 백엔드를 거쳐 호출하기도 합니다. 💡 기능별 호출 경로는 jipge-docs 명세에 적습니다.

**공통**

- 프론트엔드가 두 서버의 응답을 같은 방식으로 처리할 수 있도록, 백엔드와 AI 서버는 같은 오류 응답 형식과 같은 요청 추적 방식을 씁니다.
- 백엔드도 AI 서버처럼 `X-Request-ID` 헤더 값을 이어받거나 새로 만들어 로그, 오류 응답, 응답 헤더에 넣습니다.

**백엔드를 거쳐 호출할 때** (프론트엔드 → 백엔드 → AI 서버)

- AI 서버에 보내는 `user_id`는 검증된 인증 컨텍스트에서 가져옵니다.
- 같은 요청 ID를 `X-Request-ID` 헤더로 AI 서버에 넘깁니다. AI 서버는 영문·숫자와 `.`, `_`, `-`로 된 64자 이내 값만 이어받으므로 UUID 같은 형식을 씁니다.
- AI 서버 주소 같은 연결 정보는 코드에 적지 않고 환경 변수로 받습니다.
- 타임아웃, 최대 호출 횟수, 재시도 상한은 설정으로 관리합니다. 자동 재시도는 읽기 요청에만 제한적으로 적용하고, 변경 요청에는 중복 방지 계약을 적용합니다.
- AI 서버 연결 실패나 타임아웃도 공통 오류 형식으로 응답합니다.

**프론트엔드가 직접 호출할 때** (프론트엔드 → AI 서버)

- 요청이 백엔드를 거치지 않으므로, AI 서버가 백엔드의 인증 결과로 사용자를 확인할 수 있게 합니다. 요청 본문의 `user_id`만으로 사용자를 판단하지 않습니다.
- 💡 인증 정보를 AI 서버에 넘기는 방법(토큰 형식, 검증 방법)은 AI 담당과 협의해 jipge-docs에 기록합니다.

### 테스트

- 정상·경계값·누락·오류 케이스를 검증합니다. 권한과 개인정보 관련 기능에는 실패해야 하는 경우의 테스트(부정 테스트)도 추가합니다.
- Arrange–Act–Assert(준비–실행–검증) 구조를 권장합니다.
- AI 서버 같은 외부 API는 Mock으로 대체해, 외부 API Key 없이 테스트가 돌아가게 합니다.
- 관련 요구사항 ID와 테스트 결과는 PR 템플릿의 "관련 요구사항", "테스트 및 검증 결과"에 적어 추적할 수 있게 합니다.

### 로그

- `System.out.println` 대신 로거(SLF4J)를 사용합니다.
- 로그 레벨은 DEBUG(개발 상세), INFO(정상 흐름), WARN(복구 가능한 문제), ERROR(실패) 기준으로 씁니다.
- 요청 ID, 상태, 처리 시간, 오류 코드 중심으로 기록합니다.
- 로그에 남기면 안 되는 값은 8장을 따릅니다.

## 7. Repository 간 변경

- 다른 Repository와 맞물리는 인터페이스(API, SSE 이벤트, 카드, 에러 응답)를 바꾸기 전에 **jipge-docs의 관련 명세를 먼저 수정**하고 사용하는 쪽 담당자와 협의합니다.
- 호환되는 변경을 먼저 배포하고, 사용하는 쪽이 전환한 뒤 이전 필드를 제거합니다.
- 여러 Repository에 걸친 PR은 서로 링크하고, Merge·배포 순서와 호환성을 PR에 적습니다.
- 💡 백엔드 Dockerfile은 이 Repository에 두고, 공통 배포 설정은 jipge-infra에 둡니다. Dockerfile의 Java 이미지는 VERSIONS.md를 따릅니다(`eclipse-temurin:21`).

## 8. 보안 및 개인정보

- API Key, 비밀번호, 토큰은 `.env`에만 둡니다. `.env`는 git에서 제외되어 있고, `.env.example`에는 변수 이름과 가상 값만 적습니다.
- 환경별 설정은 프로필별 설정 파일로 나눕니다(`application-prod.yaml` 등). 설정 파일에는 비밀정보를 적지 않고 `${변수}`로 환경 변수에서 읽습니다.
- 실제 사용자 정보, 실제 계약서·등기부 원본은 코드, 테스트, Issue, PR, 로그에 올리지 않습니다.
- 사용자 메시지 전체, 소득·자산, 원본 문서, 토큰과 API Key를 기본 로그에 남기지 않습니다.
- SQL을 출력하는 로그는 로컬 개발용 `local` 프로필(`application-local.yaml`)에만 둡니다. SQL 파라미터 값은 사용자 메시지·대화 조건이 그대로 담기므로 `local` 프로필에서도 기본으로 출력하지 않고, 자기 `.env`에 `SQL_BIND_LOG_LEVEL=trace`를 넣었을 때만 출력합니다(합성 데이터로만 사용). 기본 설정은 SQL도 값도 출력하지 않으므로, 프로필을 지정하지 않고 실행해도 개인정보가 로그에 남지 않습니다. `./gradlew bootRun`은 다른 프로필을 지정하지 않으면 `local`로 실행됩니다.
- 비밀정보가 커밋되었다면 **즉시 폐기하고 재발급**한 뒤 노출 범위를 확인합니다. 커밋 삭제만으로는 해결되지 않습니다.
