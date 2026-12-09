# 12-build-devops – Code mẫu: Maven, Docker, docker-compose, Kubernetes, CI

Module này là một app Spring Boot nhỏ tên **order-service** (web + actuator + jdbc), dùng làm "vật mẫu" cho cả quy trình đóng gói và vận hành trong `01-maven-gradle-docker-k8s-cicd.md`:

- Actuator **liveness/readiness** đúng nguyên tắc: liveness không phụ thuộc DB, readiness có DB.
- **Graceful shutdown** và **relaxed binding** (biến môi trường → property), có test chứng minh.
- **Dockerfile multi-stage** với layered jar (`-Djarmode=tools`, Boot 3.3+), user non-root, exec-form ENTRYPOINT; `Dockerfile.jar` cho kiểu "CI build jar trước"; `.dockerignore`.
- **docker-compose.yml**: app + PostgreSQL.
- **k8s/**: Deployment (resources, 3 probe, preStop, rolling update), Service, ConfigMap + Secret (giá trị demo).
- **ci/ci.yml**: ví dụ GitHub Actions (build/test → image → quét Trivy). File này cố ý **không** nằm trong `.github/` nên không chạy.

## Chạy test và chạy app

```bash
# Test (không cần Docker)
mvn -q -f 12-build-devops/examples/pom.xml test

# Chạy app trên máy (H2 in-memory), rồi mở http://localhost:8080/actuator/health/readiness
mvn -q -f 12-build-devops/examples/pom.xml spring-boot:run

# Đóng gói fat jar (layered) và xem các layer
mvn -q -f 12-build-devops/examples/pom.xml package
java -Djarmode=tools -jar 12-build-devops/examples/target/order-service.jar list-layers
```

**IntelliJ**: mở `pom.xml` ở thư mục gốc repo, bấm Run cạnh `OrderServiceApplication.main` hoặc cạnh từng test.
**Windows bị lỗi dấu tiếng Việt** trên console: đặt `MAVEN_OPTS=-Dstdout.encoding=UTF-8` trước khi chạy `mvn`.

| File | Minh họa gì | Phần trong file .md | Lệnh chạy |
|---|---|---|---|
| `ProbesTest` | Liveness chỉ có `livenessState`, readiness có `db`; app tự báo REFUSING_TRAFFIC thì readiness 503, liveness vẫn 200 | 5.4 | `test -Dtest=ProbesTest` |
| `GracefulShutdownTest` | Tắt app khi có request 1,5 s đang chạy, request vẫn trả 200; `close()` chờ ~1–1,6 s | 5.5 | `test -Dtest=GracefulShutdownTest` |
| `ConfigBindingTest` | `APP_EXCHANGE_BASE_URL` → `app.exchange.base-url` → record `ExchangeProperties` | 5.3, 7 | `test -Dtest=ConfigBindingTest` |
| `Dockerfile` (+ `Dockerfile.dockerignore`) | Multi-stage: Maven build → tách layer → JRE runtime, non-root | 3.2 | xem mục Docker |
| `Dockerfile.jar` (+ `.dockerignore`) | Chỉ đóng gói jar đã build sẵn | 3.2, 6 | xem mục Docker |
| `docker-compose.yml` | App + PostgreSQL, cấu hình bằng environment, `stop_grace_period`, giới hạn memory | 3, 4, 7 | `docker compose up --build` |
| `k8s/*.yaml` | Deployment / Service / ConfigMap / Secret | 5.1–5.6 | `kubectl apply -f k8s/` |
| `ci/ci.yml` | Pipeline GitHub Actions | 6.1–6.4 | (mẫu, copy vào `.github/workflows/`) |

### Thứ tự gợi ý và thí nghiệm "chọc ngoáy"

1. **ProbesTest**: thêm `db` vào `management.endpoint.health.group.liveness.include` trong `application.yml`. Test đỏ. Hãy hình dung DB chập chờn làm K8s restart mọi pod cùng lúc.
2. **GracefulShutdownTest**: đổi `--server.shutdown=graceful` thành `immediate`. Request đang chạy bị cắt, client nhận `ConnectException` (đã chạy thử).
3. **ConfigBindingTest**: đổi key thành `APP_EXCHANGEBASE_URL`, `baseUrl` thành `null` (đã chạy thử).
4. **Docker**: sửa một dòng trong `OrderController` rồi build lại image. Ở stage runtime, các bước `COPY .../dependencies/` thường hiện `CACHED` (BuildKit so theo nội dung), chỉ layer `application` đổi, nên push/pull chỉ phải tải vài chục KB. Đó là lợi ích của layered jar.
5. **docker-compose**: khi app đang chạy, `docker compose stop postgres`. Readiness treo rồi fail, liveness vẫn 200 (xem "Kết quả đã kiểm chứng" bên dưới).

## Docker

`pom.xml` của module có parent là `../../pom.xml`, nên **build context phải là thư mục gốc repo** nếu muốn build trọn trong Docker. Có hai cách:

```bash
# Cách 1 – build trọn trong Docker (multi-stage, image maven:3.9-eclipse-temurin-21). Chạy từ GỐC REPO:
docker build -f 12-build-devops/examples/Dockerfile -t oms/order-service:dev .
#   Dockerfile.dockerignore (BuildKit tự nhận vì cùng tên với Dockerfile) chỉ cho pom.xml gốc,
#   pom.xml module và src/ vào context.

# Cách 2 – build jar trên máy/CI runner, Docker chỉ đóng gói (context = thư mục examples):
mvn -q -f 12-build-devops/examples/pom.xml package
docker build -f 12-build-devops/examples/Dockerfile.jar -t oms/order-service:dev 12-build-devops/examples

# Chạy và quan sát
docker run --rm -p 8080:8080 -e APP_EXCHANGE_BASE_URL=http://exchange-gw:9090 oms/order-service:dev
docker exec <container> id                           # uid=999(spring): không phải root
docker stop -t 30 <container>                        # SIGTERM → graceful shutdown
```

### Kết quả đã kiểm chứng (Docker 29, Boot 3.5.16)

- `docker build` theo cách 1 thành công: image ~141 MB nội dung (eclipse-temurin:21-jre). Layer `dependencies` ~28 MB, `application` ~37 KB.
- Trong container: `id` → `uid=999(spring)`; PID 1 là `java -XX:MaxRAMPercentage=75.0 org.springframework.boot.loader.launch.JarLauncher`. Đó là nhờ exec form: java là PID 1 và nhận SIGTERM trực tiếp.
- `/actuator/info` hiện `build.version=1.0.0` và thời điểm build (goal `build-info` trong pom).
- **Graceful shutdown**: gửi request `/api/orders/slow?ms=4000` rồi `docker stop -t 30`, request vẫn trả 200 sau 4 giây, container thoát mã 143 (128 + SIGTERM, bình thường với JVM).
- **Bẫy gặp khi thử**: Docker Desktop trên máy thử đặt `StopTimeout=1` cho container, nên `docker stop` không kèm `-t` sẽ SIGKILL sau 1 giây (exit 137) và cắt ngang request. Kiểm tra bằng `docker inspect -f '{{.Config.StopTimeout}}' <container>`, rồi dùng `docker stop -t 30`, `docker run --stop-timeout 30` hoặc `stop_grace_period` trong compose. Trên K8s, giá trị tương ứng là `terminationGracePeriodSeconds`.
- **docker compose up --build**: readiness có `"db": PostgreSQL UP`. Sau `docker compose stop postgres`, liveness vẫn `200 UP`, còn readiness **treo** (Hikari chờ connection tới `connectionTimeout` 30 s). Với K8s, probe quá `timeoutSeconds` (mặc định 1 s) được tính là fail, nên pod bị gỡ khỏi Service mà không bị restart. Đây cũng là lý do nên đặt timeout ngắn cho kết nối DB và cho health check.

## Kubernetes (`k8s/`)

```bash
docker build -f 12-build-devops/examples/Dockerfile -t oms/order-service:1.0.0 .   # từ gốc repo
kind load docker-image oms/order-service:1.0.0        # hoặc: minikube image load oms/order-service:1.0.0
kubectl apply -f 12-build-devops/examples/k8s/
kubectl rollout status deployment/order-service
kubectl port-forward svc/order-service 8080:80
kubectl set image deployment/order-service app=oms/order-service:1.0.1   # rolling update (maxSurge 1, maxUnavailable 0)
kubectl rollout undo deployment/order-service
```

Ghi chú về manifest:
- ConfigMap không đặt `SPRING_DATASOURCE_URL` nên app dùng H2 in-memory và chạy được ngay. Khi có PostgreSQL trong cluster thì bỏ comment dòng đó.
- Ngân sách thời gian: `preStop sleep 10` + `timeout-per-shutdown-phase 20s` = 30 s, nhỏ hơn `terminationGracePeriodSeconds 45`.
- `securityContext.runAsNonRoot: true` khớp với `USER spring` trong Dockerfile.
- Các manifest này **chưa được apply lên cluster thật** khi viết (máy không có cluster). Hãy chạy `kubectl apply --dry-run=server -f k8s/` trên cluster của bạn để kiểm tra.

## Maven – các lệnh hay bị hỏi (chạy được ngay trên module này)

**Lifecycle** (Phần 1.2): chạy một phase là chạy mọi phase đứng trước nó. Phase tự nó không làm gì, các *goal* của plugin gắn vào phase mới làm việc.

```bash
mvn -f 12-build-devops/examples/pom.xml test        # validate → ... → compile → test-compile → test (surefire:test)
mvn -f 12-build-devops/examples/pom.xml package     # ... → test → package (jar:jar + spring-boot:repackage) → target/order-service.jar
mvn -f 12-build-devops/examples/pom.xml verify      # + integration-test/verify (Failsafe nếu có) – lệnh nên dùng trong CI
mvn -f 12-build-devops/examples/pom.xml package -DskipTests          # vẫn compile test, không chạy
mvn -f 12-build-devops/examples/pom.xml package -Dmaven.test.skip=true   # bỏ cả compile test
mvn -f 12-build-devops/examples/pom.xml spring-boot:run              # chạy thẳng một goal, không qua lifecycle
```

**Scope và `dependency:tree`** (Phần 1.3–1.4). Kết quả thật khi chạy trên module này:

```bash
mvn -f 12-build-devops/examples/pom.xml dependency:tree -Dincludes=com.h2database,org.postgresql,com.fasterxml.jackson.core:jackson-databind,org.junit.jupiter:junit-jupiter-api
```
```
com.tutorial:build-devops-examples:jar:1.0.0
+- org.springframework.boot:spring-boot-starter-web:jar:3.5.16:compile
|  \- org.springframework.boot:spring-boot-starter-json:jar:3.5.16:compile
|     \- com.fasterxml.jackson.core:jackson-databind:jar:2.21.4:compile     ← bắc cầu qua starter-web
+- com.h2database:h2:jar:2.3.232:runtime                                    ← code không import được, có lúc chạy
+- org.postgresql:postgresql:jar:42.7.11:runtime
\- org.springframework.boot:spring-boot-starter-test:jar:3.5.16:test
   \- org.junit.jupiter:junit-jupiter:jar:5.12.2:test
      \- org.junit.jupiter:junit-jupiter-api:jar:5.12.2:test                ← scope test: không vào jar
```
Thêm `-Dverbose` để thấy cả những version bị loại khi xung đột ("omitted for conflict"). Maven chọn theo *nearest definition*, cùng độ sâu thì lấy *first declaration*.

**BOM / dependencyManagement** (Phần 1.5): không dependency nào trong `pom.xml` của module ghi version. Version đến từ BOM `spring-boot-dependencies`, vốn là parent của `spring-boot-starter-parent`, parent của pom gốc. Xem version được quản lý:
```bash
mvn -q -f 12-build-devops/examples/pom.xml help:evaluate -Dexpression=jackson-bom.version -DforceStdout   # → 2.21.4
mvn -f 12-build-devops/examples/pom.xml help:effective-pom      # POM cuối cùng sau khi gộp parent + BOM
```
Muốn ghi đè một version khi dùng parent của Boot: đặt property, ví dụ `<jackson-bom.version>...</jackson-bom.version>`. Thư viện ngoài BOM (như Resilience4j ở module 09) thì phải ghi version.

**Multi-module, `-pl`, `-am`** (Phần 1.6): `pom.xml` gốc repo là aggregator liệt kê các `<module>`.
```bash
mvn -pl 12-build-devops/examples -am package    # từ gốc repo: chỉ build module này + module nó phụ thuộc (-am = also make)
mvn -pl 12-build-devops/examples -amd test      # -amd = also make dependents: build cả module phụ thuộc vào nó
mvn -f 12-build-devops/examples/pom.xml package # cách repo này dùng: build riêng module, parent đọc qua relativePath
mvn -T 1C test                                  # reactor build song song, 1 thread mỗi core
```

## Liên kết nhanh tới tài liệu

- Phần 3: Dockerfile multi-stage, layered jar. Phần 4: JVM trong container (MaxRAMPercentage, OOMKilled).
- Phần 5: Deployment, ConfigMap/Secret, probes, graceful shutdown, resources/HPA.
- Phần 6: CI/CD, SonarQube, Trivy. Phần 7: 12-Factor.
