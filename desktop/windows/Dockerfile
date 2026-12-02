# Strumenti per l'eseguibile Windows e le icone di Horizon Kinect desktop
FROM ubuntu:26.04
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      gcc-mingw-w64-x86-64 binutils-mingw-w64-x86-64 librsvg2-bin python3 nsis && rm -rf /var/lib/apt/lists/*
