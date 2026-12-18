FROM python:3.11-slim

RUN apt-get update && apt-get install -y --no-install-recommends \
    nodejs \
    npm \
    sqlite3 \
    bash \
    curl \
    ca-certificates \
    && rm -rf /var/lib/apt/lists/*

RUN useradd --create-home --shell /bin/bash --uid 10001 sandboxuser \
    && mkdir -p /workspace \
    && chown -R sandboxuser:sandboxuser /workspace

USER sandboxuser
WORKDIR /workspace

CMD ["sleep", "infinity"]
