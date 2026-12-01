# Strumenti per costruire Horizon OS Tablet (immagine GSI Android modificata)
FROM ubuntu:26.04
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      zip unzip e2fsprogs erofs-utils android-sdk-libsparse-utils aapt apksigner zipalign \
      librsvg2-bin python3 python3-pil fonts-noto-core openjdk-21-jdk-headless android-sdk-platform-23 dalvik-exchange ca-certificates \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /t
