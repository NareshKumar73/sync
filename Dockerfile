FROM eclipse-temurin:25-jre-alpine
WORKDIR /app

# ffmpeg powers video thumbnail generation (ThumbnailService) - optional at
# runtime (video thumbnails just won't be available without it), but cheap
# to include here since Alpine ships it.
RUN apk add --no-cache ffmpeg

RUN mkdir -p /app/data/tmp

COPY target/sync-0.1.1.jar app.jar

EXPOSE 9005

HEALTHCHECK --interval=30s --timeout=3s --start-period=30s --retries=3 \
    CMD wget --no-verbose --tries=1 --spider http://localhost:9005/actuator/health || exit 1

ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-XX:+UseCompactObjectHeaders", "-jar", "app.jar"]
