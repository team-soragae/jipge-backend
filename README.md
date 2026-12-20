# Back-End

## 실행 준비

### 1. Temurin 21 준비

[ADOPTIUM](https://adoptium.net/temurin/releases/?version=21)에서 **Temurin 21** 설치 파일을 받아 `JAVA_HOME` 설정 진행 후 확인.

```bash
java -version
```

### 2. Infra 준비

[jipge-infra](https://github.com/team-soragae/jipge-infra)를 설치 후 README 문서를 기준으로 Docker 설정 진행 후 확인.

```bash
# jipge-infra 설치.
git clone https://github.com/team-soragae/jipge-infra.git
```
```bash
# Docker Container 확인.
docker ps
```

### 3. Server 준비

`jipge-infra` 폴더와 같은 위치에 설치.

```bash
# jipge-backend 설치.
git clone https://github.com/team-soragae/jipge-backend.git
```

### 4. Server 환경 설정

`jipge-backend` 폴더로 이동 후 진행.

```bash
cd jipge-backend
```
```bash
cp .env.example .env
```

보안을 위해 비밀번호는 GitHub로 공유하지 않으므로, 생성한 **.env** 파일의 `DB_PASSWORD`를 **jipge-infra**와 동일한지 확인 필요.

## 실행 방법

### 1. DB 실행

Docker를 실행 후 `jipge-infra` 폴더에서 실행.

```bash
docker compose up -d
```

### 2. 서버 실행

`jipge-backend` 폴더에서 실행.
```bash
./gradlew bootRun
```
- 첫 실행 시 파일 다운로드로 수분 소요.
- `Started JipgeApplication` 출력 시 정상 실행.
- 로컬 개발용 `local` 프로필로 실행되어 SQL이 로그에 출력됨. 파라미터 값은 `.env`에 `SQL_BIND_LOG_LEVEL=trace`를 넣었을 때만 출력됨. (`application-local.yaml`)
- `BUILD SUCCESSFUL`만 출력되고 `Started JipgeApplication`이 출력되지 않으면 실행 실패.
- **.env** 파일이 존재하고 값이 제대로 준비돼야 하고, **DB**가 제대로 실행되어 있어야 정상 동작.

### 3. 실행 확인

| 구분 | 주소 |
| --- | --- |
| Server 상태 | http://localhost:8080/actuator/health |
| Swagger 문서 | http://localhost:8080/swagger-ui/index.html |
