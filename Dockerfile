FROM eclipse-temurin:25-jdk-noble AS build

WORKDIR /workspace

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl \
    && rm -rf /var/lib/apt/lists/*

COPY kotlin project.yaml ./
COPY android-app/module.yaml android-app/module.yaml
COPY core/module.yaml core/module.yaml
COPY core/src/ core/src/
COPY server/module.yaml server/module.yaml
COPY server/src/ server/src/

RUN sed -i 's/\r$//' ./kotlin \
    && KOTLIN_CLI_JAVA_HOME="$JAVA_HOME" bash ./kotlin package -m server

FROM eclipse-temurin:25-jre-noble

WORKDIR /app

RUN install -d -m 0750 -o 10001 -g 10001 /var/lib/litetodo

COPY --from=build /workspace/build/tasks/_server_executableJarJvm/server-jvm-executable.jar /app/server.jar

ENV LITE_TODO_HOST=0.0.0.0 \
    LITE_TODO_PORT=8080 \
    LITE_TODO_STATE_FILE=/var/lib/litetodo/server-state.json

USER 10001:10001
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/server.jar"]
