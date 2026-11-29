FROM maven:3.9.0-eclipse-temurin-8

RUN apt-get update \
    && apt-get install -y --no-install-recommends xvfb xauth libgl1 libglx-mesa0 libxrandr2 mesa-utils \
    && rm -rf /var/lib/apt/lists/*
