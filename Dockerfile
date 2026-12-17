FROM node:22-bookworm-slim AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src/ ./src/
COPY --from=frontend /build/src/main/resources/static/ /build/src/main/resources/static/
RUN mvn -B package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN apt-get update \
    && apt-get install -y --no-install-recommends fontconfig fonts-liberation \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /build/target/pdf-0.1.0.jar ./pdf-0.1.0.jar
ENV SPRING_PROFILES_ACTIVE=prod \
    STORAGE_LOCATION=/tmp/pdfcore/uploads
USER 10001:10001
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC", "-jar", "/app/pdf-0.1.0.jar"]
