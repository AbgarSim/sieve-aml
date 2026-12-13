# Runtime image for the Sieve MCP server (stdio), built by the GitHub release workflow from the
# jar it has just built and tested. Run it with: docker run -i --rm ghcr.io/abgarsim/sieve-mcp
FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b

LABEL io.modelcontextprotocol.server.name="io.github.AbgarSim/sieve" \
      org.opencontainers.image.source="https://github.com/AbgarSim/sieve-aml" \
      org.opencontainers.image.title="Sieve MCP server" \
      org.opencontainers.image.description="Screen names against official sanctions, PEP and watch lists from an AI assistant (MCP, stdio)" \
      org.opencontainers.image.licenses="MIT" \
      org.opencontainers.image.url="https://sieveaml.org/"

WORKDIR /app
COPY sieve-mcp.jar sieve-mcp.jar

ENTRYPOINT ["java", "-jar", "/app/sieve-mcp.jar"]
