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

# Install Tesseract OCR, English training data, and native dependencies
RUN apt-get update && apt-get install -y --no-install-recommends \
    tesseract-ocr \
    tesseract-ocr-eng \
    tesseract-ocr-osd \
    fontconfig \
    libtesseract4 \
    && rm -rf /var/lib/apt/lists/*

# Verify Tesseract installation, ensure English traineddata exists, and establish canonical symlinks
RUN echo "=== Verifying Tesseract OCR Installation & Language Data ===" && \
    tesseract --version && \
    ACTUAL_TESSDATA=$(find /usr/share -type f -name "eng.traineddata" -exec dirname {} + | head -n 1) && \
    if [ -z "$ACTUAL_TESSDATA" ] || [ ! -f "$ACTUAL_TESSDATA/eng.traineddata" ]; then \
        echo "FATAL: eng.traineddata is missing after package installation!" >&2 && exit 1; \
    fi && \
    echo "Found actual tessdata directory at: $ACTUAL_TESSDATA" && \
    mkdir -p /usr/share/tesseract-ocr/4.00 /usr/share/tesseract-ocr/5 && \
    if [ "$ACTUAL_TESSDATA" != "/usr/share/tesseract-ocr/4.00/tessdata" ] && [ ! -e "/usr/share/tesseract-ocr/4.00/tessdata" ]; then \
        ln -s "$ACTUAL_TESSDATA" /usr/share/tesseract-ocr/4.00/tessdata; \
    fi && \
    if [ "$ACTUAL_TESSDATA" != "/usr/share/tesseract-ocr/5/tessdata" ] && [ ! -e "/usr/share/tesseract-ocr/5/tessdata" ]; then \
        ln -s "$ACTUAL_TESSDATA" /usr/share/tesseract-ocr/5/tessdata; \
    fi && \
    if [ "$ACTUAL_TESSDATA" != "/usr/share/tessdata" ] && [ ! -e "/usr/share/tessdata" ]; then \
        ln -s "$ACTUAL_TESSDATA" /usr/share/tessdata; \
    fi && \
    chmod -R a+rX /usr/share/tesseract-ocr /usr/share/tessdata && \
    tesseract --list-langs | grep -qi "eng" || (echo "FATAL: 'eng' language not recognized by tesseract!" >&2 && exit 1) && \
    echo "Verified Tesseract languages:" && \
    tesseract --list-langs

# Point TESSDATA_PREFIX to the canonical verified tessdata directory on Ubuntu Jammy (4.00)
ENV TESSDATA_PREFIX=/usr/share/tesseract-ocr/4.00/tessdata
ENV PORT=8080

# Create non-root application user
RUN groupadd -r smartcgpa && useradd -r -g smartcgpa -m smartcgpa
RUN mkdir -p /app/uploads/marksheets && chown -R smartcgpa:smartcgpa /app

# Copy curriculum sources into container and ensure readable by smartcgpa
COPY --chown=smartcgpa:smartcgpa curriculum-sources /app/curriculum-sources
RUN chmod -R a+rX /app/curriculum-sources

# Build-time assertion: verify all required curriculum PDFs exist and are readable
RUN echo "=== Verifying Curriculum Sources in Runtime Image ===" && \
    test -f /app/curriculum-sources/R2021_CSE_Original.pdf || (echo "FATAL: R2021_CSE_Original.pdf is missing from /app/curriculum-sources!" >&2 && exit 1) && \
    test -f /app/curriculum-sources/R2021_CSE_Revised.pdf || (echo "FATAL: R2021_CSE_Revised.pdf is missing from /app/curriculum-sources!" >&2 && exit 1) && \
    test -f /app/curriculum-sources/R2021_IT.pdf || (echo "FATAL: R2021_IT.pdf is missing from /app/curriculum-sources!" >&2 && exit 1) && \
    echo "SUCCESS: All required curriculum PDFs verified in /app/curriculum-sources"

USER smartcgpa

COPY --from=build --chown=smartcgpa:smartcgpa /app/target/smart-cgpa-backend-*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
