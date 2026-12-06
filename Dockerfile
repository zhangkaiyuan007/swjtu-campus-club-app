# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /workspace

COPY project.yaml libs.versions.toml kotlin ./
COPY domain ./domain
COPY database ./database
COPY server ./server

RUN chmod +x ./kotlin && ./kotlin build

FROM eclipse-temurin:21-jre
WORKDIR /app

COPY --from=builder /workspace/build ./build
COPY project.yaml libs.versions.toml kotlin run ./
COPY domain/module.yaml ./domain/module.yaml
COPY database/module.yaml ./database/module.yaml
COPY server/module.yaml ./server/module.yaml
COPY --from=builder /root/.cache/JetBrains/Amper /root/.cache/JetBrains/Amper

ENV PORT=8080
ENV DEV_MODE=true
EXPOSE 8080

CMD ["./kotlin", "run", "-m", "server", "--jvm-args=--enable-native-access=ALL-UNNAMED"]
