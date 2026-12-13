# Runtime image for the Vert.x REST server, built by the GitHub release workflow from the jar it
# has just built and tested. To build the server from source instead, use Dockerfile.vertx.
FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b

LABEL org.opencontainers.image.source="https://github.com/AbgarSim/sieve-aml" \
      org.opencontainers.image.title="Sieve REST server" \
      org.opencontainers.image.description="Open-source sanctions screening REST server (Vert.x)" \
      org.opencontainers.image.licenses="MIT" \
      org.opencontainers.image.url="https://sieveaml.org/"

WORKDIR /app
COPY app.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", \
    "-XX:+UseZGC", \
    "-XX:+ZGenerational", \
    "-Dio.netty.tryReflectionSetAccessible=true", \
    "--add-opens", "java.base/java.nio=ALL-UNNAMED", \
    "-jar", "app.jar"]
