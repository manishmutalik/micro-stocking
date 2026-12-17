# syntax=docker/dockerfile:1
# Builds and runs the backend (Spring Boot, Java 21).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
RUN ./gradlew --no-daemon --version >/dev/null
COPY . .
# Downloaded dependencies stay in a BuildKit cache between local builds, and Gradle retries
# longer when Maven Central answers 429 Too Many Requests (it rate-limits shared CI runners).
RUN --mount=type=cache,target=/root/.gradle/caches \
    ./gradlew --no-daemon \
      -Dorg.gradle.internal.repository.max.retries=6 \
      -Dorg.gradle.internal.repository.initial.backoff=2000 \
      :app:bootJar -x test

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /src/app/build/libs/app.jar ./app.jar
RUN useradd --system microstock
USER microstock
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
