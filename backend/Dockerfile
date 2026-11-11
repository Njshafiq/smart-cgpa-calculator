# Multi-stage Dockerfile for Smart CGPA Backend
# Stage 1: Build the Spring Boot application
FROM maven:3.9.6-eclipse-temurin-21-jammy AS build
WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Runtime image with Eclipse Temurin Java 21 & Tesseract OCR
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

# Install Tesseract OCR and English training data
RUN apt-get update && apt-get install -y --no-install-recommends \
    tesseract-ocr \
    tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/*

# Set standard Linux Tesseract tessdata path
ENV TESSDATA_PREFIX=/usr/share/tesseract-ocr/5/tessdata
ENV PORT=8080

# Create non-root application user
RUN groupadd -r smartcgpa && useradd -r -g smartcgpa -m smartcgpa
RUN mkdir -p /app/uploads/marksheets && chown -R smartcgpa:smartcgpa /app

USER smartcgpa

COPY --from=build --chown=smartcgpa:smartcgpa /app/target/smart-cgpa-backend-*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
