# Stage 1: Build Angular frontend
FROM node:20-alpine AS frontend-build
WORKDIR /workspace/frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# Stage 2: Package Spring Boot backend (bundling built Angular UI into static/)
FROM maven:3.9.9-eclipse-temurin-17 AS backend-build
WORKDIR /workspace/backend
COPY backend/pom.xml ./
RUN mvn -B -DskipTests dependency:go-offline
COPY backend/src ./src
COPY --from=frontend-build /workspace/frontend/dist/recruiter-email-frontend/browser /workspace/frontend/dist/recruiter-email-frontend/browser
RUN mvn -B -DskipTests -Dexec.skip=true package

# Stage 3: Minimal JRE runtime
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup \
    && mkdir -p /app/data /app/uploads /app/pdf-archive/shared \
    && chown -R appuser:appgroup /app

COPY --from=backend-build --chown=appuser:appgroup /workspace/backend/target/*.jar /app/app.jar

USER appuser
EXPOSE 8080

ENV SERVER_PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC" \
    RESUME_DIR=/app/uploads \
    PDF_DAYS_DIR=/app/pdf-archive \
    SMTP_KEY_FILE=/app/data/.smtp.key \
    H2_CONSOLE_ENABLED=false

VOLUME ["/app/data", "/app/uploads", "/app/pdf-archive"]

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
