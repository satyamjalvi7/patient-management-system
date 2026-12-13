FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --create-home --uid 10001 appuser
WORKDIR /app
COPY target/first-aid-service-0.0.1-SNAPSHOT.jar app.jar
USER 10001:10001
EXPOSE 4006
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
