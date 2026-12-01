FROM eclipse-temurin:25.0.2_10-jre-alpine-3.22
WORKDIR /app

RUN mkdir -p /app/data/tmp

COPY target/sync-0.1.0.jar app.jar

EXPOSE 9005

HEALTHCHECK --interval=30s --timeout=3s --start-period=30s --retries=3 \
    CMD wget --no-verbose --tries=1 --spider http://localhost:9005/actuator/health || exit 1

ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-XX:+UseCompactObjectHeaders", "-jar", "app.jar"]
