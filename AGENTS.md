# AGENTS.md — jipge-backend

> 먼저 공통 규칙 `../jipge-docs/agents/common.md`를 읽는다(없으면 https://github.com/team-soragae/jipge-docs 를 옆에 클론). 이 파일은 jipge-backend에만 해당하는 규칙이다. 자세한 협업 절차와 코드 규칙은 CONTRIBUTING.md, 설치는 README.md를 따른다.

jipge-backend는 Spring Boot API 서버다. 구글 OAuth 로그인·JWT 발급(JWKS 공개), 회원·동의·주거 프로필, 대화·턴·카드·핀, 비회원 세션·사용량 제한, 위험분석 이력을 담당한다. Project Part는 **플랫폼**, 담당·머지는 현식.

## 1. 명령어

```bash
cp .env.example .env          # 처음 한 번 (Windows: Copy-Item .env.example .env)
./gradlew bootRun             # 서버 실행 (포트 8080, 시작 시 Flyway 마이그레이션 적용)
./gradlew test                # 테스트 (jipge-infra의 DB와 Valkey가 켜져 있어야 함)
./gradlew build               # 컴파일 + 테스트
```

Windows에서는 `gradlew.bat`을 쓴다. Gradle은 항상 Wrapper로 실행한다. 작업을 마치면 `./gradlew build` 결과를 보고한다.

## 2. 패키지 구조

| 위치 | 내용 | 커밋 scope |
| --- | --- | --- |
| `src/main/java/com/soragae/jipge/domain/<도메인>/` | 도메인별 Controller, Service, Repository, DTO, Entity | 도메인 이름 (예: `member`) |
| `src/main/java/com/soragae/jipge/global/` | 공통 설정(`config`), 공통 Entity(`entity`), 예외 처리(`exception`), 공통 응답(`response`), 암호화(`crypto`), 요청 로그(`logging`) | `global` |
| `src/main/resources/db/migration/` | Flyway 마이그레이션 SQL | `db` |
| `src/test/java/com/soragae/jipge/` | 테스트 (`src/main`과 같은 패키지 구조) | 테스트 대상의 scope |

- 기능은 해당 도메인 패키지 안에서 작업한다. `global`을 바꾸면 PR에 영향 범위를 적는다.
- 다른 도메인의 Repository·Entity를 직접 쓰지 않고 그 도메인의 Service를 통해 접근한다.

## 3. 코드 규칙 (요약)

- Controller는 HTTP 처리, Service는 비즈니스 로직, Repository는 데이터 접근만 맡는다.
- 생성자 주입을 쓴다(필드 주입 금지). Entity를 API 응답에 직접 노출하지 않고 DTO를 쓴다.
- 입력값은 Bean Validation과 서비스 규칙으로 함께 검증한다.
- **인증 사용자 ID는 검증된 인증 컨텍스트에서 가져온다.** 요청 본문의 ID만으로 권한을 판단하지 않는다. 본인 리소스 검증은 서버에서 한다(NFR-002·003).
- 공통 예외 처리기는 스택 트레이스 대신 공통 오류 형식으로 응답한다(NFR-011·013).
- 외부 호출(AI 서버, 구글)을 긴 DB 트랜잭션 안에 넣지 않는다.
- 민감 필드(소득·자산, 토큰)가 `toString()`이나 로그에 나오지 않게 한다. 소득·자산·수급 정보는 암호화해 저장한다(`SensitiveDataCipher`, `SensitiveConditions`).

## 4. DB 마이그레이션 (Flyway)

- 파일: `src/main/resources/db/migration/V<번호>__<설명>.sql` (예: `V1__create_member_tables.sql`).
- `dev`에 머지된 마이그레이션 파일은 고치지 않는다(Flyway 검증 실패로 서버가 안 뜬다). 변경은 새 버전 파일로 한다.
- 다른 PR과 버전 번호가 겹치면 자기 파일 번호를 올린다.
- `ddl-auto: validate`이므로 Entity를 바꾸면 같은 PR에 마이그레이션을 넣는다.
- 테이블은 `jipge_back` 스키마에 만들어진다. 확장(PostGIS·pgvector)을 마이그레이션에서 설치하지 않는다.

## 5. 환경 변수

- `.env`에 두고 `application.yaml`에서 `${변수}`로 읽는다. 용도별 접두사(`DB_` 등)를 붙인다.
- 새 변수는 `.env.example`에 가상 값(`changethis` 등)으로 추가하고, PR 본문에 적어 팀원이 자기 `.env`에 추가하게 한다.
- 로컬 DB는 `localhost:15432`, 계정 `jipge_back`. 로컬 Valkey는 `localhost:16379`. 비밀번호는 `jipge-infra/.env`의 `JIPGE_BACK_DB_PASSWORD`.

## 6. 다른 레포와의 계약

- FastAPI와는 내부 API(`/internal/v1`: 턴 접수·완료·실패, 실행 접수·완료, 프로필·결과 조회)와 JWKS로 통신한다. 이 계약을 바꿀 때는 jipge-docs 명세를 먼저 고치고 소민과 협의한다.
- 프론트가 쓰는 API 응답 형식을 바꾸면 용현과 협의한다.
