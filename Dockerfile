# Multi-stage build: JDK 21 compile → JRE 21 runtime (non-root)

FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew \
    && ./gradlew dependencies --no-daemon || true

COPY src ./src
RUN ./gradlew bootJar -x test --no-daemon \
    && JAR="$(find build/libs -name '*.jar' ! -name '*-plain.jar' | head -n 1)" \
    && cp "$JAR" /workspace/application.jar

FROM eclipse-temurin:21-jre-jammy AS runtime

RUN groupadd --system app \
    && useradd --system --gid app --home-dir /app --shell /usr/sbin/nologin app \
    && mkdir -p /app \
    && chown app:app /app

WORKDIR /app
COPY --from=build --chown=app:app /workspace/application.jar /app/application.jar

USER app
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/application.jar"]
