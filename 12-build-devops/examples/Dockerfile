# syntax=docker/dockerfile:1
# =============================================================================================
# Multi-stage Dockerfile cho order-service (12-build-devops/01-maven-gradle-docker-k8s-cicd.md, Phần 3.2).
#
# BUILD CONTEXT LÀ THƯ MỤC GỐC REPO (không phải thư mục examples), vì pom.xml của module có parent là
# ../../pom.xml. Chạy từ thư mục gốc repo:
#     docker build -f 12-build-devops/examples/Dockerfile -t oms/order-service:dev .
# File "Dockerfile.dockerignore" cạnh file này (BuildKit tự nhận) chỉ cho đúng 3 thứ vào context:
# pom.xml gốc, pom.xml của module và thư mục src – context nhỏ, không lọt target/, .git, secret.
#
# Cách khác hay dùng trong CI: build jar trên máy/runner trước rồi chỉ đóng gói → xem Dockerfile.jar.
# =============================================================================================

# ---------- Stage 1: build bằng Maven + JDK ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
# Copy pom TRƯỚC source: chỉ khi pom đổi thì layer tải dependency mới phải chạy lại.
COPY pom.xml ./pom.xml
COPY 12-build-devops/examples/pom.xml 12-build-devops/examples/pom.xml
# --mount=type=cache: giữ ~/.m2 giữa các lần build mà KHÔNG đưa nó vào image (tính năng BuildKit).
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -f 12-build-devops/examples/pom.xml dependency:go-offline
COPY 12-build-devops/examples/src 12-build-devops/examples/src
# Test đã chạy ở CI trước bước này (mvn verify), nên ở đây bỏ qua để build image nhanh.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -f 12-build-devops/examples/pom.xml package -DskipTests

# ---------- Stage 2: tách fat jar thành các layer ----------
FROM eclipse-temurin:21-jre AS extract
WORKDIR /extract
COPY --from=build /workspace/12-build-devops/examples/target/order-service.jar app.jar
# Boot 3.3+: jarmode "tools". (Boot 2.3–3.2 dùng: java -Djarmode=layertools -jar app.jar extract)
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# ---------- Stage 3: runtime – chỉ JRE + các layer, không có JDK/Maven/source ----------
# Thực tế nên ghim digest (eclipse-temurin:21-jre@sha256:...) để build tái lập được.
FROM eclipse-temurin:21-jre
WORKDIR /app
# Không chạy bằng root: container bị chiếm quyền thì kẻ tấn công cũng chỉ là user thường.
RUN groupadd --system spring && useradd --system --gid spring --no-create-home spring
# Thứ tự: ít đổi → hay đổi. Sửa code chỉ làm đổi layer "application" (vài chục KB), 3 layer trên lấy từ cache.
COPY --from=extract /extract/extracted/dependencies/ ./
COPY --from=extract /extract/extracted/spring-boot-loader/ ./
COPY --from=extract /extract/extracted/snapshot-dependencies/ ./
COPY --from=extract /extract/extracted/application/ ./
USER spring:spring
EXPOSE 8080
# Exec form (mảng JSON): java là PID 1, nhận SIGTERM trực tiếp → graceful shutdown chạy được.
# Shell form ("ENTRYPOINT java ...") thì /bin/sh là PID 1 và không chuyển SIGTERM cho java.
# Muốn thêm cờ JVM lúc chạy (K8s/compose) mà không build lại image: đặt biến môi trường JAVA_TOOL_OPTIONS.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "org.springframework.boot.loader.launch.JarLauncher"]
