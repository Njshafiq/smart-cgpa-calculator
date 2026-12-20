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
# Limit glibc malloc arenas: native Tesseract/Leptonica allocations otherwise
# fragment and inflate RSS on small (512MB) instances.
ENV MALLOC_ARENA_MAX=2
# Return freed native (Tesseract/Leptonica) memory to the OS promptly.
ENV MALLOC_TRIM_THRESHOLD_=65536
# Native (JNA) Tesseract threads: OpenMP defaults to host core count and
# thrashes on the 0.15-CPU free tier. The CLI path already sets this per
# process; the ENV covers the in-process native fallback too.
ENV OMP_THREAD_LIMIT=1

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

# Container-aware JVM sizing for Render's 512MB free tier. Without explicit
# flags the JVM default heap is only ~25% of the container limit (~128MB),
# which Spring Boot + Hibernate + PDFBox/Tesseract can OOM on; with no cgroup
# limit visible it can instead size for the host and get OOM-killed.
# Round 3 (Render emailed 21:24 IST 20 Dec: instance exceeded 512MB and
# auto-restarted during real-photo uploads): MaxRAMPercentage 65 -> 55
# (~281MB heap) because the container limit must ALSO cover metaspace,
# code cache, thread stacks, direct buffers, AWT/native image memory and
# the Tesseract CLI subprocess -- none of which count against the heap.
# Metaspace/code-cache caps stop those regions growing unbounded, and a
# smaller initial heap leaves headroom during startup+first parse.
# ExitOnOutOfMemoryError makes Render restart a clean process instead of
# leaving a zombie that never answers health checks.
# $JAVA_OPTS (set in Render -> Environment) is appended last so it can override.
ENTRYPOINT ["sh", "-c", "exec java -XX:MaxRAMPercentage=55.0 -XX:InitialRAMPercentage=30.0 -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m -XX:+ExitOnOutOfMemoryError -Djava.awt.headless=true -Djava.security.egd=file:/dev/./urandom $JAVA_OPTS -jar app.jar"]
