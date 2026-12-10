# Container image for hosting (planned: Render web service). Build: docker build -t ap-gift-backend .
# All configuration and secrets come from environment variables at run time; nothing secret is baked in.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q -DskipTests package && cp target/ap-gift-backend-*.jar app.jar

FROM eclipse-temurin:21-jre
# pg_dump/pg_restore for owner backups (Module 1); match or exceed the Neon PostgreSQL major version.
RUN apt-get update && apt-get install -y --no-install-recommends postgresql-client && rm -rf /var/lib/apt/lists/*
RUN useradd --system --uid 10001 apgift && mkdir -p /data/uploads /data/backups && chown -R apgift /data
USER apgift
WORKDIR /app
COPY --from=build /app/app.jar app.jar
ENV SPRING_PROFILES_ACTIVE=prod APP_STORAGE_DIR=/data/uploads BACKUP_DIR=/data/backups
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
