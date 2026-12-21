FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 python3-pip python3-venv git nodejs npm build-essential \
    zip unzip poppler-utils jq patch && rm -rf /var/lib/apt/lists/*
COPY guest.py /opt/forge/guest.py
ENTRYPOINT ["/usr/bin/python3","-I","-B","/opt/forge/guest.py"]
