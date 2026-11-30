# syntax=docker/dockerfile:1.7
ARG NODE_IMAGE=node:22.21.1-bookworm-slim
ARG MAVEN_IMAGE=maven:3.9.11-eclipse-temurin-21-noble
ARG JAVA_RUNTIME_IMAGE=eclipse-temurin:21.0.8_9-jre-noble

FROM ${NODE_IMAGE} AS css-build
WORKDIR /workspace
COPY package.json package-lock.json ./
RUN npm ci
COPY monitor/src/main/resources/static/css/input.css ./monitor/src/main/resources/static/css/input.css
COPY monitor/src/main/resources/templates ./monitor/src/main/resources/templates
COPY monitor/src/main/resources/static/js ./monitor/src/main/resources/static/js
RUN npm run build:css

FROM ${MAVEN_IMAGE} AS java-build
WORKDIR /workspace
COPY pom.xml ./pom.xml
COPY logcontext-protocol/pom.xml ./logcontext-protocol/pom.xml
COPY logcontext-spring-boot-starter/pom.xml ./logcontext-spring-boot-starter/pom.xml
COPY monitor/pom.xml ./monitor/pom.xml
RUN mvn -B -ntp dependency:go-offline -DexcludeReactor=true
COPY logcontext-protocol/src ./logcontext-protocol/src
COPY logcontext-spring-boot-starter/src ./logcontext-spring-boot-starter/src
COPY monitor/src ./monitor/src
COPY --from=css-build /workspace/monitor/src/main/resources/static/css/app.css \
    ./monitor/src/main/resources/static/css/app.css
RUN mvn -B -ntp verify

FROM ${JAVA_RUNTIME_IMAGE} AS runtime
WORKDIR /app
RUN groupadd --gid 10001 monitor \
    && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin monitor \
    && mkdir -p /data \
    && chown 10001:10001 /data
COPY --from=java-build --chown=10001:10001 /workspace/monitor/target/monitor.jar /app/monitor.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/monitor.jar"]
