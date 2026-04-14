# syntax=docker/dockerfile:1.7
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# ---- dependency cache layer (invalidated only when a pom.xml changes) ----
COPY pom.xml .
COPY creditiq-bom/pom.xml creditiq-bom/
COPY libs/ingestion-trigger/pom.xml libs/ingestion-trigger/
COPY libs/staging-store/pom.xml libs/staging-store/
COPY libs/temporal-support/pom.xml libs/temporal-support/
COPY libs/source-connector-sdk/pom.xml libs/source-connector-sdk/
COPY connectors/filenet/pom.xml connectors/filenet/
COPY connectors/sharepoint/pom.xml connectors/sharepoint/
COPY connectors/s3/pom.xml connectors/s3/
COPY connectors/composite/pom.xml connectors/composite/
COPY services/publishworker/pom.xml services/publishworker/
COPY services/ingestiongatewayservice/pom.xml services/ingestiongatewayservice/
RUN --mount=type=cache,target=/root/.m2 \
    mvn -pl services/ingestiongatewayservice -am dependency:go-offline -q \
        -Dmaven.wagon.http.retryHandler.count=5 \
        -Dmaven.wagon.httpconnectionManager.ttlSeconds=120

# ---- full build ----
COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -pl services/ingestiongatewayservice -am -DskipTests package \
        -Dmaven.wagon.http.retryHandler.count=5 \
        -Dmaven.wagon.httpconnectionManager.ttlSeconds=120

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/ingestiongatewayservice/target/ingestiongatewayservice-*.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
