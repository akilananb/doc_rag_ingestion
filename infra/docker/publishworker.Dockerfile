FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*

# ---- dependency cache layer (invalidated only when a pom.xml changes) ----
COPY mvnw mvnw.cmd ./
COPY .mvn .mvn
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
COPY services/ingestiongatewayservice/pom.xml services/ingestiongatewayservice/
COPY services/publishworker/pom.xml services/publishworker/
RUN chmod +x mvnw && \
		./mvnw -pl services/publishworker -am dependency:go-offline -q \
			-Dmaven.wagon.http.retryHandler.count=5 \
			-Dmaven.wagon.httpconnectionManager.ttlSeconds=120

# ---- full build ----
COPY . .
RUN ./mvnw -pl services/publishworker -am -DskipTests package \
	-Dmaven.wagon.http.retryHandler.count=5 \
	-Dmaven.wagon.httpconnectionManager.ttlSeconds=120

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/publishworker/target/publishworker-*.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
