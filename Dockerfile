# 1단계: 빌드 (JDK 21)
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Gradle 설정을 먼저 복사해서 의존성 다운로드를 캐시한다. 코드만 바뀌면 이 단계는 다시 하지 않는다.
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null

# 테스트는 실제 DB가 필요해서 ./gradlew build(로컬·CI)에서 돌리고, 이미지 빌드에서는 실행 파일만 만든다.
COPY src ./src
RUN ./gradlew bootJar --no-daemon

# 2단계: 실행 (JRE 21)
FROM eclipse-temurin:21-jre
WORKDIR /app
ENV TZ=Asia/Seoul

# root가 아닌 일반 사용자로 실행한다.
RUN groupadd --system app && useradd --system --gid app app
COPY --from=build /workspace/build/libs/*.jar app.jar
USER app

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
