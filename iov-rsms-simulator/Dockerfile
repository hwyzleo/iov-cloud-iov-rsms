# IOV-RSMS 国标监管平台模拟服务（测试设施）独立镜像
# 构建上下文：仓库根目录；需在上下文根目录提供 settings.xml 与 apache-maven-3.6.3-bin.tar.gz（Jenkins 流水线自动注入）
FROM eclipse-temurin:17-jdk AS builder

WORKDIR /build

COPY apache-maven-3.6.3-bin.tar.gz /tmp/
RUN tar -xzf /tmp/apache-maven-3.6.3-bin.tar.gz -C /opt

ENV MAVEN_HOME=/opt/apache-maven-3.6.3
ENV PATH="${MAVEN_HOME}/bin:${PATH}"

COPY settings.xml /root/.m2/settings.xml
COPY pom.xml ./
COPY iov-rsms-api/pom.xml iov-rsms-api/
COPY iov-rsms-api/src iov-rsms-api/src
COPY iov-rsms-service/pom.xml iov-rsms-service/
COPY iov-rsms-service/src iov-rsms-service/src
COPY iov-rsms-simulator/pom.xml iov-rsms-simulator/
COPY iov-rsms-simulator/src iov-rsms-simulator/src

RUN mvn -s /root/.m2/settings.xml -pl iov-rsms-simulator -am clean package -DskipTests

FROM eclipse-temurin:17-jre

# 与生产 ServiceDockerfile 一致的 JVM/时区参数；容器内存由 Jenkins docker run --memory 限制
ENV TZ=UTC \
    JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:MaxRAMPercentage=60 -XX:InitialRAMPercentage=40 -XX:MaxMetaspaceSize=256m -XX:+ExitOnOutOfMemoryError -XX:ActiveProcessorCount=2"

WORKDIR /app

COPY --from=builder /build/iov-rsms-simulator/target/iov-rsms-simulator-*.jar /app/app.jar

RUN mkdir -p /app/data

EXPOSE 13296 18089

# 仅健康检查使用 HTTP 查询 API（带运行时 API_TOKEN）；默认非生产、不暴露公网
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD curl -fsS -H "X-Simulator-Token: ${RSMS_SIM_API_TOKEN}" "http://127.0.0.1:${RSMS_SIM_HTTP_PORT:-18089}/api/rsms-sim/v1/stats" >/dev/null || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
