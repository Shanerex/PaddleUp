# Build from the repository root: docker build -f server/Dockerfile .
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src/server
COPY server/.mvn .mvn
COPY server/mvnw server/pom.xml ./
RUN ./mvnw -q -B dependency:go-offline
COPY server/src src
RUN ./mvnw -q -B -DskipTests package && cp target/*.jar /app.jar

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 paddleup
WORKDIR /app
COPY --from=build /app.jar app.jar
COPY packs /app/packs
ENV PADDLEUP_PACKS_DIR=/app/packs \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
USER paddleup
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
