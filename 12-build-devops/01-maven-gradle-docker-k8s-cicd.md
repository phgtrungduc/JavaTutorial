# 12.1. Build & DevOps: Maven, Gradle, Docker, Kubernetes, CI/CD

> Mức độ ưu tiên: ⭐⭐ (Maven và Docker hay hỏi; K8s/CI-CD hỏi ở mức hiểu biết) — Thời gian ôn đề xuất: 5–7 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Maven](#phần-1-maven)
- [Phần 2: Gradle và so sánh](#phần-2-gradle-và-so-sánh)
- [Phần 3: Docker cho Spring Boot](#phần-3-docker-cho-spring-boot)
- [Phần 4: JVM trong container](#phần-4-jvm-trong-container)
- [Phần 5: Kubernetes cơ bản](#phần-5-kubernetes-cơ-bản)
- [Phần 6: CI/CD pipeline](#phần-6-cicd-pipeline)
- [Phần 7: 12-Factor App](#phần-7-12-factor-app)
- [Phần 8: Git workflow](#phần-8-git-workflow)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Kể được ba lifecycle của Maven (clean, default, site) và thứ tự các phase chính của lifecycle default.
- [ ] Phân biệt được lifecycle, phase, plugin, goal, và giải thích chính xác `mvn package` chạy những gì.
- [ ] Giải thích được các dependency scope (compile, provided, runtime, test, system, import) và cách scope truyền bắc cầu (transitive).
- [ ] Giải thích cách Maven chọn phiên bản khi có xung đột (nearest definition, first declaration), và biết dùng `mvn dependency:tree`, exclusion để xử lý.
- [ ] Phân biệt `dependencyManagement` với `dependencies`, hiểu BOM, và so sánh được `spring-boot-starter-parent` với việc import `spring-boot-dependencies`.
- [ ] Tổ chức được multi-module project, hiểu reactor và các cờ `-pl`, `-am`.
- [ ] Biết Maven Wrapper, `settings.xml`, repository nội bộ, và khác biệt SNAPSHOT với release.
- [ ] Đọc và viết được Gradle cơ bản (Kotlin DSL), phân biệt `implementation` với `api`, và so sánh được Gradle với Maven.
- [ ] Viết được multi-stage Dockerfile cho Spring Boot dùng layered jar (`jarmode=tools` / `layertools`).
- [ ] Biết các cách build image không cần Dockerfile: Cloud Native Buildpacks (`spring-boot:build-image`) và Jib.
- [ ] Giải thích được JVM trong container: container awareness, `MaxRAMPercentage`, phân biệt OOMKilled với `OutOfMemoryError`, ảnh hưởng của CPU limit.
- [ ] Giải thích các đối tượng Kubernetes: Pod, Deployment, ReplicaSet, Service (ClusterIP, NodePort, LoadBalancer), Ingress.
- [ ] Biết dùng ConfigMap, Secret và cách Spring Boot đọc chúng.
- [ ] Cấu hình được liveness, readiness, startup probe nối với health group của Actuator, và giải thích vì sao liveness không được kiểm tra DB.
- [ ] Giải thích HPA, resource requests/limits, rolling update (`maxSurge`, `maxUnavailable`) và graceful shutdown.
- [ ] Mô tả được một pipeline CI/CD đầy đủ: build, test, quality gate SonarQube, quét image (Trivy), deploy, GitOps.
- [ ] Kể được các nguyên tắc 12-factor app và cách Spring Boot đáp ứng từng nguyên tắc.
- [ ] So sánh được Git Flow, GitHub Flow, trunk-based development; merge với rebase; và biết conventional commits.

---

## Phần 1: Maven

### 1.1. Khái niệm nền tảng

**Bài toán.** Một dự án Java cần: tải đúng phiên bản của vài chục thư viện (và các thư viện mà chúng phụ thuộc), compile code, chạy test, đóng gói thành file jar, đẩy lên kho chung để dự án khác dùng. Làm tay thì mỗi máy một kiểu, "chạy trên máy tôi mà" là chuyện thường ngày.

**Ý tưởng.** **Maven** là build tool kiểu **declarative**: bạn **khai báo** dự án là gì (tên, phiên bản, cần thư viện nào), còn Maven tự biết phải làm gì để build. Maven theo nguyên tắc **convention over configuration** (quy ước thay cho cấu hình): mọi dự án dùng chung một cấu trúc thư mục chuẩn (`src/main/java` cho code, `src/main/resources` cho file cấu hình, `src/test/java` cho test), nên không phải cấu hình đường dẫn. Toàn bộ mô tả dự án nằm trong file `pom.xml` (**POM**: Project Object Model).

Các khái niệm cần nắm:
- **Coordinates (GAV)**: mỗi artifact (thư viện, ứng dụng) được định danh bằng bộ ba `groupId:artifactId:version`, ví dụ `org.postgresql:postgresql:42.7.3`; ngoài ra có `packaging` (jar, war, pom) và `classifier` (biến thể như `sources`).
- **Repository**: nơi chứa artifact. **Local repository** là thư mục `~/.m2/repository` trên máy bạn, đóng vai trò cache. **Remote repository** là Maven Central (kho công khai), hoặc Nexus/Artifactory nội bộ của công ty.
- **SNAPSHOT**: phiên bản đang phát triển, ví dụ `1.2.0-SNAPSHOT`. Nội dung có thể thay đổi, và Maven sẽ kiểm tra bản mới trên remote theo update policy (mặc định mỗi ngày một lần). **Release** (ví dụ `1.2.0`) là **bất biến**: đã phát hành thì không được ghi đè.
- **Super POM**: một POM ngầm định mà mọi project đều kế thừa (chứa các giá trị mặc định như đường dẫn thư mục, Maven Central). Lệnh `mvn help:effective-pom` cho bạn xem POM cuối cùng sau khi đã gộp kế thừa và profile, rất hữu ích khi debug "cấu hình này từ đâu ra".

> 💡 **Liên hệ .NET**: `pom.xml` tương ứng file `.csproj`, Maven Central tương ứng nuget.org, `~/.m2/repository` tương ứng `~/.nuget/packages`. Khác biệt lớn: Maven vừa là trình quản lý package vừa là build engine, còn bên .NET là NuGet cộng MSBuild.

### 1.2. Lifecycle, phase, plugin, goal

Đây là phần interviewer hay hỏi nhất về Maven, vì nhiều người dùng Maven hằng ngày mà không hiểu lệnh mình gõ thực sự làm gì.

**Lifecycle** là một chuỗi các bước build theo thứ tự cố định. Maven có ba lifecycle có sẵn:
- **`clean`**: dọn dẹp kết quả build cũ. Gồm `pre-clean` → `clean` → `post-clean`.
- **`default`** (build): lifecycle chính, các phase theo thứ tự:

```
validate → initialize → generate-sources → process-resources → compile → process-classes
→ generate-test-sources → process-test-resources → test-compile → test
→ prepare-package → package → pre-integration-test → integration-test → post-integration-test
→ verify → install → deploy
```

- **`site`**: tạo trang tài liệu cho dự án.

**Quan hệ giữa bốn khái niệm** (đọc kỹ, vì hay bị hỏi):
1. **Phase** là một **bước** trong lifecycle, như `compile`, `test`, `package`. Bản thân phase **không làm gì cả**; nó chỉ là một "cái móc" có tên.
2. **Plugin** là một gói chức năng, chứa nhiều **goal**. **Goal** mới là đơn vị công việc thật sự. Ví dụ plugin `compiler` có goal `compile`; viết đầy đủ là `compiler:compile`. Tương tự `surefire:test`, `jar:jar`.
3. Goal được **gắn (bind)** vào phase. Mỗi loại packaging có sẵn một bộ gắn mặc định (với jar: phase `compile` gắn `compiler:compile`...), và bạn có thể gắn thêm goal qua `<executions>` trong POM.
4. **Chạy một phase nghĩa là chạy mọi phase đứng trước nó** trong cùng lifecycle. `mvn package` sẽ chạy validate, initialize, ..., compile, ..., test, rồi mới tới package. Đó là lý do `mvn package` chạy cả test.
5. Bạn cũng có thể chạy thẳng một goal mà không qua lifecycle: `mvn dependency:tree`, `mvn spring-boot:run`.

> 💡 **Hình dung đời thường**: lifecycle giống **dây chuyền sản xuất** với các trạm cố định (phase). Trạm chỉ là vị trí trên dây chuyền; công nhân (goal của plugin) mới là người làm việc thật ở mỗi trạm. Muốn sản phẩm tới trạm "đóng gói" thì nó phải đi qua mọi trạm trước đó.

Các goal mặc định gắn với phase khi packaging là jar:

| Phase | Goal mặc định (packaging jar) |
|---|---|
| process-resources | `resources:resources` (copy file resource vào `target/classes`) |
| compile | `compiler:compile` |
| process-test-resources | `resources:testResources` |
| test-compile | `compiler:testCompile` |
| test | `surefire:test` |
| package | `jar:jar` (thêm `spring-boot:repackage` nếu dùng spring-boot-maven-plugin với parent của Boot) |
| install | `install:install` (copy artifact vào `~/.m2` để project khác trên máy dùng) |
| deploy | `deploy:deploy` (đẩy artifact lên remote repository) |

**Surefire và Failsafe** là hai plugin chạy test, hay bị hỏi phân biệt:
- **Surefire** chạy **unit test** (file tên `*Test.java`, `Test*.java`, `*Tests.java`, `*TestCase.java`) ở phase `test`. Test fail thì build dừng ngay.
- **Failsafe** chạy **integration test** (file tên `*IT.java`, `IT*.java`, `*ITCase.java`) ở phase `integration-test`, rồi mới **kiểm tra kết quả** ở phase `verify`. Lý do tách đôi: nếu test fail mà build dừng ngay, phase `post-integration-test` (dọn dẹp môi trường, ví dụ tắt container DB) sẽ không chạy. Failsafe ghi nhận lỗi, để dọn dẹp chạy xong, rồi mới làm build fail ở `verify`.

Lệnh thường dùng:

```bash
mvn clean verify                 # build + chạy cả unit & integration test (dùng trong CI)
mvn clean package -DskipTests    # build, bỏ CHẠY test (vẫn compile test)
mvn clean package -Dmaven.test.skip=true   # bỏ cả compile test
mvn -U clean install             # ép cập nhật SNAPSHOT từ remote
mvn -o package                   # offline, chỉ dùng local repository
mvn -T 1C clean verify           # build song song, 1 thread mỗi core (multi-module)
mvn -pl order-service -am package   # chỉ build module order-service và các module nó phụ thuộc
mvn versions:display-dependency-updates  # xem dependency nào có bản mới
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Maven có ba lifecycle: clean, default và site. Mỗi lifecycle là chuỗi phase theo thứ tự; phase tự nó không làm gì, mà các goal của plugin được gắn vào phase mới làm việc thật, ví dụ `compiler:compile` gắn vào compile, `surefire:test` gắn vào test. Chạy một phase là chạy mọi phase trước nó, nên `mvn package` chạy cả compile và test. Unit test do Surefire chạy ở phase test; integration test do Failsafe chạy ở integration-test và kiểm tra kết quả ở verify để bước dọn dẹp vẫn chạy được, nên trong CI tôi dùng `mvn clean verify`."*

### 1.3. Dependency scope

**Bài toán.** Không phải thư viện nào cũng cần có mặt ở mọi lúc. JUnit chỉ cần khi chạy test, không nên nằm trong file jar gửi lên production. JDBC driver PostgreSQL chỉ cần lúc chạy, code của bạn không nên import trực tiếp class của nó. Servlet API khi deploy WAR vào Tomcat thì Tomcat đã có sẵn, đóng gói thêm sẽ gây xung đột.

**Ý tưởng.** **Scope** cho Maven biết một dependency cần có mặt trên **classpath** (danh sách nơi JVM tìm class) ở giai đoạn nào: lúc compile, lúc test, lúc chạy, và có được kéo theo sang project khác dùng thư viện của bạn hay không (**bắc cầu**, transitive).

Từng scope, giải thích bằng lời:
- **`compile`** (mặc định): có mặt ở mọi nơi và truyền bắc cầu. Ví dụ `spring-web`.
- **`provided`**: cần lúc compile và test, nhưng **không đóng gói**, vì môi trường chạy sẽ cung cấp. Ví dụ `jakarta.servlet-api` khi deploy WAR vào Tomcat ngoài; Lombok (chỉ cần lúc compile để sinh code).
- **`runtime`**: **không** có lúc compile (code của bạn không import được), nhưng có lúc test và lúc chạy. Ví dụ JDBC driver `postgresql`, implementation của SLF4J. Scope này giúp code không lỡ phụ thuộc vào class cụ thể của driver.
- **`test`**: chỉ có khi compile và chạy test. Ví dụ JUnit, Mockito, Testcontainers.
- **`system`**: như provided nhưng trỏ tới một file jar trên máy qua `systemPath`. Đã deprecated, tránh dùng.
- **`import`**: chỉ dùng trong `<dependencyManagement>` với `<type>pom</type>`, để nhập một BOM (xem 1.5).

| Scope | Classpath compile | Classpath test | Runtime/đóng gói | Bắc cầu | Ví dụ |
|---|---|---|---|---|---|
| `compile` (mặc định) | Có | Có | Có | Có | spring-web |
| `provided` | Có | Có | **Không** (môi trường cung cấp) | Không | `jakarta.servlet-api` khi deploy WAR vào Tomcat ngoài, Lombok |
| `runtime` | **Không** | Có | Có | Có | JDBC driver (`postgresql`), implementation SLF4J |
| `test` | Không | Có | Không | Không | JUnit, Mockito, Testcontainers |
| `system` | Như provided, nhưng trỏ tới file local qua `systemPath` | | | | Deprecated, tránh dùng |
| `import` | Chỉ dùng trong `<dependencyManagement>` với `type=pom` để import BOM | | | | spring-cloud-dependencies |

**Cờ `<optional>true</optional>`**: dependency vẫn dùng bình thường trong project của bạn, nhưng **không bị kéo bắc cầu** sang project khác dùng thư viện của bạn. Dùng cho thư viện có tích hợp tùy chọn (ví dụ thư viện của bạn hỗ trợ Jackson nếu người dùng có Jackson, nhưng không ép họ phải có).

**Scope bắc cầu**: nếu A phụ thuộc B với scope `compile`, và B phụ thuộc C với scope `runtime`, thì A thấy C ở scope `runtime`. Những dependency scope `test` và `provided` của B **không** truyền sang A (hợp lý: JUnit mà B dùng để test không liên quan gì tới A).

> 💡 **Liên hệ .NET**: .NET không có khái niệm scope như vậy. Test nằm ở **project riêng** tham chiếu project chính; còn tương đương `provided` gần nhất là `PrivateAssets="all"` (dùng cho analyzer, source generator).

### 1.4. Dependency conflict và `mvn dependency:tree`

**Bài toán.** Project của bạn dùng `lib-a` và `lib-b`. Cả hai đều cần `jackson-databind`, nhưng `lib-a` cần bản 2.15.0, còn `lib-b` (qua `lib-c`) cần bản 2.17.0. Classpath chỉ chứa được **một** phiên bản. Maven chọn bản nào?

**Quy tắc chọn của Maven:**
1. **Nearest definition** (gần nhất trong cây): bản nằm ở đường dẫn ngắn hơn trong cây dependency thắng.
2. **First declaration**: nếu cùng độ sâu, bản thuộc dependency được khai báo trước trong POM thắng.
3. Phiên bản khai báo trong `dependencyManagement` **ghi đè tất cả** (với dependency bắc cầu).

```
my-app
├── lib-a:1.0
│   └── jackson-databind:2.15.0     (độ sâu 2)
└── lib-b:1.0
    └── lib-c:1.0
        └── jackson-databind:2.17.0 (độ sâu 3)
→ Maven chọn 2.15.0 (gần nhất), dù 2.17.0 mới hơn. Maven KHÔNG chọn "bản mới nhất".
```

**Hậu quả kinh điển**: `lib-c` được compile với API của Jackson 2.17, nhưng lúc chạy lại gặp Jackson 2.15. Nếu `lib-c` gọi một method chỉ có ở 2.17, bạn nhận `NoSuchMethodError`, `ClassNotFoundException` hoặc `NoClassDefFoundError` **lúc runtime**, dù compile hoàn toàn thành công. Loại lỗi này rất khó hiểu nếu không biết quy tắc trên.

**Chẩn đoán:**

```bash
mvn dependency:tree                                   # in cây dependency
mvn dependency:tree -Dverbose                         # hiện cả các bản bị loại ("omitted for conflict")
mvn dependency:tree -Dincludes=com.fasterxml.jackson.core:jackson-databind   # lọc theo một artifact
mvn dependency:analyze                                # dependency khai báo mà không dùng / dùng mà không khai báo
```

**Giải quyết:**

```xml
<!-- Cách 1: ghim phiên bản qua dependencyManagement (ưu tiên) -->
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>com.fasterxml.jackson.core</groupId>
      <artifactId>jackson-databind</artifactId>
      <version>2.17.2</version>
    </dependency>
  </dependencies>
</dependencyManagement>

<!-- Cách 2: exclusion, loại hẳn một dependency bắc cầu -->
<dependency>
  <groupId>com.example</groupId>
  <artifactId>lib-a</artifactId>
  <version>1.0</version>
  <exclusions>
    <exclusion>
      <groupId>commons-logging</groupId>
      <artifactId>commons-logging</artifactId>
    </exclusion>
  </exclusions>
</dependency>
```

**Cách 3: Maven Enforcer plugin** để phát hiện xung đột ngay lúc build thay vì lúc runtime. Các rule hữu ích: `dependencyConvergence` (fail build khi có xung đột phiên bản), `requireUpperBoundDeps` (fail nếu bản được chọn thấp hơn bản mà một dependency yêu cầu, đúng trường hợp Jackson ở trên), `banDuplicatePomDependencyVersions`, `requireJavaVersion`.

**Với Spring Boot**: muốn đổi phiên bản một thư viện mà Boot đang quản lý, hãy ghi đè **property** thay vì khai báo version trực tiếp:

```xml
<properties>
  <jackson-bom.version>2.17.2</jackson-bom.version>   <!-- tên property xem trong spring-boot-dependencies -->
</properties>
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Khi có nhiều phiên bản của cùng một artifact, Maven chọn bản gần nhất trong cây dependency, cùng độ sâu thì bản khai báo trước thắng, chứ không chọn bản mới nhất; còn `dependencyManagement` ghi đè tất cả. Hậu quả hay gặp là `NoSuchMethodError` lúc runtime. Tôi chẩn đoán bằng `mvn dependency:tree -Dverbose`, xử lý bằng cách ghim phiên bản trong `dependencyManagement` hoặc exclusion, và bật Enforcer với `requireUpperBoundDeps` để bắt lỗi ngay lúc build. Với Spring Boot thì ghi đè property phiên bản."*

### 1.5. `dependencyManagement` và BOM

Hai thẻ có tên gần giống nhau nhưng làm việc khác hẳn nhau:
- **`<dependencies>`**: **thực sự thêm** dependency vào project.
- **`<dependencyManagement>`**: chỉ **khai báo phiên bản (và scope)** sẽ dùng **nếu** dependency đó xuất hiện, dù là khai báo trực tiếp (khi đó không cần ghi version) hay bắc cầu. Bản thân nó **không thêm gì vào classpath**.

**BOM (Bill of Materials)** là một POM có `packaging=pom`, chỉ chứa `dependencyManagement` cho một bộ thư viện đã được kiểm tra là tương thích với nhau. Bạn nhập BOM bằng scope `import`, sau đó khai báo các thư viện trong bộ mà không cần ghi version. Ví dụ quen thuộc: mọi starter của Spring Boot không cần version vì đã có BOM `spring-boot-dependencies`.

Hai cách dùng Spring Boot trong Maven:

```xml
<!-- Cách A: kế thừa parent (đơn giản, nhận cả cấu hình plugin, resource filtering, Java version) -->
<parent>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-parent</artifactId>
  <version>3.3.5</version>
</parent>

<!-- Cách B: import BOM khi đã có parent của công ty -->
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-dependencies</artifactId>
      <version>3.3.5</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
    <dependency>
      <groupId>org.springframework.cloud</groupId>
      <artifactId>spring-cloud-dependencies</artifactId>
      <version>2023.0.3</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

Khi nào dùng cách nào? Maven chỉ cho **một** parent. Nếu công ty bạn đã có parent POM chung, bạn không thể kế thừa `spring-boot-starter-parent` nữa, nên phải dùng cách B. Khác biệt cần biết của cách B:
- **Không** mang theo cấu hình plugin: bạn phải tự khai báo `spring-boot-maven-plugin` kèm execution `repackage`.
- **Không** ghi đè phiên bản bằng property như cách A được. Muốn ghi đè, bạn phải khai báo BOM hoặc version ghi đè **trước** BOM của Boot trong `dependencyManagement`, vì các BOM import được xét theo thứ tự khai báo: **cái đầu tiên thắng**.

### 1.6. Multi-module project

**Bài toán.** Bạn có ba thứ liên quan: một thư viện dùng chung và hai service dùng thư viện đó. Để ba repo riêng thì mỗi lần sửa thư viện phải release, rồi nâng version ở hai service. Bạn muốn build cả ba cùng lúc, cùng phiên bản.

**Ý tưởng.** **Multi-module project**: một project cha chứa nhiều module con.

```
shop-parent/                 (packaging pom, aggregator + parent)
├── pom.xml
├── shop-common/             (thư viện dùng chung)
├── order-service/           (Spring Boot app, phụ thuộc shop-common)
└── inventory-service/
```

```xml
<!-- shop-parent/pom.xml -->
<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example.shop</groupId>
  <artifactId>shop-parent</artifactId>
  <version>1.0.0-SNAPSHOT</version>
  <packaging>pom</packaging>

  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.3.5</version>
    <relativePath/>
  </parent>

  <modules>                      <!-- aggregation: build các module này cùng lúc -->
    <module>shop-common</module>
    <module>order-service</module>
    <module>inventory-service</module>
  </modules>

  <properties>
    <java.version>21</java.version>
  </properties>

  <dependencyManagement>         <!-- quản lý phiên bản module nội bộ -->
    <dependencies>
      <dependency>
        <groupId>com.example.shop</groupId>
        <artifactId>shop-common</artifactId>
        <version>${project.version}</version>
      </dependency>
    </dependencies>
  </dependencyManagement>
</project>
```

Những điểm cần hiểu:
- **Aggregation** (`<modules>`: "khi build tôi thì build luôn các module này") và **inheritance** (`<parent>`: "module con kế thừa cấu hình của tôi") là **hai khái niệm độc lập**, chỉ là thường được gộp trong cùng một POM.
- **Reactor** là cơ chế Maven sắp xếp thứ tự build các module theo đồ thị phụ thuộc: `shop-common` được build trước vì `order-service` cần nó. Các cờ `-pl` (project list, chỉ build module được chọn) và `-am` (also make, build cả các module mà nó phụ thuộc) làm việc với reactor.
- `spring-boot-maven-plugin` (goal `repackage`) chỉ nên áp dụng cho module **ứng dụng**, không cho thư viện `shop-common`. Jar đã repackage thì class nằm trong `BOOT-INF/classes`, nên module khác dùng nó làm dependency sẽ không tìm thấy class.
- Đồng bộ phiên bản cho mọi module: `mvn versions:set -DnewVersion=1.1.0`; hoặc dùng `${revision}` theo kiểu CI-friendly versions kết hợp `flatten-maven-plugin`.

> 💡 **Liên hệ .NET**: multi-module tương ứng một solution `.sln` chứa nhiều project có project reference; parent POM tương ứng `Directory.Build.props`.

### 1.7. Spring Boot Maven Plugin

- **`repackage`**: biến jar thường thành **executable fat jar**, tức một file jar chạy được bằng `java -jar` và chứa sẵn mọi thứ: code của bạn trong `BOOT-INF/classes`, mọi thư viện trong `BOOT-INF/lib`, cùng loader riêng của Spring Boot để nạp jar lồng trong jar. Jar gốc được đổi tên thành `*.jar.original`.
- Các goal khác: `spring-boot:run` (chạy ứng dụng), `spring-boot:build-image` (build image bằng Buildpacks), `spring-boot:process-aot` (xử lý AOT cho GraalVM native).
- **Layered jar** được bật mặc định từ Boot 2.4 (có file `BOOT-INF/layers.idx` mô tả các layer). Phần 3 sẽ dùng tính năng này.

### 1.8. `settings.xml` và repository nội bộ

File `~/.m2/settings.xml` chứa cấu hình **theo máy**, không nằm trong source code:
- **Mirror**: chuyển mọi request tải artifact sang Nexus nội bộ (để tăng tốc và kiểm soát thư viện được dùng).
- **Server credentials**: tài khoản đăng nhập repository. Tuyệt đối không đặt trong `pom.xml` vì `pom.xml` được commit.
- **Profile** theo môi trường.

Trong CI, file này hoặc các credential được inject qua secret của hệ thống CI.

**Maven Wrapper** (`mvnw`, `mvnw.cmd`, thư mục `.mvn`) là script đi kèm source code, tự tải đúng phiên bản Maven mà dự án cần. Nhờ vậy mọi người và máy CI dùng cùng một phiên bản Maven mà không phải cài trước.

---

## Phần 2: Gradle và so sánh

### 2.1. Gradle cơ bản

**Gradle** là build tool dựa trên **task graph** (đồ thị các tác vụ phụ thuộc nhau), thay vì lifecycle cố định như Maven. Script build viết bằng Groovy hoặc **Kotlin DSL** (`build.gradle.kts`, khuyến nghị cho dự án mới vì có kiểm tra kiểu và gợi ý code trong IDE).

Gradle nổi tiếng nhanh nhờ:
- **Incremental build**: chỉ chạy lại task có đầu vào thay đổi.
- **Build cache** (local và remote): kết quả task được cache, máy khác hoặc CI có thể tái sử dụng.
- **Gradle daemon**: một tiến trình chạy nền giữ JVM "ấm" giữa các lần build.
- **Configuration cache**: cache luôn cả bước cấu hình build.

```kotlin
// build.gradle.kts
plugins {
    java
    id("org.springframework.boot") version "3.3.5"
    id("io.spring.dependency-management") version "1.1.6"   // hoặc dùng platform() thuần Gradle
}

group = "com.example"
version = "1.0.0"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }   // Gradle tự tải JDK đúng phiên bản
}

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation(platform("org.springframework.cloud:spring-cloud-dependencies:2023.0.3")) // nhập BOM
    runtimeOnly("org.postgresql:postgresql")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
}

tasks.test { useJUnitPlatform() }
```

**Configuration của Gradle tương ứng scope của Maven.** Điểm đáng chú ý nhất là cặp `implementation` và `api`:
- **`implementation`**: dependency dùng **bên trong** module của bạn, **không lộ** ra cho module khác dùng module của bạn lúc compile. Lợi ích: khi dependency đó đổi, các module phía trên không phải compile lại; và module phía trên không lỡ phụ thuộc vào nó.
- **`api`** (cần plugin `java-library`): dependency **lộ ra** cho module phía trên. Dùng khi kiểu (class) của dependency xuất hiện trong public API của bạn, ví dụ method public trả về một class của thư viện đó.

Maven không có khái niệm tách hai loại này; mọi dependency `compile` đều lộ ra.

| Gradle | Maven gần tương đương | Ghi chú |
|---|---|---|
| `implementation` | compile | **Không** lộ ra consumer lúc compile, nên ít phải compile lại và đóng gói tốt hơn. |
| `api` (plugin `java-library`) | compile | Lộ ra consumer; dùng khi kiểu của dependency xuất hiện trong public API của bạn. |
| `compileOnly` | provided | Chỉ có lúc compile. |
| `runtimeOnly` | runtime | Chỉ có lúc chạy. |
| `testImplementation` | test | Chỉ cho test. |
| `annotationProcessor` | `annotationProcessorPaths` của plugin compiler | Processor chạy lúc compile (Lombok, MapStruct). |
| `platform(...)` | import BOM | Nhập bộ phiên bản tương thích. |

Lệnh thường dùng: `./gradlew build`, `./gradlew bootRun`, `./gradlew dependencies --configuration runtimeClasspath` (xem cây dependency), `./gradlew dependencyInsight --dependency jackson-databind` (vì sao bản này được chọn), `./gradlew bootBuildImage`.

**Giải quyết xung đột phiên bản**: Gradle mặc định chọn **phiên bản cao nhất**, khác với Maven chọn bản gần nhất. Với ví dụ Jackson ở 1.4, Gradle sẽ chọn 2.17.0. Muốn kiểm soát chặt hơn: dùng `constraints {}`, `strictly`, hoặc `resolutionStrategy { failOnVersionConflict() }`.

### 2.2. So sánh Maven vs Gradle

Khác biệt cốt lõi: Maven là **khai báo, theo khuôn**: mọi dự án Maven trông giống nhau, dễ đọc, nhưng muốn làm gì khác thường thì phải viết plugin. Gradle là **script, linh hoạt**: làm được gần như mọi thứ ngay trong file build, nhanh hơn với dự án lớn, nhưng script dễ biến thành một mớ "code build" khó bảo trì.

| Tiêu chí | Maven | Gradle |
|---|---|---|
| Định nghĩa build | XML khai báo, theo lifecycle cố định. | Script (Kotlin/Groovy), linh hoạt, dựa trên task graph. |
| Hiệu năng | Chậm hơn với dự án lớn. | Nhanh hơn nhờ incremental build, build cache, daemon. |
| Xung đột phiên bản | Bản gần nhất thắng. | Bản cao nhất thắng. |
| Đường cong học tập | Thấp, dễ đọc, đồng nhất giữa các dự án. | Cao hơn; script phức tạp dễ thành code build khó bảo trì. |
| Hệ sinh thái | Rất trưởng thành, phổ biến ở enterprise. | Mặc định cho Android; Spring Boot dùng Gradle để build chính nó. |
| Tách API/implementation | Không có khái niệm. | Có `api` và `implementation`. |

**Câu trả lời thực dụng:** Maven cho dự án enterprise ưu tiên chuẩn hóa và dễ đọc; Gradle cho mono-repo lớn cần tốc độ build và logic build tùy biến.

### 2.3. So sánh với NuGet/MSBuild (.NET)

Bảng này giúp bạn ánh xạ nhanh kiến thức .NET sang Java:

| Khái niệm | Maven/Gradle | .NET |
|---|---|---|
| File mô tả dự án | `pom.xml` / `build.gradle.kts` | `.csproj` (MSBuild SDK-style) |
| Build engine | Maven lifecycle / Gradle task | MSBuild targets |
| Quản lý package | Maven Central, dependency khai báo trong POM | NuGet, `<PackageReference>` |
| Repository nội bộ | Nexus, Artifactory | NuGet feed (Azure Artifacts, Nexus, Artifactory) |
| Local cache | `~/.m2/repository`, `~/.gradle/caches` | `~/.nuget/packages` |
| Quản lý phiên bản tập trung | `dependencyManagement`, BOM, Gradle version catalog | **Central Package Management** (`Directory.Packages.props`) |
| Thuộc tính chung nhiều project | Parent POM | `Directory.Build.props` |
| Multi-module | `<modules>` | Solution `.sln` + project reference |
| Scope test | Scope `test` | Project test riêng tham chiếu project chính |
| `provided`/`compileOnly` | Có | `PrivateAssets="all"`, analyzers |
| Giải quyết xung đột | Maven: gần nhất; Gradle: cao nhất | NuGet: "lowest applicable version" + nearest wins (direct dependency thắng) |
| Lock file | Gradle lockfile (tùy chọn); Maven không có chuẩn | `packages.lock.json` |
| Wrapper | `mvnw`, `gradlew` | `global.json` ghim SDK |
| Chạy test | `mvn test` (Surefire) | `dotnet test` |
| Đóng gói | Fat jar | `dotnet publish` (framework-dependent / self-contained / single-file) |

> ⚠️ Hai chỗ dev .NET hay nhầm. Thứ nhất, trong .NET test thường là **project riêng**, còn trong Maven test nằm **cùng module** (`src/test/java`) và được tách bằng scope. Thứ hai, `mvn install` **không phải** "cài đặt package" như `dotnet add package`; nó copy artifact đã build vào local repository (`~/.m2`) để các project khác trên cùng máy dùng được.

---

## Phần 3: Docker cho Spring Boot

**Docker** đóng gói ứng dụng cùng mọi thứ nó cần (JRE, thư viện hệ điều hành, cấu hình) thành một **image**. Chạy image ta được một **container**, một tiến trình cô lập. Image được tạo thành từ nhiều **layer** xếp chồng; mỗi lệnh trong Dockerfile (như `COPY`, `RUN`) tạo ra một layer. Docker **cache** các layer: nếu một layer và mọi layer trước nó không đổi, Docker dùng lại bản cũ thay vì build hay tải lại. Hiểu cơ chế layer là chìa khóa để viết Dockerfile tốt.

### 3.1. Dockerfile ngây thơ (không nên)

```dockerfile
FROM eclipse-temurin:21-jdk
COPY target/app.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
```

Chạy được, nhưng có ba vấn đề:
1. **Image nặng**: dùng JDK đầy đủ (có compiler, công cụ debug) trong khi chạy ứng dụng chỉ cần JRE.
2. **Chạy bằng root**: nếu ứng dụng bị khai thác lỗ hổng, kẻ tấn công có quyền root trong container.
3. **Không tận dụng cache layer**: fat jar là **một file duy nhất**, nên là một layer. Bạn sửa một dòng code, file jar đổi, cả layer đổi, và mỗi lần push/pull phải chuyển lại toàn bộ vài chục MB thư viện vốn không hề thay đổi.

### 3.2. Multi-stage build + layered jar

**Ý tưởng 1: layered jar.** Spring Boot có thể tách nội dung fat jar thành các thư mục (layer) theo **tần suất thay đổi**, từ ít đổi nhất tới đổi nhiều nhất:
1. `dependencies`: các thư viện phát hành (Spring, Jackson...). Hầu như không đổi giữa các lần build.
2. `spring-boot-loader`: loader của Spring Boot.
3. `snapshot-dependencies`: các thư viện bản SNAPSHOT, đổi thường hơn.
4. `application`: code và resource của bạn, đổi ở mỗi lần build.

Copy chúng vào image thành bốn layer riêng theo đúng thứ tự trên. Khi bạn chỉ sửa code, chỉ layer `application` (vài trăm KB) thay đổi; ba layer trước được lấy từ cache. Push và pull nhanh hơn rất nhiều.

**Ý tưởng 2: multi-stage build.** Một Dockerfile có nhiều `FROM`, mỗi `FROM` là một **stage**. Stage đầu dùng JDK và Maven để build; stage cuối chỉ copy kết quả cần thiết sang một base image nhỏ (JRE). Image cuối cùng không chứa JDK, Maven, source code hay thư mục `.m2`.

```dockerfile
# syntax=docker/dockerfile:1

# ---------- Stage 1: build ----------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
# Copy pom + wrapper trước để cache bước tải dependency khi chỉ code thay đổi
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B package -DskipTests

# ---------- Stage 2: tách layer ----------
FROM eclipse-temurin:21-jre AS extract
WORKDIR /extract
COPY --from=build /workspace/target/*.jar app.jar
# Boot 3.3+: jarmode "tools"; Boot 2.3–3.2: "java -Djarmode=layertools -jar app.jar extract"
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# ---------- Stage 3: runtime ----------
FROM eclipse-temurin:21-jre
WORKDIR /app
# Không chạy bằng root
RUN groupadd --system spring && useradd --system --gid spring spring
USER spring:spring
# Thứ tự copy: ít thay đổi trước → tận dụng cache layer
COPY --from=extract /extract/extracted/dependencies/ ./
COPY --from=extract /extract/extracted/spring-boot-loader/ ./
COPY --from=extract /extract/extracted/snapshot-dependencies/ ./
COPY --from=extract /extract/extracted/application/ ./
EXPOSE 8080
# exec form: java là PID 1, nhận SIGTERM trực tiếp → graceful shutdown hoạt động
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "org.springframework.boot.loader.launch.JarLauncher"]
```

Đi qua từng stage:
1. **Stage build**: copy `pom.xml` và Maven Wrapper **trước** source code, rồi chạy `dependency:go-offline` để tải hết dependency. Vì `pom.xml` ít đổi, layer tải dependency được cache; lần sau chỉ sửa code thì Docker bỏ qua bước tải. `--mount=type=cache` (tính năng của BuildKit) giữ thư mục `.m2` giữa các lần build mà không đưa nó vào image. Sau đó copy `src` và build jar.
2. **Stage extract**: dùng `jarmode=tools` của Spring Boot để tách jar thành các thư mục layer.
3. **Stage runtime**: base image JRE, tạo user không phải root, copy bốn thư mục layer theo thứ tự ít đổi tới nhiều đổi, rồi khởi động bằng `JarLauncher`.

> ⚠️ **Lưu ý phiên bản**: tên class launcher đổi ở Boot 3.2 thành `org.springframework.boot.loader.launch.JarLauncher` (trước đó là `org.springframework.boot.loader.JarLauncher`). Jarmode `tools` với cờ `--launcher` có từ Boot 3.3 và cho cấu trúc thư mục như trên; với Boot 2.3–3.2 dùng `java -Djarmode=layertools -jar app.jar extract`. Nếu trích xuất bằng `tools` mà **không** có `--launcher`, thì chạy `java -jar app.jar` trong thư mục đã extract (vẫn tận dụng được layer, và hỗ trợ CDS).

**Những điểm cần nói khi phỏng vấn:**
- **Exec form** `ENTRYPOINT ["java", ...]` thay vì **shell form** `ENTRYPOINT java ...`. Với shell form, Docker chạy lệnh qua `/bin/sh -c`, nên **shell là tiến trình PID 1**, còn java là tiến trình con. Khi Kubernetes muốn dừng container, nó gửi tín hiệu SIGTERM tới PID 1, tức tới shell, và shell **không chuyển tiếp** SIGTERM cho java. Java không biết mình sắp bị dừng nên không graceful shutdown; hết grace period thì bị SIGKILL, các request đang xử lý bị cắt ngang. Với exec form, java chính là PID 1 và nhận SIGTERM trực tiếp.
- **`.dockerignore`**: loại `target/`, `.git`, `.idea` khỏi build context, để context nhỏ (build nhanh) và không vô tình đưa secret vào image.
- **Base image**: dùng JRE thay JDK; cân nhắc **distroless** (`gcr.io/distroless/java21-debian12`, image tối giản không có shell, bề mặt tấn công nhỏ) hoặc Alpine (dùng thư viện C musl thay glibc, cần kiểm tra tương thích). **Ghim tag cụ thể hoặc digest** để build tái lập được.
- **Không nhét secret vào image** (`ENV DB_PASSWORD=...`): ai có image cũng xem được qua `docker history`. Secret phải được truyền lúc chạy (biến môi trường từ Secret của K8s, file mount).

> 💡 **Liên hệ .NET**: Dockerfile mẫu của .NET cũng dùng multi-stage: stage `sdk` để `dotnet publish`, stage `aspnet` (runtime) để chạy. Tương đương ở đây là `jdk` và `jre`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi viết multi-stage Dockerfile: stage build dùng JDK, copy `pom.xml` trước để cache bước tải dependency; stage runtime dùng JRE, chạy bằng user không phải root. Fat jar được tách thành layer theo tần suất thay đổi bằng jarmode của Spring Boot: dependencies, loader, snapshot, application, copy theo thứ tự đó để sửa code chỉ làm đổi layer cuối. ENTRYPOINT dùng exec form để java là PID 1 và nhận SIGTERM, nhờ đó graceful shutdown hoạt động. Không đưa secret vào image và ghim tag base image."*

### 3.3. Cloud Native Buildpacks

**Cloud Native Buildpacks** cho phép build image **không cần viết Dockerfile**:

```bash
./mvnw spring-boot:build-image -Dspring-boot.build-image.imageName=registry.example.com/order-service:1.0.0
./gradlew bootBuildImage --imageName=registry.example.com/order-service:1.0.0
```

Spring Boot dùng bộ **Paketo buildpacks**, tự động làm những việc bạn đã làm tay ở 3.2 và hơn thế:
- Chọn JRE phù hợp, tạo layer.
- Cấu hình bộ nhớ JVM bằng **Java memory calculator**: tính `-Xmx`, metaspace, thread stack dựa trên giới hạn bộ nhớ của container.
- Chạy bằng user không phải root, tạo **SBOM** (Software Bill of Materials, danh sách mọi thành phần trong image, phục vụ quét lỗ hổng).

Ưu điểm: chuẩn hóa toàn công ty, base image được bảo trì tập trung; khi base image có bản vá bảo mật, có thể **rebase** image (thay layer hệ điều hành) mà không cần build lại ứng dụng. Nhược điểm: ít kiểm soát chi tiết, cần Docker daemon lúc build, image đôi khi lớn hơn tự viết.

**Jib** (của Google) là lựa chọn khác: build image trực tiếp từ Maven/Gradle **không cần Docker daemon**, tự chia layer, đẩy thẳng lên registry. Rất tiện cho CI, nơi việc chạy Docker daemon thường phiền phức.

### 3.4. Tối ưu khởi động

Ứng dụng Spring Boot thường mất vài giây đến vài chục giây để khởi động, ảnh hưởng tới tốc độ scale và deploy. Các hướng tối ưu:
- **CDS (Class Data Sharing) / AppCDS**: JVM lưu sẵn dữ liệu class đã nạp vào một file archive, lần khởi động sau đọc lại thay vì phân tích lại từ đầu. Boot 3.3 hỗ trợ tạo archive CDS từ jar đã extract, giảm đáng kể thời gian khởi động.
- **Spring AOT + GraalVM native image** (Boot 3): biên dịch trước toàn bộ ứng dụng thành file thực thi native. Khởi động tính bằng mili giây, bộ nhớ thấp. Đánh đổi: build rất lâu, reflection và proxy phải được khai báo trước, throughput đỉnh có thể thấp hơn JIT, debug khó hơn.
- **CRaC** (Coordinated Restore at Checkpoint): chụp lại trạng thái JVM đã khởi động xong và khôi phục từ đó. Boot 3.2 hỗ trợ, cần JDK có tích hợp CRaC.
- **Project Leyden**: hướng mới của OpenJDK; từ JDK 24 có AOT class loading & linking (JEP 483).

---

## Phần 4: JVM trong container

### 4.1. Container awareness

**Bài toán.** Bạn chạy ứng dụng Java trong container với giới hạn bộ nhớ 1 GB, trên một máy chủ có 64 GB RAM. Container bị kill liên tục với lý do OOMKilled, dù log Java không có lỗi gì.

**Nguyên nhân.** Container không phải máy ảo; nó là tiến trình bị kernel giới hạn tài nguyên bằng **cgroup**. JVM đời cũ không biết cgroup, nó hỏi hệ điều hành "máy có bao nhiêu RAM" và nhận câu trả lời là RAM của **host**:
- JVM cũ (Java 8 trước bản 8u191) thấy 64 GB, đặt heap mặc định bằng 1/4 RAM là 16 GB.
- Heap tăng dần vượt 1 GB, kernel thấy container vượt giới hạn và kill nó: **OOMKilled**.

**Giải pháp đã có sẵn.** Từ **Java 10** (và được backport sang 8u191), cờ `-XX:+UseContainerSupport` **bật mặc định**: JVM đọc giới hạn từ cgroup. Hỗ trợ **cgroup v2** (phiên bản mới, mặc định trên các bản Linux hiện đại) có từ JDK 15, và được backport sang 11.0.16, 8u372.

> ⚠️ Ngay cả khi JVM đã nhận biết container, **heap mặc định chỉ bằng 25% memory limit** (`MaxRAMPercentage` mặc định là 25). Với container 2 GB chỉ chạy một JVM, heap tối đa chỉ 512 MB, lãng phí 75% bộ nhớ đã trả tiền.

### 4.2. Cấu hình bộ nhớ

```bash
java -XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=50.0 -jar app.jar
# Hoặc qua biến môi trường để không phải sửa image:
JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"
```

Dùng **tỉ lệ phần trăm** thay vì `-Xmx` cố định có lợi: khi ops đổi memory limit của container, heap tự điều chỉnh theo mà không phải build lại image.

**Vì sao không đặt 100%?** Vì bộ nhớ của tiến trình JVM **không chỉ là heap**:

```
Container memory limit
├── Heap (-Xmx / MaxRAMPercentage)
├── Metaspace (class metadata)
├── Code cache (JIT)
├── Thread stacks (mỗi platform thread ~1 MB mặc định trên Linux x64, -Xss)
├── Direct buffers / NIO (Netty, Kafka client)
├── GC data structures
└── Native memory khác (JNI, malloc arenas của glibc)
```

Giải thích từng vùng:
- **Heap**: nơi chứa object, phần bạn cấu hình bằng `-Xmx` hoặc `MaxRAMPercentage`.
- **Metaspace**: thông tin về class đã nạp. Spring Boot nạp rất nhiều class, có thể chiếm vài trăm MB.
- **Code cache**: mã máy do JIT biên dịch.
- **Thread stack**: mỗi platform thread khoảng 1 MB mặc định trên Linux x64. 200 thread Tomcat là khoảng 200 MB.
- **Direct buffer**: bộ nhớ ngoài heap mà Netty, Kafka client dùng cho I/O.
- **Cấu trúc dữ liệu của GC** và các vùng native khác.

Nếu heap chiếm 100% limit, mọi vùng còn lại sẽ đẩy tổng vượt limit và container bị kill. Thông thường để heap **60–75% limit**, phần còn lại cho off-heap. Theo dõi bộ nhớ native bằng **Native Memory Tracking**: bật `-XX:NativeMemoryTracking=summary`, rồi xem bằng `jcmd <pid> VM.native_memory summary`.

### 4.3. OOMKilled vs OutOfMemoryError

Hai sự cố này đều liên quan "hết bộ nhớ" nhưng do hai bên khác nhau gây ra, và cách xử lý khác hẳn. Interviewer rất hay hỏi phân biệt.

**`java.lang.OutOfMemoryError`** do **JVM** ném ra khi một vùng nhớ mà JVM quản lý (heap, metaspace, direct memory) đã đầy và không giải phóng được. Bạn thấy stack trace trong log, và có heap dump nếu đã bật. Nguyên nhân thường là memory leak hoặc heap quá nhỏ so với tải.

**OOMKilled** (exit code **137** = 128 + 9, tức bị tín hiệu SIGKILL) do **kernel** gây ra: OOM killer của cgroup thấy **tổng** bộ nhớ của tiến trình vượt limit của container và giết tiến trình ngay lập tức. JVM không kịp ghi gì, **log Java không có dấu vết**; bạn chỉ thấy `Reason: OOMKilled` khi chạy `kubectl describe pod`. Nguyên nhân thường là heap đặt quá sát limit, vùng off-heap lớn (nhiều thread, direct buffer), hoặc JVM không nhận biết container.

| | `java.lang.OutOfMemoryError` | OOMKilled (exit code 137) |
|---|---|---|
| Ai gây ra | JVM: heap, metaspace hoặc direct memory hết. | Kernel (cgroup OOM killer): tổng bộ nhớ tiến trình vượt limit container. |
| Dấu hiệu | Stack trace trong log, heap dump nếu đã bật. | Không có log Java; `kubectl describe pod` thấy `Reason: OOMKilled`. |
| Nguyên nhân thường gặp | Memory leak, heap nhỏ so với tải. | Heap đặt quá gần limit, off-heap lớn (thread, direct buffer), JVM không container-aware. |
| Xử lý | Heap dump (`-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps`), phân tích bằng Eclipse MAT. | Giảm `MaxRAMPercentage`, tăng limit, dùng NMT để tìm vùng native đang tăng. |

Cờ **`-XX:+ExitOnOutOfMemoryError`**: khi gặp OOME, JVM thoát ngay để Kubernetes khởi động lại container, thay vì để JVM tiếp tục chạy trong trạng thái hỏng (một số thread đã chết, dữ liệu dở dang).

**Khi phỏng vấn, trả lời gọn như sau:** *"OutOfMemoryError là JVM tự báo hết một vùng nó quản lý như heap hay metaspace, có stack trace và heap dump để phân tích leak. OOMKilled là kernel giết tiến trình vì tổng bộ nhớ, gồm cả heap, metaspace, thread stack, direct buffer, vượt limit container; exit code 137 và log Java không có gì. Vì thế tôi không đặt heap 100% limit mà dùng `MaxRAMPercentage` khoảng 70–75%, bật `ExitOnOutOfMemoryError` và heap dump, và dùng Native Memory Tracking khi nghi vùng off-heap."*

### 4.4. CPU

JVM dựa vào số CPU nó thấy được để quyết định nhiều thứ: chọn GC nào, bao nhiêu thread cho GC, độ song song của `ForkJoinPool.commonPool()`, giá trị trả về của `availableProcessors()`.

Các vấn đề thực tế:
- **CPU limit nhỏ làm JVM chọn GC kém.** Khi thấy dưới 2 CPU hoặc dưới khoảng 1792 MB RAM, JVM coi máy không phải "server-class machine" và chọn **SerialGC** (GC một luồng, dừng toàn bộ ứng dụng khi dọn rác). Có thể ép dùng G1 bằng `-XX:+UseG1GC` và/hoặc khai báo số CPU bằng `-XX:ActiveProcessorCount=2`.
- **CPU throttling.** CPU limit của container được thực thi bằng **CFS quota** của Linux: trong mỗi chu kỳ (thường 100 ms), container chỉ được dùng một lượng thời gian CPU nhất định. Khi JVM có đợt dùng CPU dồn dập (JIT compile lúc khởi động, GC), nó dùng hết quota sớm và bị "bóp" cho tới hết chu kỳ, làm latency tăng vọt bất thường. Vì vậy nhiều team đặt **CPU request** nhưng **không đặt CPU limit** (hoặc đặt limit rộng) cho ứng dụng Java nhạy latency, trong khi vẫn giữ **memory limit bằng memory request**.
- **Khởi động tốn CPU.** Spring Boot khởi động cần nhiều CPU (nạp class, JIT). CPU limit thấp làm khởi động chậm hẳn, nên cần startup probe cho đủ thời gian (Phần 5.4).

> 💡 **Hình dung đời thường**: CFS quota giống **gói cước data theo giờ**: mỗi giờ được 1 GB. Nếu bạn xem video và dùng hết 1 GB trong 10 phút đầu, 50 phút còn lại bị bóp tốc độ, dù cả ngày bạn dùng không nhiều.

---

## Phần 5: Kubernetes cơ bản

**Bài toán.** Bạn có image Docker của `order-service`. Giờ cần chạy 3 bản trên một cụm máy, tự khởi động lại khi bản nào chết, cập nhật phiên bản mới mà không gián đoạn, tự thêm bản khi tải tăng, và cho các service khác gọi tới bằng một địa chỉ ổn định. Tự làm tất cả bằng script là không thực tế.

**Ý tưởng.** **Kubernetes (K8s)** là hệ thống điều phối container. Bạn **khai báo trạng thái mong muốn** bằng file YAML ("tôi muốn 3 bản order-service phiên bản 1.4.2, mỗi bản 1 GB RAM"), và K8s liên tục so sánh trạng thái thực tế với mong muốn rồi tự điều chỉnh: pod chết thì tạo pod mới, thiếu thì thêm, thừa thì bớt. Cơ chế này gọi là **reconciliation loop**.

### 5.1. Các đối tượng chính

Giải thích từng đối tượng, theo thứ tự từ nhỏ tới lớn:
- **Pod**: đơn vị deploy nhỏ nhất của K8s, gồm một hoặc nhiều container **chia sẻ network namespace** (cùng IP, gọi nhau qua `localhost`) và volume. Pod là **phù du** (ephemeral): có thể bị xóa và tạo lại bất cứ lúc nào, với IP mới. Vì vậy không bao giờ gọi trực tiếp IP của pod.
- **ReplicaSet**: đảm bảo luôn có đúng N bản sao pod đang chạy.
- **Deployment**: quản lý ReplicaSet, thêm khả năng **rolling update** (cập nhật dần từng pod) và **rollback**. Đây là đối tượng bạn dùng hằng ngày cho ứng dụng stateless như Spring Boot service. Bạn hầu như không tạo ReplicaSet trực tiếp.
- **StatefulSet**: cho ứng dụng cần **danh tính ổn định** (pod tên cố định `kafka-0`, `kafka-1`) và volume riêng gắn với từng pod. Dùng cho DB, Kafka.
- **DaemonSet**: chạy đúng **một pod trên mỗi node**. Dùng cho agent thu log, agent giám sát.
- **Job / CronJob**: tác vụ chạy xong rồi dừng / chạy theo lịch.
- **Service**: cung cấp một **IP ảo và tên DNS ổn định** trỏ tới một tập pod (chọn pod bằng label selector). Pod đến rồi đi, Service vẫn đứng yên.
- **Ingress** / **Gateway API**: định tuyến HTTP(S) từ bên ngoài cluster vào các Service, theo host và path. Cần cài một **Ingress controller** (ví dụ NGINX) để thực thi.
- **ConfigMap / Secret**: lưu cấu hình / dữ liệu nhạy cảm, tách khỏi image.
- **HPA**: tự động thay đổi số pod theo tải.
- **Namespace**: phân vùng logic tài nguyên trong cluster (theo team, theo môi trường).

| Đối tượng | Vai trò |
|---|---|
| **Pod** | Đơn vị deploy nhỏ nhất: một hoặc nhiều container chia sẻ network namespace (cùng IP) và volume. Pod là phù du. |
| **ReplicaSet** | Đảm bảo N bản sao pod đang chạy. |
| **Deployment** | Quản lý ReplicaSet, rolling update, rollback; dùng cho ứng dụng stateless. |
| **StatefulSet** | Pod có danh tính ổn định và volume riêng (DB, Kafka). |
| **DaemonSet** | Mỗi node một pod (log agent, monitoring agent). |
| **Job / CronJob** | Tác vụ chạy xong rồi dừng / chạy theo lịch. |
| **Service** | IP ảo + DNS ổn định trỏ tới tập pod theo label selector. |
| **Ingress** / Gateway API | Định tuyến HTTP(S) từ ngoài vào Service (cần Ingress controller như NGINX). |
| **ConfigMap / Secret** | Cấu hình / dữ liệu nhạy cảm. |
| **HPA** | Tự động scale số pod. |
| **Namespace** | Phân vùng logic tài nguyên. |

> 💡 **Hình dung đời thường**: Deployment giống **quản lý ca** của một cửa hàng: "lúc nào cũng phải có 3 nhân viên đứng quầy". Nhân viên nào nghỉ ốm (pod chết), quản lý gọi người khác thay ngay. Service giống **số hotline** của cửa hàng: khách gọi một số duy nhất, ai đang trực thì nghe máy, khách không cần biết số riêng của từng nhân viên.

**Các loại Service:**
- **`ClusterIP`** (mặc định): chỉ truy cập được **bên trong** cluster. Dùng cho giao tiếp giữa các service (`http://order-service/...`).
- **`NodePort`**: mở một port trên **mọi node**, truy cập từ ngoài qua `IP-node:port`.
- **`LoadBalancer`**: yêu cầu cloud provider tạo một load balancer thật trỏ vào Service.
- **Headless** (`clusterIP: None`): không có IP ảo; DNS trả về IP của **từng pod**. Dùng cho StatefulSet, client-side load balancing, gRPC (vì gRPC giữ kết nối lâu, cân bằng tải qua IP ảo không hiệu quả).

### 5.2. Deployment cho Spring Boot đầy đủ

Đây là một manifest "chuẩn production" cho Spring Boot. Đọc kỹ các comment, sau đó có giải thích từng khối.

```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: order-service
  labels: { app: order-service }
spec:
  replicas: 3
  revisionHistoryLimit: 5
  strategy:
    type: RollingUpdate
    rollingUpdate:
      maxSurge: 1            # tối đa thêm 1 pod mới vượt replicas trong lúc update
      maxUnavailable: 0      # không giảm số pod sẵn sàng → zero-downtime (nếu probe đúng)
  selector:
    matchLabels: { app: order-service }
  template:
    metadata:
      labels: { app: order-service }
    spec:
      terminationGracePeriodSeconds: 45
      containers:
        - name: app
          image: registry.example.com/order-service:1.4.2   # tag bất biến, không dùng :latest
          ports:
            - containerPort: 8080
          env:
            - name: SPRING_PROFILES_ACTIVE
              value: prod
            - name: JAVA_TOOL_OPTIONS
              value: "-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"
            - name: SPRING_DATASOURCE_PASSWORD                # relaxed binding: biến môi trường → property
              valueFrom:
                secretKeyRef: { name: order-db, key: password }
          envFrom:
            - configMapRef: { name: order-service-config }
          resources:
            requests: { cpu: "500m", memory: "1Gi" }
            limits:   { memory: "1Gi" }                       # memory limit = request; CPU limit tùy chính sách
          startupProbe:
            httpGet: { path: /actuator/health/liveness, port: 8080 }
            periodSeconds: 5
            failureThreshold: 30                              # cho tối đa 150s để khởi động
          livenessProbe:
            httpGet: { path: /actuator/health/liveness, port: 8080 }
            periodSeconds: 10
            failureThreshold: 3
          readinessProbe:
            httpGet: { path: /actuator/health/readiness, port: 8080 }
            periodSeconds: 5
            failureThreshold: 3
          lifecycle:
            preStop:
              exec:
                command: ["sh", "-c", "sleep 10"]             # chờ endpoint bị gỡ khỏi Service/LB trước khi tắt
---
apiVersion: v1
kind: Service
metadata:
  name: order-service
spec:
  selector: { app: order-service }
  ports:
    - port: 80
      targetPort: 8080
```

Giải thích các khối quan trọng:
- **`strategy`**: rolling update với `maxSurge: 1, maxUnavailable: 0`, tức K8s tạo thêm một pod mới, chờ nó sẵn sàng, rồi mới xóa một pod cũ. Số pod sẵn sàng không bao giờ giảm dưới 3 (Phần 5.5).
- **`image`** dùng tag cụ thể `1.4.2`. Không dùng `:latest` vì không biết đang chạy phiên bản nào, và rollback không có ý nghĩa.
- **`env`**: biến môi trường `SPRING_DATASOURCE_PASSWORD` lấy từ Secret. Nhờ **relaxed binding**, Spring Boot tự hiểu nó là property `spring.datasource.password`. `envFrom` nạp mọi key của một ConfigMap thành biến môi trường.
- **`resources`**: `requests` là lượng tài nguyên được đảm bảo; `limits` là trần. Ở đây memory limit bằng request, không đặt CPU limit (lý do ở Phần 4.4).
- **Ba probe**: startup cho tối đa 30 × 5 = 150 giây để khởi động; liveness và readiness trỏ vào hai endpoint health group của Actuator (Phần 5.4).
- **`preStop` sleep 10 giây** và **`terminationGracePeriodSeconds: 45`**: phục vụ graceful shutdown (Phần 5.5).
- **Service** ánh xạ port 80 của Service vào port 8080 của container, chọn pod theo label `app: order-service`.

### 5.3. ConfigMap và Secret với Spring Boot

```yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: order-service-config
data:
  SPRING_KAFKA_BOOTSTRAP_SERVERS: "kafka:9092"
  APP_FEATURE_NEW_CHECKOUT: "true"
---
apiVersion: v1
kind: Secret
metadata:
  name: order-db
type: Opaque
stringData:
  password: "change-me"       # Secret chỉ base64, KHÔNG phải mã hóa
```

Ba cách Spring Boot đọc cấu hình từ K8s:
1. **Biến môi trường**, nhờ relaxed binding: `SPRING_DATASOURCE_URL` được hiểu là `spring.datasource.url` (chữ hoa, dấu gạch dưới thay cho dấu chấm).
2. **Mount thành file**: mount ConfigMap chứa `application.yml` vào thư mục `/config` (Spring Boot tự đọc thư mục `./config/` cạnh ứng dụng), hoặc dùng **config tree**: `spring.config.import=optional:configtree:/etc/secrets/`, khi đó mỗi file trong thư mục là một property (tên file là key, nội dung file là value). Cách này hợp với Secret vì secret không lộ qua biến môi trường.
3. **Spring Cloud Kubernetes**: đọc trực tiếp ConfigMap/Secret từ K8s API, hỗ trợ reload khi cấu hình đổi.

> ⚠️ Secret của K8s **chỉ được encode base64, không được mã hóa**. Ai đọc được YAML hoặc có quyền đọc Secret trong cluster là thấy giá trị. Cần: bật encryption at rest cho etcd (nơi K8s lưu dữ liệu), dùng RBAC hạn chế quyền đọc Secret, và dùng External Secrets Operator / Sealed Secrets / Vault thay vì commit Secret YAML vào Git.

> 💡 **Liên hệ .NET**: relaxed binding giống cách ASP.NET Core map biến môi trường `ConnectionStrings__Default` thành key `ConnectionStrings:Default`; chỉ khác ký hiệu phân cách (`__` bên .NET, `_` bên Spring).

### 5.4. Probes nối với Actuator

**Bài toán.** K8s cần biết ba điều về mỗi pod, và mỗi điều dẫn tới một hành động khác nhau:
- Ứng dụng đã khởi động xong chưa? (chưa thì đừng vội kiểm tra những thứ khác)
- Tiến trình còn hoạt động bình thường không, hay đã treo cứng? (treo thì phải restart)
- Ứng dụng có sẵn sàng nhận request không? (chưa thì đừng gửi traffic tới)

Ba câu hỏi đó tương ứng ba loại **probe**: startup, liveness, readiness.

Spring Boot (từ 2.3) có sẵn hai **health group** `liveness` và `readiness` cho đúng mục đích này. Chúng tự bật khi Boot phát hiện đang chạy trên Kubernetes, hoặc bật tay bằng `management.endpoint.health.probes.enabled=true`.

```yaml
management:
  endpoint:
    health:
      probes:
        enabled: true
      group:
        readiness:
          include: readinessState,db,redis     # thêm dependency CẦN THIẾT để phục vụ traffic
        liveness:
          include: livenessState               # KHÔNG thêm db vào liveness
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
  server:
    port: 8081      # tùy chọn: tách port management (khi đó probe trỏ 8081)
server:
  shutdown: graceful
spring:
  lifecycle:
    timeout-per-shutdown-phase: 30s
```

Giải thích từng probe:
- **Startup probe** hỏi "đã khởi động xong chưa". Khi chưa pass, K8s tiếp tục chờ; vượt quá `failureThreshold` thì restart. Quan trọng: liveness và readiness **chỉ bắt đầu chạy sau khi startup probe thành công**. Nhờ vậy ứng dụng khởi động chậm (Spring Boot với CPU thấp có thể mất cả phút) không bị liveness giết oan giữa chừng. Thường dùng chung endpoint liveness.
- **Liveness probe** hỏi "tiến trình có bị hỏng không" (deadlock, trạng thái không thể phục hồi). Fail thì **K8s restart container**. Trong Spring Boot, nó phản ánh `LivenessState.CORRECT` hoặc `BROKEN`.
- **Readiness probe** hỏi "có nhận traffic được không". Fail thì **pod bị gỡ khỏi danh sách endpoint của Service** (không bị restart), traffic không được gửi tới nữa; pass lại thì được thêm vào. Phản ánh `ReadinessState.ACCEPTING_TRAFFIC` hoặc `REFUSING_TRAFFIC`.

| Probe | Câu hỏi | Khi fail | Spring Boot |
|---|---|---|---|
| **Startup** | Ứng dụng đã khởi động xong chưa? | Tiếp tục chờ; quá `failureThreshold` thì restart. Liveness/readiness chỉ bắt đầu sau khi startup thành công. | Dùng endpoint liveness. |
| **Liveness** | Tiến trình còn hoạt động được không (không deadlock, không hỏng)? | **Restart container.** | `LivenessState.CORRECT/BROKEN` |
| **Readiness** | Có sẵn sàng nhận traffic không? | **Gỡ khỏi endpoints của Service** (không restart). | `ReadinessState.ACCEPTING_TRAFFIC/REFUSING_TRAFFIC` |

**Nguyên tắc quan trọng nhất: không đưa DB hay dependency bên ngoài vào liveness.** Hãy theo dõi chuyện gì xảy ra nếu vi phạm:
1. DB chập chờn trong 30 giây.
2. Liveness của **mọi pod** cùng fail vì đều kiểm tra DB.
3. K8s **restart tất cả pod cùng lúc**.
4. Pod khởi động lại mất cả phút, trong lúc đó không còn pod nào phục vụ. Sự cố nhỏ ở DB biến thành toàn bộ dịch vụ sập.
5. Và restart ứng dụng cũng không sửa được DB.

Readiness thì **có thể** kiểm tra dependency bắt buộc, nhưng cũng cần cân nhắc: nếu DB chết, mọi pod đều not-ready, Service không còn endpoint nào, client nhận lỗi kết nối thay vì một response lỗi có ý nghĩa (như 503 kèm thông báo). Vì vậy nhiều team chỉ để readiness phản ánh trạng thái nội bộ của ứng dụng.

Ứng dụng cũng có thể **tự đổi trạng thái** của mình, ví dụ báo chưa sẵn sàng trong lúc đang warm-up cache:

```java
AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);   // tạm ngừng nhận traffic
// ... warm-up cache ...
AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);  // sẵn sàng trở lại
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Startup probe cho ứng dụng khởi động chậm đủ thời gian, liveness và readiness chỉ chạy sau khi startup pass. Liveness fail thì K8s restart container, nên nó chỉ được phản ánh trạng thái nội bộ của tiến trình, tuyệt đối không kiểm tra DB, nếu không DB chập chờn sẽ làm mọi pod restart cùng lúc. Readiness fail thì pod bị gỡ khỏi Service mà không restart, dùng khi đang khởi động, warm-up hay đang tắt. Spring Boot có sẵn hai health group liveness và readiness trong Actuator để nối với hai probe này."*

### 5.5. Graceful shutdown và rolling update không rớt request

**Bài toán.** Mỗi lần deploy, pod cũ bị xóa. Nếu pod tắt ngay lập tức, các request đang xử lý bị cắt ngang, và một số request mới vẫn được gửi tới pod đã tắt, khách hàng thấy lỗi 502/503. Mục tiêu là **zero-downtime deploy**.

**Trình tự khi một pod bị xóa** (đây là chỗ nhiều người không biết):
1. Pod chuyển sang trạng thái `Terminating`. Lúc này **hai việc xảy ra song song**:
   - (a) Pod bị gỡ khỏi danh sách endpoint của Service. Thông tin này phải **lan truyền** tới kube-proxy trên mọi node và tới ingress controller, mất một khoảng thời gian (thường vài giây).
   - (b) K8s chạy `preStop` hook (nếu có), rồi gửi SIGTERM tới container.
2. Vì (a) và (b) chạy song song, nếu ứng dụng tắt ngay khi nhận SIGTERM, trong vài giây đó vẫn có request được định tuyến tới, và chúng bị lỗi. Giải pháp: **`preStop: sleep 5–10s`**, cho ứng dụng tiếp tục phục vụ bình thường trong lúc chờ việc gỡ endpoint lan truyền xong.
3. Sau `preStop`, SIGTERM tới. Spring Boot **graceful shutdown** (`server.shutdown=graceful`): ngừng nhận request mới, chờ các request đang xử lý hoàn tất (tối đa `spring.lifecycle.timeout-per-shutdown-phase`), rồi đóng các bean (Kafka consumer commit offset, đóng connection pool).
4. Nếu hết `terminationGracePeriodSeconds` (mặc định 30 giây) mà tiến trình chưa thoát, K8s gửi SIGKILL. Vì vậy phải đảm bảo **`preStop` + shutdown timeout < `terminationGracePeriodSeconds`**. Trong manifest ở 5.2: 10 + 30 = 40 < 45.

```
Pod bị xóa
   ├──(a) gỡ khỏi Service endpoints ── lan truyền tới kube-proxy/ingress (vài giây) ──▶ không còn traffic mới
   └──(b) preStop: sleep 10 ──▶ SIGTERM ──▶ Spring graceful shutdown (≤ 30s) ──▶ thoát
                                                                        (quá 45s tính từ đầu → SIGKILL)
```

**Rolling update** với `maxUnavailable: 0, maxSurge: 1`:
1. K8s tạo một pod phiên bản mới (tổng tạm thời là 4 pod).
2. Chờ pod mới **pass readiness**.
3. Xóa một pod cũ (theo trình tự graceful ở trên).
4. Lặp lại tới khi mọi pod là phiên bản mới.

Nếu readiness probe sai (ví dụ luôn pass ngay khi tiến trình vừa chạy), traffic sẽ vào pod chưa thật sự sẵn sàng. Rollback bằng `kubectl rollout undo deployment/order-service`.

> ⚠️ Trong lúc rolling update, **hai phiên bản ứng dụng chạy song song** và cùng dùng một DB. Vì vậy migration DB phải **backward compatible**, theo mô hình **expand–contract**: bước 1 thêm cột mới (bản cũ vẫn chạy được), bước 2 deploy code dùng cột mới, bước 3 mới xóa cột cũ ở lần deploy sau.

**Các chiến lược deploy khác:**
- **Blue-green**: dựng song song hai môi trường đầy đủ (blue đang chạy, green là bản mới), kiểm tra green xong thì chuyển toàn bộ traffic sang một lần. Rollback tức thì nhưng tốn gấp đôi tài nguyên.
- **Canary**: chuyển một phần trăm nhỏ traffic (ví dụ 5%) sang bản mới, theo dõi metric, ổn thì tăng dần. Công cụ: Argo Rollouts, Flagger, service mesh.

### 5.6. Resources và HPA

**Requests và limits:**
- **`requests`**: lượng tài nguyên được **đảm bảo**. Scheduler dùng giá trị này để chọn node có đủ chỗ đặt pod.
- **`limits`**: **trần**. Vượt memory limit thì container bị OOMKilled; vượt CPU limit thì bị throttling (bóp, không bị kill).
- **QoS class** (lớp chất lượng dịch vụ) được K8s suy ra từ requests/limits, quyết định pod nào bị đuổi trước khi node thiếu tài nguyên: **Guaranteed** (requests = limits cho mọi container, bị đuổi sau cùng), **Burstable**, **BestEffort** (không đặt gì, bị đuổi đầu tiên).

**HPA (Horizontal Pod Autoscaler)** tự tăng giảm số pod theo metric:

```yaml
apiVersion: autoscaling/v2
kind: HorizontalPodAutoscaler
metadata:
  name: order-service
spec:
  scaleTargetRef:
    apiVersion: apps/v1
    kind: Deployment
    name: order-service
  minReplicas: 3
  maxReplicas: 20
  metrics:
    - type: Resource
      resource:
        name: cpu
        target:
          type: Utilization
          averageUtilization: 70      # % so với CPU REQUEST (không phải limit)
  behavior:
    scaleDown:
      stabilizationWindowSeconds: 300  # tránh scale xuống dao động
```

Ví dụ cách HPA tính: mỗi pod request 500m CPU, mục tiêu 70% tức 350m. Nếu 3 pod đang dùng trung bình 700m (140%), HPA tính số pod cần = 3 × 140 / 70 = 6, và scale lên 6 pod.

Những điểm cần biết:
- HPA cần **metrics-server** để lấy số liệu CPU/memory. Muốn scale theo metric tùy chỉnh (số request mỗi giây, Kafka lag) thì dùng Prometheus Adapter hoặc **KEDA** (event-driven autoscaling; scale theo Kafka consumer lag rất phổ biến).
- **Riêng với Java**: CPU tăng cao lúc khởi động (JIT compile) có thể kích hoạt scale-up giả. Memory **không phải metric tốt** để scale JVM, vì heap thường được giữ ở mức cao (GC không trả bộ nhớ lại cho hệ điều hành ngay).
- **PodDisruptionBudget** đảm bảo luôn còn tối thiểu một số pod khi node bị bảo trì hay nâng cấp.
- Scale số consumer Kafka vượt quá số partition **không có tác dụng**: mỗi partition chỉ được một consumer trong group đọc, consumer thừa sẽ ngồi không.

### 5.7. Lệnh kubectl hay dùng khi debug

```bash
kubectl get pods -l app=order-service -o wide
kubectl describe pod <pod>              # xem Events: OOMKilled, probe failed, ImagePullBackOff
kubectl logs <pod> --previous           # log của container trước khi restart
kubectl exec -it <pod> -- sh
kubectl top pod                          # CPU/memory (cần metrics-server)
kubectl rollout status deployment/order-service
kubectl rollout undo deployment/order-service
kubectl port-forward svc/order-service 8080:80
```

Các trạng thái lỗi thường gặp và nguyên nhân hay gặp:
- **`CrashLoopBackOff`**: ứng dụng thoát liên tục ngay sau khi khởi động; K8s restart với thời gian chờ tăng dần. Thường do sai cấu hình, thiếu secret, hoặc liveness quá gắt giết ứng dụng trước khi khởi động xong. Xem `kubectl logs --previous`.
- **`ImagePullBackOff`**: không kéo được image; sai tag hoặc thiếu quyền truy cập registry.
- **`Pending`**: không có node nào đủ tài nguyên theo requests.
- **`OOMKilled`**: vượt memory limit (Phần 4.3).

---

## Phần 6: CI/CD pipeline

### 6.1. Các giai đoạn điển hình

**Bài toán.** Không có pipeline tự động, quy trình release thường là: dev build trên máy mình, copy file jar lên server, chạy tay vài lệnh. Mỗi lần một kiểu, quên chạy test, build từ code chưa commit, và không ai biết production đang chạy bản nào.

**Ý tưởng.** **Pipeline CI/CD** tự động hóa toàn bộ con đường từ commit tới production, mỗi bước là một "cửa kiểm soát" chặn thay đổi lỗi lại sớm nhất có thể.

```
Commit/PR ─▶ Build & Unit test ─▶ Static analysis (SonarQube quality gate) ─▶ Integration test (Testcontainers)
          ─▶ Dependency scan (OWASP Dependency-Check/Snyk) ─▶ Build image ─▶ Image scan (Trivy/Grype)
          ─▶ Push registry (tag = git SHA) ─▶ Deploy dev ─▶ Smoke/E2E test ─▶ Deploy staging
          ─▶ (approval) ─▶ Deploy prod (rolling/canary) ─▶ Monitor & auto-rollback
```

Đọc sơ đồ: mỗi commit hoặc pull request kích hoạt build và unit test, rồi phân tích tĩnh với quality gate của SonarQube, integration test với Testcontainers, quét lỗ hổng dependency. Qua hết thì build image, quét lỗ hổng image, đẩy lên registry với tag là git SHA. Image đó được deploy lên dev, chạy smoke test, lên staging, chờ phê duyệt, rồi lên production theo rolling hoặc canary, có giám sát và tự rollback nếu metric xấu.

Ba thuật ngữ hay bị dùng lẫn:
- **CI (Continuous Integration)**: mọi commit đều được build và test tự động, và dev merge vào nhánh chính thường xuyên (hằng ngày) thay vì giữ nhánh riêng hàng tuần.
- **Continuous Delivery**: artifact **luôn ở trạng thái có thể release**; việc deploy lên production vẫn cần một người bấm phê duyệt.
- **Continuous Deployment**: mọi thay đổi qua được pipeline thì **tự động** lên production, không có bước phê duyệt thủ công.

**Nguyên tắc:**
- **Build once, deploy many**: cùng **một** image (cùng digest) đi qua dev, staging, production; khác biệt giữa các môi trường chỉ nằm ở cấu hình. **Không build lại cho từng môi trường**, vì build lại có thể ra một artifact khác (dependency SNAPSHOT đổi, base image đổi), và thứ bạn test ở staging không còn là thứ chạy trên production.
- **Tag image bằng git SHA hoặc semantic version**, không dùng `latest`, để luôn truy được image nào ứng với commit nào.
- **Pipeline nhanh** (mục tiêu dưới 10–15 phút cho mỗi PR): cache dependency, chạy song song, tách test chậm ra job riêng. Pipeline chậm thì dev sẽ tìm cách né nó.
- **Secret lấy từ vault hoặc secret store của hệ thống CI**, không bao giờ in ra log.

### 6.2. SonarQube

**SonarQube** là công cụ phân tích tĩnh (đọc code mà không chạy), phát hiện:
- **Bugs** và **vulnerabilities** (lỗ hổng bảo mật).
- **Security hotspots**: đoạn code nhạy cảm về bảo mật cần người xem xét (chưa chắc là lỗi).
- **Code smells** (code khó bảo trì), **duplication** (code trùng lặp).
- **Coverage**: tỉ lệ code được test bao phủ, lấy từ báo cáo của **JaCoCo**.

**Quality Gate** là bộ điều kiện pass/fail cho mỗi lần phân tích. Nên áp dụng cho **new code** (code mới hoặc code vừa sửa), ví dụ "coverage của new code ≥ 80%, không có bug hay vulnerability mới mức cao". Lý do: với dự án cũ, nếu bắt toàn bộ codebase đạt chuẩn thì không ai qua được gate; chỉ siết code mới thì chất lượng tăng dần mà không bắt team trả hết nợ kỹ thuật cũ cùng lúc.

Chạy: `mvn verify sonar:sonar -Dsonar.host.url=... -Dsonar.token=...` (tên property chứa token tùy phiên bản SonarQube và scanner; bản cũ dùng `sonar.login`).

```xml
<!-- JaCoCo tạo báo cáo coverage cho Sonar -->
<plugin>
  <groupId>org.jacoco</groupId>
  <artifactId>jacoco-maven-plugin</artifactId>
  <version>0.8.12</version>
  <executions>
    <execution><goals><goal>prepare-agent</goal></goals></execution>   <!-- gắn agent đo coverage khi chạy test -->
    <execution>
      <id>report</id>
      <phase>verify</phase>
      <goals><goal>report</goal></goals>                               <!-- xuất báo cáo ở phase verify -->
    </execution>
  </executions>
</plugin>
```

### 6.3. Security scanning

Các loại quét bảo mật trong pipeline, mỗi loại tìm một kiểu vấn đề khác nhau:
- **SCA (Software Composition Analysis)**: tìm lỗ hổng đã biết (CVE) trong **dependency**. Công cụ: OWASP Dependency-Check, Snyk, GitHub Dependabot, Renovate (tự tạo PR nâng phiên bản thư viện).
- **Image scan**: tìm lỗ hổng trong **package của hệ điều hành** trong base image và trong thư viện bên trong image. Công cụ: Trivy, Grype. Thường cấu hình fail pipeline với CVE mức CRITICAL/HIGH **đã có bản vá**.
- **SAST** (Static Application Security Testing, phân tích mã nguồn tìm lỗi bảo mật): SonarQube, Semgrep, CodeQL. **DAST** (Dynamic, tấn công thử ứng dụng đang chạy): OWASP ZAP trên môi trường staging.
- **Secret scanning**: tìm secret lỡ commit vào Git, ví dụ gitleaks.
- **Supply chain security**: tạo **SBOM** (CycloneDX Maven plugin; Boot 3.3+ hỗ trợ xem SBOM qua Actuator `/actuator/sbom`) và **ký image** (cosign) để đảm bảo image chạy trên production đúng là image pipeline đã build.

### 6.4. Ví dụ GitHub Actions

```yaml
name: ci
on:
  pull_request:
  push:
    branches: [main]

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with: { fetch-depth: 0 }                 # Sonar cần lịch sử để tính new code
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '21'
          cache: maven                           # cache ~/.m2 giữa các lần chạy
      - name: Build & test (unit + integration với Testcontainers)
        run: ./mvnw -B verify
      - name: SonarQube scan
        if: github.event_name == 'push'
        run: ./mvnw -B sonar:sonar -Dsonar.host.url=${{ secrets.SONAR_HOST_URL }} -Dsonar.token=${{ secrets.SONAR_TOKEN }}
      - name: Build image
        run: docker build -t registry.example.com/order-service:${{ github.sha }} .
      - name: Scan image
        uses: aquasecurity/trivy-action@master   # thực tế nên ghim phiên bản/commit cụ thể
        with:
          image-ref: registry.example.com/order-service:${{ github.sha }}
          severity: CRITICAL,HIGH
          exit-code: '1'                         # có CVE mức cao → fail job
          ignore-unfixed: true                   # bỏ qua CVE chưa có bản vá
      # push image + cập nhật manifest GitOps ở job tiếp theo
```

Kết quả: mỗi PR được build, chạy test và quét image; nếu có CVE CRITICAL/HIGH đã có bản vá, job fail và PR không merge được (khi bật branch protection).

### 6.5. Deploy: push-based vs GitOps

Có hai cách đưa thay đổi lên cluster:
- **Push-based**: pipeline CI tự chạy `kubectl apply` hoặc `helm upgrade`, nghĩa là hệ thống CI phải giữ credential có quyền ghi vào cluster.
- **GitOps** (Argo CD, Flux): một Git repo chứa manifest K8s là **nguồn sự thật**. Một controller chạy **bên trong** cluster liên tục **kéo** repo về và đồng bộ trạng thái cluster cho khớp. CI chỉ việc cập nhật tag image trong repo manifest (một commit).

Ưu điểm của GitOps:
- Mọi thay đổi trên cluster đều có lịch sử audit trong Git (ai đổi gì, khi nào, ai duyệt).
- Rollback bằng `git revert`.
- Cluster không phải mở credential cho hệ thống bên ngoài.
- Phát hiện **drift**: ai đó sửa tay trên cluster, controller thấy khác Git và báo hoặc tự sửa lại.

Đóng gói manifest: **Helm** (template + file values cho từng môi trường) hoặc **Kustomize** (một bộ manifest gốc + các overlay vá thêm cho từng môi trường).

**Khi phỏng vấn, trả lời gọn như sau:** *"Pipeline của tôi: build và unit test, integration test với Testcontainers, quality gate SonarQube áp dụng cho new code với coverage từ JaCoCo, quét dependency, build image, quét image bằng Trivy, push với tag là git SHA. Deploy theo GitOps: CI chỉ cập nhật tag trong repo manifest, Argo CD trong cluster kéo về và đồng bộ, lên dev, smoke test, staging, phê duyệt, rồi canary lên production có giám sát và tự rollback. Nguyên tắc quan trọng là build once, deploy many: cùng một image đi qua mọi môi trường, chỉ cấu hình khác nhau."*

---

## Phần 7: 12-Factor App

**12-Factor App** là bộ 12 nguyên tắc (do đội ngũ Heroku đúc kết) để xây dựng ứng dụng chạy tốt trên cloud: dễ deploy, dễ scale, dễ vận hành. Spring Boot chạy trên Kubernetes đáp ứng gần như tự nhiên phần lớn các nguyên tắc này. Giải thích các factor quan trọng nhất trước, bảng đầy đủ sau.

- **Config (factor 3)**: cấu hình thay đổi theo môi trường (URL DB, mật khẩu) phải nằm **ngoài code**, trong môi trường chạy. Cùng một image chạy ở dev và production chỉ khác biến môi trường. Spring Boot đáp ứng bằng externalized config, biến môi trường, profile, ConfigMap/Secret.
- **Processes (factor 6)**: tiến trình **stateless, không chia sẻ gì** với nhau; trạng thái nằm ở backing service (DB, Redis). Đây là điều kiện để scale ngang.
- **Port binding (factor 7)**: ứng dụng tự mở port và phục vụ HTTP, không cần deploy vào một app server bên ngoài. Spring Boot có embedded Tomcat/Netty.
- **Disposability (factor 9)**: khởi động nhanh, tắt êm. Process có thể bị dừng bất cứ lúc nào mà không làm hỏng dữ liệu: graceful shutdown, xử lý SIGTERM, job idempotent.
- **Logs (factor 11)**: ứng dụng không quản lý file log, chỉ ghi log như một luồng sự kiện ra **stdout**; hạ tầng (agent thu log) lo việc gom và lưu trữ.
- **Build, release, run (factor 5)**: tách biệt ba giai đoạn: build tạo image, release là image cộng cấu hình, run là chạy release đó. Chính là "build once, deploy many".

| # | Factor | Ý nghĩa | Spring Boot / K8s đáp ứng thế nào |
|---|---|---|---|
| 1 | Codebase | Một codebase trong VCS, nhiều lần deploy. | Một repo/module cho mỗi service. |
| 2 | Dependencies | Khai báo tường minh và cô lập dependency. | `pom.xml`, Maven Wrapper, fat jar chứa mọi dependency. |
| 3 | Config | Cấu hình nằm trong môi trường, không nằm trong code. | Externalized config, biến môi trường, ConfigMap/Secret, profile. |
| 4 | Backing services | DB, cache, broker là tài nguyên gắn vào qua URL/config. | `spring.datasource.url`; đổi DB không phải đổi code. |
| 5 | Build, release, run | Tách biệt ba giai đoạn. | Build image một lần; release = image + config; run trên K8s. |
| 6 | Processes | Stateless, không chia sẻ gì giữa các tiến trình. | Session ở Redis, không lưu file local. |
| 7 | Port binding | Ứng dụng tự phục vụ qua port. | Embedded Tomcat/Netty, `server.port` (không cần deploy WAR vào app server). |
| 8 | Concurrency | Scale bằng cách thêm tiến trình. | Thêm pod (HPA). |
| 9 | Disposability | Khởi động nhanh, tắt êm. | Graceful shutdown, xử lý SIGTERM, job idempotent; tối ưu startup (CDS, native). |
| 10 | Dev/prod parity | Các môi trường giống nhau nhất có thể. | Docker, Testcontainers, Docker Compose support (Boot 3.1+). |
| 11 | Logs | Log là luồng sự kiện ghi ra stdout. | Log ra console (structured JSON từ Boot 3.4+), không ghi file; agent thu gom. |
| 12 | Admin processes | Tác vụ quản trị chạy như tiến trình một lần. | Flyway/Liquibase migration, K8s Job, Spring Batch. |

Phần mở rộng hay được nhắc: cuốn "Beyond the Twelve-Factor App" (Kevin Hoffman) bổ sung API first, telemetry, và security (authentication/authorization).

---

## Phần 8: Git workflow

### 8.1. Các mô hình nhánh

**Bài toán.** Mười dev cùng làm trên một repo. Nếu ai cũng commit thẳng vào `main`, code dở dang lẫn với code sắp release. Nếu mỗi người giữ nhánh riêng hàng tháng, lúc merge sẽ là thảm họa. Mô hình nhánh (branching model) là quy ước chung để cân bằng hai cực đó.

- **Git Flow**: nhiều loại nhánh: `main` (code đã release), `develop` (tích hợp), `feature/*`, `release/*` (chuẩn bị phát hành), `hotfix/*` (sửa gấp trên production). Phù hợp phần mềm phát hành theo phiên bản định kỳ, phải duy trì nhiều phiên bản song song (phần mềm đóng gói, thư viện).
- **GitHub Flow**: đơn giản hơn nhiều. `main` luôn ở trạng thái deploy được; mỗi tính năng là một nhánh ngắn, mở PR, review, merge, rồi deploy. Phù hợp web/SaaS deploy liên tục.
- **Trunk-based development**: mọi người merge vào nhánh chính (trunk) **rất thường xuyên**, ít nhất mỗi ngày; nhánh sống rất ngắn (vài giờ tới một hai ngày). Tính năng chưa xong vẫn được merge nhưng bị ẩn sau **feature flag** (cờ bật/tắt tính năng lúc chạy). Phù hợp với tổ chức có CI/CD trưởng thành, team lớn deploy nhiều lần mỗi ngày.
- **GitLab Flow**: GitHub Flow cộng thêm các nhánh theo môi trường (`staging`, `production`) hoặc nhánh release, để kiểm soát việc triển khai theo môi trường.

| Mô hình | Mô tả | Phù hợp |
|---|---|---|
| **Git Flow** | `main`, `develop`, `feature/*`, `release/*`, `hotfix/*`. | Phát hành theo phiên bản định kỳ, nhiều phiên bản song song (phần mềm đóng gói). |
| **GitHub Flow** | `main` luôn deploy được; nhánh feature ngắn, PR, review, merge, deploy. | Web/SaaS deploy liên tục. |
| **Trunk-based development** | Mọi người merge vào trunk thường xuyên (ít nhất mỗi ngày), nhánh rất ngắn, dùng **feature flag** cho tính năng chưa xong. | CI/CD trưởng thành, team lớn deploy nhiều lần mỗi ngày. |
| GitLab Flow | GitHub Flow + nhánh môi trường (`staging`, `production`) hoặc nhánh release. | Kiểm soát triển khai theo môi trường. |

**Nhận định senior:** nhánh sống càng lâu thì càng lệch xa `main`, merge conflict càng lớn, và lỗi tích hợp chỉ lộ ra rất muộn ("merge hell"). Trunk-based kết hợp feature flag và CI mạnh là xu hướng của các tổ chức hiệu suất cao, theo nghiên cứu DORA (bộ chỉ số về hiệu quả giao phần mềm).

### 8.2. Merge vs Rebase vs Squash

Ba cách đưa commit của nhánh feature vào `main`:
- **Merge commit** (`git merge --no-ff`): giữ nguyên toàn bộ lịch sử của nhánh và thêm một commit merge. Không viết lại gì, an toàn; nhưng lịch sử nhiều nhánh đan xen khó đọc.
- **Rebase** (`git rebase main`): **viết lại** các commit của nhánh feature để chúng nằm nối tiếp trên đỉnh `main`, như thể bạn bắt đầu nhánh từ `main` mới nhất. Lịch sử thẳng, dễ đọc. Nhưng vì commit được viết lại (đổi hash), **không được rebase nhánh đã chia sẻ** (đã push và người khác đang dùng): người kia sẽ có lịch sử lệch với bạn. Nếu buộc phải push lại sau rebase, dùng `git push --force-with-lease` (chỉ ghi đè nếu remote vẫn đúng như bạn thấy lần cuối) thay vì `--force` (ghi đè mù quáng, có thể xóa commit của người khác).
- **Squash merge**: gộp mọi commit của PR thành **một** commit trên `main`. Lịch sử `main` gọn, mỗi commit là một tính năng; đổi lại mất chi tiết các commit nhỏ.

Các lệnh hữu ích:
- `git cherry-pick`: mang một commit cụ thể sang nhánh khác (ví dụ mang hotfix sang nhánh release).
- `git revert`: tạo một commit mới **đảo ngược** một commit cũ. An toàn trên nhánh chia sẻ vì không viết lại lịch sử.
- `git reset`: di chuyển HEAD về commit khác. Chỉ dùng cho nhánh cục bộ chưa push.
- `git bisect`: tìm commit gây bug bằng tìm kiếm nhị phân qua lịch sử.
- `git reflog`: xem mọi vị trí HEAD từng đi qua, để khôi phục commit tưởng đã "mất" sau reset hay rebase.

> 💡 **Liên hệ .NET**: các khái niệm Git không phụ thuộc ngôn ngữ. Nếu team .NET cũ của bạn dùng Azure DevOps, "squash merge" và "rebase and fast-forward" là các tùy chọn merge PR tương ứng ở đó.

### 8.3. Quy ước

- **Conventional Commits**: commit message theo mẫu `type(scope): mô tả`, ví dụ `feat(order): add idempotency key`, `fix(payment): handle timeout`, `chore:`, `refactor:`, và `BREAKING CHANGE:` cho thay đổi phá vỡ tương thích. Nhờ quy ước này, công cụ có thể **tự sinh changelog** và **tự tính semantic version** (`feat` tăng MINOR, `fix` tăng PATCH, `BREAKING CHANGE` tăng MAJOR).
- **Semantic Versioning**: `MAJOR.MINOR.PATCH`. Tăng MAJOR khi phá vỡ tương thích, MINOR khi thêm tính năng tương thích ngược, PATCH khi sửa lỗi.
- **Branch protection**: bắt buộc qua PR, có review, CI xanh trước khi merge; file **CODEOWNERS** chỉ định ai phải review phần code nào.
- **PR nhỏ, một mục đích**, mô tả rõ ràng, liên kết với ticket.

---

## Góc nhìn từ .NET

Phần lớn khái niệm ở file này có tương đương trực tiếp bên .NET, nên bạn chủ yếu cần học "tên mới cho thứ đã biết". Ba điểm khác biệt đáng chú ý nhất:

**Thứ nhất, cấu trúc dự án và test.** Bên .NET, test là một project riêng tham chiếu project chính, cùng nằm trong solution. Bên Maven, test nằm trong cùng module (`src/test/java`) và được tách khỏi code chính bằng scope `test`. Và `mvn install` không cài gì cả, nó chỉ copy artifact vào `~/.m2` cho các project khác trên máy dùng.

**Thứ hai, giải quyết xung đột phiên bản.** NuGet chọn "lowest applicable version" và direct dependency thắng; Maven chọn bản gần nhất trong cây; Gradle chọn bản cao nhất. Ba quy tắc khác nhau, nên đừng mang trực giác từ NuGet sang Maven. `mvn dependency:tree` tương ứng `dotnet list package --include-transitive`, còn `dotnet nuget why` (SDK 8.0.4xx+) tương ứng việc lọc cây bằng `-Dincludes`.

**Thứ ba, bộ nhớ trong container.** .NET GC tự nhận giới hạn cgroup từ .NET Core 3.0 và khi có memory limit thì mặc định cho heap tới khoảng 75% limit, nên dev .NET ít khi phải chỉnh. JVM cũng nhận biết container nhưng heap mặc định chỉ 25% limit, nên **bắt buộc** phải đặt `MaxRAMPercentage`. Đây là chỗ dev .NET chuyển sang Java hay bỏ sót.

| Java | .NET | Ghi chú |
|---|---|---|
| `mvn clean package` | `dotnet build` / `dotnet publish` | |
| `mvn test` | `dotnet test` | |
| `mvn dependency:tree` | `dotnet list package --include-transitive` | `dotnet nuget why` (SDK 8.0.4xx+) giải thích vì sao một package bị kéo vào. |
| Parent POM | `Directory.Build.props` | Thuộc tính dùng chung cho nhiều project. |
| BOM / `dependencyManagement` | Central Package Management (`Directory.Packages.props`) | Quản lý phiên bản tập trung. |
| Fat jar | Self-contained / single-file publish | Một artifact chạy được độc lập. |
| Layered jar + multi-stage Dockerfile | Multi-stage với `mcr.microsoft.com/dotnet/sdk` rồi `aspnet` runtime | Restore riêng `.csproj` trước để cache layer, cùng ý tưởng với `dependency:go-offline`. |
| Buildpacks / Jib | `dotnet publish /t:PublishContainer` (SDK container support, .NET 7+) | Giống Jib: build image không cần Dockerfile. |
| `MaxRAMPercentage` | `DOTNET_GCHeapHardLimitPercent`, GC tự nhận cgroup limit | .NET GC container-aware từ .NET Core 3.0. |
| Actuator liveness/readiness | ASP.NET Core Health Checks với tag `live`/`ready` | |
| `server.shutdown=graceful` | `HostOptions.ShutdownTimeout`, `IHostApplicationLifetime` | |
| Spring profiles + `application-{profile}.yml` | `appsettings.{Environment}.json` + `ASPNETCORE_ENVIRONMENT` | Relaxed binding `SPRING_DATASOURCE_URL` tương ứng `ConnectionStrings__Default` (dấu `__` thay `:`). |
| SonarQube Maven plugin | SonarScanner for .NET (`dotnet sonarscanner begin/end`) | |
| JaCoCo | Coverlet | Đo coverage. |

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Maven lifecycle gồm những gì? `mvn install` chạy những phase nào?**
<details><summary>Đáp án</summary>

Maven có ba lifecycle: clean, default, site. `mvn install` chạy mọi phase của lifecycle default từ đầu tới install.

Cụ thể là validate, compile, test, package, verify, install, cùng các phase trung gian (process-resources, test-compile, integration-test...). Phase install copy artifact vào local repository `~/.m2` để các project khác trên cùng máy dùng được; nó **không** "cài đặt" gì lên server. Xem Phần 1.2.

**Điểm cộng:** nói rõ chạy một phase là chạy mọi phase trước nó trong cùng lifecycle, và `mvn clean install` thực ra gọi hai lifecycle: clean rồi default.

</details>

**Q2. Phase và goal khác nhau thế nào?**
<details><summary>Đáp án</summary>

Phase là một bước có tên trong lifecycle và tự nó không làm gì; goal là tác vụ cụ thể của một plugin, được gắn vào phase để làm việc thật.

`mvn package` chạy lần lượt các phase, mỗi phase kích hoạt các goal được gắn vào nó, như `compiler:compile` ở compile, `surefire:test` ở test, `jar:jar` ở package. Goal cũng có thể gọi trực tiếp mà không qua lifecycle, ví dụ `mvn dependency:tree`.

**Điểm cộng:** nêu được cách gắn thêm goal vào phase qua `<executions>` trong POM, ví dụ JaCoCo `report` gắn vào phase verify.

</details>

**Q3. Các dependency scope trong Maven?**
<details><summary>Đáp án</summary>

Có sáu scope: compile, provided, runtime, test, system, import.

- `compile` (mặc định): có ở mọi nơi và truyền bắc cầu.
- `provided`: có lúc compile và test nhưng không đóng gói, vì môi trường cung cấp; ví dụ servlet API, Lombok.
- `runtime`: chỉ có lúc test và chạy, không có lúc compile; ví dụ JDBC driver.
- `test`: chỉ cho test.
- `system`: đã deprecated.
- `import`: dùng trong `dependencyManagement` để nhập BOM.

Bảng chi tiết ở Phần 1.3.

**Điểm cộng:** giải thích vì sao JDBC driver nên để `runtime`: để code không lỡ phụ thuộc vào class cụ thể của driver; và nhắc `test`/`provided` không truyền bắc cầu.

</details>

**Q4. `dependencyManagement` khác `dependencies` thế nào?**
<details><summary>Đáp án</summary>

`dependencies` thực sự thêm thư viện vào project; `dependencyManagement` chỉ khai báo phiên bản và scope mặc định, áp dụng khi thư viện đó được dùng, và không thêm gì vào classpath.

Phiên bản trong `dependencyManagement` áp dụng cho cả khai báo trực tiếp (khi đó không cần ghi version) lẫn dependency bắc cầu. Nó thường được đặt ở parent POM hoặc BOM để đồng bộ phiên bản cho nhiều module.

**Điểm cộng:** nhắc `dependencyManagement` thắng cả quy tắc nearest definition, nên là cách ưu tiên để ghim phiên bản khi có xung đột.

</details>

**Q5. Multi-stage build là gì? Lợi ích?**
<details><summary>Đáp án</summary>

Multi-stage build là Dockerfile có nhiều `FROM`: stage build dùng JDK và Maven để biên dịch, stage runtime chỉ copy kết quả sang một image JRE nhỏ.

Lợi ích: image cuối nhỏ, bề mặt tấn công ít hơn, không chứa công cụ build, mã nguồn hay thư mục `.m2`. Kết hợp với layered jar của Spring Boot, mỗi lần sửa code chỉ layer application thay đổi. Dockerfile mẫu ở Phần 3.2.

**Điểm cộng:** nhắc thêm các điểm đi kèm: copy `pom.xml` trước để cache bước tải dependency, chạy bằng user không phải root, exec form ENTRYPOINT.

</details>

**Q6. Liveness và readiness probe khác nhau thế nào?**
<details><summary>Đáp án</summary>

Liveness fail thì container bị restart; readiness fail thì pod bị gỡ khỏi Service, không nhận traffic nhưng không bị restart.

Spring Boot cung cấp sẵn `/actuator/health/liveness` và `/actuator/health/readiness`. Ngoài ra có startup probe cho ứng dụng khởi động chậm; liveness và readiness chỉ chạy sau khi startup pass. Xem Phần 5.4.

**Điểm cộng:** nhấn mạnh không đưa DB vào liveness, vì DB chập chờn sẽ làm mọi pod restart cùng lúc mà restart cũng không sửa được DB.

</details>

**Q7. ConfigMap và Secret khác nhau thế nào?**
<details><summary>Đáp án</summary>

ConfigMap dành cho cấu hình không nhạy cảm; Secret dành cho dữ liệu nhạy cảm và được K8s xử lý riêng (RBAC chặt hơn, có thể mã hóa at rest, mount qua tmpfs trong bộ nhớ).

Điều quan trọng cần biết: Secret mặc định **chỉ được encode base64, không được mã hóa**. Cần bật encryption at rest cho etcd, giới hạn quyền đọc bằng RBAC, và dùng công cụ như External Secrets Operator, Sealed Secrets hoặc Vault thay vì commit Secret vào Git.

**Điểm cộng:** nêu được ba cách Spring Boot đọc cấu hình từ K8s: biến môi trường với relaxed binding, config tree, Spring Cloud Kubernetes.

</details>

**Q8. 12-factor app là gì? Kể vài factor.**
<details><summary>Đáp án</summary>

Là bộ 12 nguyên tắc để xây dựng ứng dụng cloud-native dễ deploy, dễ scale, dễ vận hành.

Những factor quan trọng nhất: config nằm trong môi trường, process stateless, port binding (ứng dụng tự phục vụ HTTP), disposability (khởi động nhanh, tắt êm), log ra stdout, dev/prod parity, tách biệt build-release-run. Bảng đầy đủ ở Phần 7.

**Điểm cộng:** nối từng factor với tính năng cụ thể của Spring Boot: externalized config, embedded Tomcat, graceful shutdown, Testcontainers, Flyway chạy như admin process.

</details>

### Trung cấp

**Q9. Maven giải quyết xung đột phiên bản thế nào? Bạn debug `NoSuchMethodError` ra sao?**
<details><summary>Đáp án</summary>

Maven chọn bản gần nhất trong cây dependency, cùng độ sâu thì bản khai báo trước thắng, và `dependencyManagement` ghi đè tất cả; Maven không chọn bản mới nhất.

Debug: chạy `mvn dependency:tree -Dverbose -Dincludes=<group>:<artifact>` để thấy bản được chọn và các bản bị loại. Sửa bằng cách ghim phiên bản trong `dependencyManagement` (hoặc ghi đè property phiên bản của Boot), hoặc exclusion. Ngăn tái diễn bằng Enforcer với `dependencyConvergence` hoặc `requireUpperBoundDeps`. Ví dụ đầy đủ ở Phần 1.4.

**Điểm cộng:** giải thích vì sao lỗi chỉ lộ ra lúc runtime: thư viện được compile với API của phiên bản mới nhưng lúc chạy gặp phiên bản cũ.

</details>

**Q10. BOM là gì? `spring-boot-starter-parent` khác import `spring-boot-dependencies` thế nào?**
<details><summary>Đáp án</summary>

BOM là một POM chỉ chứa `dependencyManagement` cho một bộ thư viện tương thích nhau. Parent mang theo nhiều hơn BOM: cả cấu hình plugin, Java version, resource filtering, và cho phép ghi đè phiên bản bằng property.

Import BOM chỉ có phần quản lý phiên bản. Dùng khi dự án đã có parent của công ty (Maven chỉ cho một parent). Khi đó phải tự cấu hình `spring-boot-maven-plugin`, và muốn ghi đè phiên bản thì khai báo BOM/version riêng **trước** BOM của Boot vì cái khai báo đầu tiên thắng. Xem Phần 1.5.

**Điểm cộng:** nêu ví dụ import thêm `spring-cloud-dependencies` cạnh BOM của Boot.

</details>

**Q11. Layered jar là gì và giúp gì cho Docker?**
<details><summary>Đáp án</summary>

Layered jar là việc Spring Boot chia nội dung fat jar thành các layer theo tần suất thay đổi: dependencies, spring-boot-loader, snapshot-dependencies, application.

Bạn extract chúng bằng `-Djarmode=tools` (Boot 3.3+) hoặc `layertools` (bản trước), rồi copy từng layer thành một layer Docker riêng theo thứ tự ít đổi tới nhiều đổi. Khi chỉ code thay đổi, chỉ layer application (vài trăm KB) phải build và push lại; các layer dependency được lấy từ cache.

**Điểm cộng:** nhắc launcher đổi tên ở Boot 3.2 thành `org.springframework.boot.loader.launch.JarLauncher`.

</details>

**Q12. JVM chạy trong container cần lưu ý gì về bộ nhớ?**
<details><summary>Đáp án</summary>

Dùng JDK nhận biết container, đặt `MaxRAMPercentage` khoảng 60–75% vì mặc định heap chỉ 25% limit, và chừa chỗ cho phần bộ nhớ ngoài heap.

Chi tiết:
- JDK container-aware: Java 10+ hoặc 8u191+; với cgroup v2 cần JDK 15+, 11.0.16+ hoặc 8u372+.
- Off-heap gồm metaspace, thread stack, direct buffer, code cache.
- Memory limit bằng memory request.
- Phân biệt OOMKilled (kernel giết) với OutOfMemoryError (JVM ném).
- Bật `ExitOnOutOfMemoryError` và ghi heap dump ra volume.

Xem Phần 4.

**Điểm cộng:** nêu Native Memory Tracking (`jcmd <pid> VM.native_memory summary`) để tìm vùng off-heap tăng.

</details>

**Q13. Vì sao dùng exec form trong ENTRYPOINT?**
<details><summary>Đáp án</summary>

Để tiến trình java là PID 1 và nhận trực tiếp SIGTERM khi container bị dừng, nhờ đó graceful shutdown hoạt động.

Với shell form, lệnh chạy qua `/bin/sh -c`, shell là PID 1 và thường không chuyển tiếp tín hiệu cho java. Java không biết mình sắp bị dừng, nên hết grace period thì bị SIGKILL, các request đang xử lý bị cắt ngang.

**Điểm cộng:** nêu cách khác nếu buộc phải dùng script khởi động: kết thúc script bằng `exec java ...` để java thay thế shell làm PID 1.

</details>

**Q14. Rolling update làm sao để không downtime?**
<details><summary>Đáp án</summary>

Kết hợp chiến lược rolling update đúng, readiness probe chính xác và graceful shutdown có `preStop`.

Các thành phần:
- `maxUnavailable: 0`, `maxSurge: 1`.
- Readiness probe phản ánh đúng lúc ứng dụng sẵn sàng.
- `server.shutdown=graceful`.
- `preStop` sleep để chờ việc gỡ endpoint khỏi Service lan truyền xong.
- `terminationGracePeriodSeconds` lớn hơn tổng preStop và shutdown timeout.
- Migration DB backward compatible.
- Đủ replica và PodDisruptionBudget.

Trình tự chi tiết ở Phần 5.5.

**Điểm cộng:** giải thích được vì sao cần `preStop`: việc gỡ endpoint và việc gửi SIGTERM diễn ra song song.

</details>

**Q15. Gradle `implementation` khác `api` thế nào?**
<details><summary>Đáp án</summary>

`implementation` không lộ dependency ra classpath compile của module dùng mình; `api` thì lộ ra.

Với `implementation`, thay đổi trong dependency nội bộ không làm các module phía trên phải compile lại, và chúng cũng không lỡ phụ thuộc vào nó. Dùng `api` khi kiểu của dependency xuất hiện trong public API của bạn (ví dụ method public trả về class của thư viện đó). Maven không có sự phân biệt này.

**Điểm cộng:** nhắc `api` cần plugin `java-library`, và khác biệt về giải quyết xung đột: Gradle chọn bản cao nhất, Maven chọn bản gần nhất.

</details>

**Q16. Pipeline CI/CD của bạn gồm những bước nào?**
<details><summary>Đáp án</summary>

Build và test, kiểm soát chất lượng và bảo mật, build image một lần, rồi đưa cùng image đó qua các môi trường bằng GitOps.

Cụ thể: build + unit test, integration test (Testcontainers), quality gate SonarQube (coverage new code từ JaCoCo), quét dependency, build image (layered hoặc Jib), quét image (Trivy), push với tag SHA, deploy dev qua GitOps (Argo CD), smoke test, staging, phê duyệt, production theo canary hoặc rolling, giám sát và tự rollback. Xem Phần 6.

**Điểm cộng:** nhấn mạnh "build once, deploy many" và giải thích vì sao không build lại cho từng môi trường.

</details>

### Senior

**Q17. Pod Spring Boot bị restart liên tục, bạn điều tra thế nào?**
<details><summary>Đáp án</summary>

Bắt đầu từ lý do restart do K8s ghi lại, rồi xem log của lần chạy trước, và xử lý theo từng nguyên nhân.

Các bước:
1. `kubectl describe pod` để xem lý do: OOMKilled (exit 137), liveness probe failed, hay exit code khác.
2. `kubectl logs --previous` để xem log của container trước khi chết.
3. Nếu liveness fail lúc khởi động: ứng dụng khởi động chậm (CPU limit thấp, warm-up), thêm startup probe.
4. Nếu OOMKilled: kiểm tra `MaxRAMPercentage`, dùng NMT, đếm số thread.
5. Nếu thoát do lỗi cấu hình: thiếu Secret/ConfigMap, sai URL DB.
6. Nếu liveness phụ thuộc DB: bỏ DB khỏi liveness.

**Điểm cộng:** nhắc `CrashLoopBackOff` có thời gian chờ tăng dần nên cần xem đúng log của lần chạy trước bằng `--previous`.

</details>

**Q18. Có nên đặt CPU limit cho ứng dụng Java trên K8s không?**
<details><summary>Đáp án</summary>

Đây là chủ đề tranh luận có hai phía; nhiều team chọn chỉ đặt CPU request, bỏ CPU limit, nhưng luôn đặt memory limit bằng request.

CPU limit gây CFS throttling, làm latency tăng đột biến, khởi động chậm (JIT) và GC chậm. Bỏ limit thì pod dùng được CPU rảnh của node khi cần, còn request vẫn đảm bảo lịch trình và chia sẻ công bằng. Nhưng khi bỏ limit, JVM thấy số CPU của cả node và có thể tạo quá nhiều thread GC/ForkJoin, nên đặt `-XX:ActiveProcessorCount`. Quyết định cuối cùng còn tùy chính sách multi-tenant của cluster. Xem Phần 4.4.

**Điểm cộng:** giải thích cơ chế CFS quota (chu kỳ 100 ms, dùng hết quota thì bị bóp tới hết chu kỳ).

</details>

**Q19. Bạn thiết kế quy trình release cho 20 microservice thế nào?**
<details><summary>Đáp án</summary>

Mỗi service release độc lập, với các hàng rào tự động để một service không phá service khác.

Cụ thể:
- Pipeline và versioning độc lập cho từng service.
- Trunk-based + feature flag.
- Contract test (Spring Cloud Contract, Pact) trong CI để không phá consumer.
- Image bất biến, tag bằng SHA.
- GitOps với Helm hoặc Kustomize, mỗi môi trường một overlay.
- Canary có phân tích metric tự động (Argo Rollouts).
- Migration DB theo expand-contract.
- Observability theo version.
- Rollback một service không ảnh hưởng service khác.

**Điểm cộng:** chỉ ra rằng nếu các service luôn phải release cùng nhau thì đó là dấu hiệu distributed monolith, cần xem lại ranh giới.

</details>

**Q20. Buildpacks, Jib hay Dockerfile — chọn gì?**
<details><summary>Đáp án</summary>

Mỗi lựa chọn có chỗ đứng riêng; tổ chức lớn thường chuẩn hóa Buildpacks hoặc một Dockerfile base chung.

- **Dockerfile**: toàn quyền kiểm soát, nhưng phải tự bảo trì best practice.
- **Buildpacks**: chuẩn hóa toàn tổ chức, có memory calculator, rebase base image dễ, có SBOM; cần Docker daemon, ít tùy biến.
- **Jib**: nhanh, không cần Docker daemon (tốt cho CI không có Docker), chia layer tốt, tích hợp Maven/Gradle; chỉ dành cho ứng dụng JVM.

**Điểm cộng:** nhắc khả năng rebase của Buildpacks khi vá CVE ở base image mà không cần build lại ứng dụng.

</details>

**Q21. Làm sao giảm thời gian khởi động Spring Boot trong container?**
<details><summary>Đáp án</summary>

Kết hợp giảm việc phải làm lúc khởi động, tận dụng các công nghệ JVM mới, và đảm bảo đủ CPU lúc khởi động.

Các cách:
- Lazy initialization có chọn lọc (`spring.main.lazy-initialization`), cẩn thận vì lỗi cấu hình bị phát hiện muộn.
- Bỏ auto-configuration không cần.
- CDS/AppCDS (Boot 3.3 hỗ trợ), CRaC.
- GraalVM native image (Spring AOT) cho serverless hoặc scale-to-zero.
- Đủ CPU lúc khởi động (không đặt limit chặt).
- Tránh việc nặng trong `@PostConstruct`: warm-up bất đồng bộ và để readiness phản ánh trạng thái.

**Điểm cộng:** nêu đánh đổi của native image: build lâu, reflection phải khai báo, throughput đỉnh có thể thấp hơn JIT.

</details>

**Q22. Multi-module Maven lớn build chậm, bạn tối ưu thế nào?**
<details><summary>Đáp án</summary>

Song song hóa, chỉ build những gì thay đổi, cache mạnh, và tách test chậm.

Các cách:
- Build song song với `-T 1C`.
- Chỉ build module thay đổi với `-pl ... -am` (hoặc `-amd` để build cả module phụ thuộc vào nó).
- Cache `~/.m2` trong CI.
- Tách integration test sang Failsafe, chạy song song hoặc ở job riêng.
- Maven Build Cache Extension (của Apache) để tái sử dụng output.
- Maven Daemon (`mvnd`).
- Bỏ plugin không cần ở các phase sớm.
- Cân nhắc Gradle nếu cần build cache mạnh.

**Điểm cộng:** đo trước khi tối ưu, ví dụ xem plugin nào tốn thời gian nhất trong log build.

</details>

**Q23. Rolling update và DB migration: làm sao đổi tên một cột an toàn?**
<details><summary>Đáp án</summary>

Dùng mô hình expand–contract qua nhiều lần release, vì trong lúc rolling update phiên bản cũ và mới chạy song song trên cùng schema.

Các bước:
1. Thêm cột mới; code ghi vào cả hai cột, vẫn đọc cột cũ.
2. Backfill dữ liệu sang cột mới.
3. Code chuyển sang đọc cột mới.
4. Ngừng ghi cột cũ.
5. Xóa cột cũ.

Migration chạy bằng Flyway/Liquibase như một admin process (K8s Job, hoặc lúc khởi động có khóa).

**Điểm cộng:** giải thích chuyện gì xảy ra nếu `RENAME COLUMN` thẳng: pod phiên bản cũ đang chạy sẽ lỗi ngay lập tức vì không tìm thấy cột.

</details>

**Q24. Trunk-based development và Git Flow, bạn chọn gì?**
<details><summary>Đáp án</summary>

Với SaaS deploy liên tục, tôi chọn trunk-based; Git Flow hợp với sản phẩm phát hành theo phiên bản cần duy trì nhiều bản song song.

Trunk-based (nhánh ngắn, merge hằng ngày, feature flag, CI mạnh) giảm merge hell và tăng tần suất deploy. Nhưng nó chỉ thành công khi có test tự động tốt, review nhanh, và feature flag có quy trình dọn dẹp (cờ cũ không dọn sẽ thành nợ kỹ thuật).

**Điểm cộng:** dẫn nghiên cứu DORA về mối liên hệ giữa trunk-based và hiệu suất giao phần mềm.

</details>

**Q25. Image có CVE nghiêm trọng trên production, bạn xử lý thế nào?**
<details><summary>Đáp án</summary>

Đánh giá mức ảnh hưởng thật, vá và deploy theo quy trình khẩn, rồi cải thiện quy trình để phát hiện sớm hơn.

- **Đánh giá**: CVE nằm ở package hệ điều hành hay thư viện Java; có thật sự khai thác được trong ngữ cảnh của mình không (reachability); mức độ nghiêm trọng.
- **Vá**: nâng base image (Buildpacks rebase nhanh) hoặc nâng phiên bản dependency (ghi đè property của Boot hoặc `dependencyManagement`), build lại, chạy pipeline, deploy theo quy trình khẩn.
- **Ngăn tái diễn**: quét định kỳ cả image đang chạy chứ không chỉ lúc build, dùng Renovate/Dependabot, và có SBOM để tra cứu nhanh service nào bị ảnh hưởng.

**Điểm cộng:** nhấn mạnh vai trò của SBOM: khi một CVE lớn xuất hiện, bạn trả lời được ngay "những service nào đang dùng thư viện này".

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Maven chọn phiên bản mới nhất khi có xung đột."**
   - (a) Sai: tin rằng Maven tự lấy bản mới nhất.
   - (b) Vì sao sai: Maven chọn bản gần nhất trong cây; Gradle mới là bản cao nhất.
   - (c) Đúng: nearest definition, first declaration, `dependencyManagement` ghi đè; chẩn đoán bằng `dependency:tree -Dverbose`.

2. **Nhầm `-DskipTests` với `-Dmaven.test.skip=true`.**
   - (a) Sai: coi hai cờ là như nhau.
   - (b) Vì sao sai: `-DskipTests` vẫn compile test, chỉ không chạy; `-Dmaven.test.skip=true` bỏ cả compile test.
   - (c) Đúng: nêu khác biệt và nói khi nào dùng cờ nào.

3. **Áp dụng `spring-boot-maven-plugin` repackage cho module thư viện.**
   - (a) Sai: để plugin repackage chạy ở mọi module.
   - (b) Vì sao sai: jar repackaged để class trong `BOOT-INF/classes`, module khác dùng làm dependency không tìm thấy class.
   - (c) Đúng: chỉ repackage module ứng dụng.

4. **Khai báo version trực tiếp cho thư viện mà Boot đang quản lý.**
   - (a) Sai: ghi `<version>` riêng cho `jackson-databind`.
   - (b) Vì sao sai: các thư viện liên quan (Jackson core, annotations) vẫn theo phiên bản của Boot, dẫn tới lệch phiên bản giữa chúng.
   - (c) Đúng: ghi đè property phiên bản (`jackson-bom.version`) để cả bộ đổi theo.

5. **Dùng `:latest` trong Deployment.**
   - (a) Sai: `image: order-service:latest`.
   - (b) Vì sao sai: không biết đang chạy bản nào, rollback vô nghĩa, các node có thể kéo về các bản khác nhau.
   - (c) Đúng: tag bất biến (git SHA hoặc semantic version).

6. **ENTRYPOINT dạng shell form.**
   - (a) Sai: `ENTRYPOINT java -jar app.jar`.
   - (b) Vì sao sai: shell là PID 1, không chuyển SIGTERM cho java, nên không graceful shutdown.
   - (c) Đúng: exec form `ENTRYPOINT ["java", ...]`.

7. **Không đặt `MaxRAMPercentage`, hoặc đặt 100%.**
   - (a) Sai: để mặc định, hoặc cho heap bằng toàn bộ limit.
   - (b) Vì sao sai: mặc định heap chỉ 25% limit (lãng phí); đặt 100% thì off-heap đẩy tổng vượt limit và bị OOMKilled.
   - (c) Đúng: khoảng 60–75%, chừa chỗ cho metaspace, thread stack, direct buffer.

8. **Đưa DB vào liveness probe.**
   - (a) Sai: liveness kiểm tra kết nối DB "cho chắc".
   - (b) Vì sao sai: DB chập chờn làm mọi pod restart cùng lúc, sự cố nhỏ thành sập toàn bộ, mà restart không sửa được DB.
   - (c) Đúng: liveness chỉ phản ánh trạng thái nội bộ; dependency (nếu có) để ở readiness và cân nhắc kỹ.

9. **Không có `preStop`.**
   - (a) Sai: chỉ bật graceful shutdown là đủ.
   - (b) Vì sao sai: gỡ endpoint và gửi SIGTERM diễn ra song song, nên vẫn có request bị định tuyến tới pod đang tắt, gây lỗi 502 lẻ tẻ mỗi lần deploy.
   - (c) Đúng: `preStop: sleep 5–10s` cộng graceful shutdown, tổng nhỏ hơn `terminationGracePeriodSeconds`.

10. **HPA theo memory cho JVM.**
    - (a) Sai: scale theo memory utilization.
    - (b) Vì sao sai: JVM giữ heap ở mức cao và không trả bộ nhớ ngay, nên HPA không bao giờ scale xuống.
    - (c) Đúng: scale theo CPU hoặc metric tùy chỉnh (RPS, Kafka lag qua KEDA).

11. **Commit Secret base64 vào Git và nghĩ đã an toàn.**
    - (a) Sai: "Secret đã được mã hóa base64 rồi."
    - (b) Vì sao sai: base64 là encode, ai cũng decode được trong một lệnh.
    - (c) Đúng: Sealed Secrets, External Secrets Operator, Vault; bật encryption at rest cho etcd.

12. **Rebase nhánh đã chia sẻ rồi `push --force`.**
    - (a) Sai: rebase nhánh chung cho lịch sử đẹp rồi force push.
    - (b) Vì sao sai: viết lại lịch sử mà người khác đang dùng, có thể xóa mất commit của họ.
    - (c) Đúng: chỉ rebase nhánh cá nhân; nếu buộc phải thì dùng `--force-with-lease`; trên nhánh chung dùng `git revert`.

13. **Follow-up: "Container bị kill với exit code 137 nhưng không thấy OutOfMemoryError trong log?"**
    - (a) Sai: tìm memory leak trong heap.
    - (b) Vì sao sai: đây là OOMKilled do kernel, JVM không kịp ghi gì; nguyên nhân thường là tổng bộ nhớ tiến trình (kể cả off-heap) vượt limit.
    - (c) Đúng: kiểm tra `MaxRAMPercentage`, số thread, direct buffer, dùng NMT.

14. **Follow-up: "Vì sao pod mới nhận traffic nhưng các request đầu rất chậm?"**
    - (a) Sai: đổ lỗi cho mạng hay DB.
    - (b) Vì sao sai: nguyên nhân thường là JIT chưa warm-up, connection pool chưa khởi tạo đủ, cache còn lạnh.
    - (c) Đúng: warm-up trước khi báo ready (readiness phản ánh đúng trạng thái), khởi tạo sẵn pool, cân nhắc CDS.

---

## Bài tập thực hành

1. **Xung đột dependency**: tạo project có hai dependency kéo hai phiên bản Jackson khác nhau; dùng `mvn dependency:tree -Dverbose` để thấy bản bị loại; thêm Enforcer `dependencyConvergence` để build fail; sửa bằng `dependencyManagement`.
2. **Multi-module**: dựng `shop-parent` với `shop-common`, `order-service`; build bằng `-pl order-service -am`; kiểm chứng `spring-boot-maven-plugin` chỉ áp dụng cho module ứng dụng.
3. **Docker layered**: viết Dockerfile multi-stage như Phần 3.2; sửa một dòng code, build lại và quan sát layer nào bị build lại (`docker history`); so sánh kích thước image với bản ngây thơ và bản Buildpacks.
4. **JVM memory**: chạy container với `--memory=512m`, in `Runtime.getRuntime().maxMemory()` khi có và không có `-XX:MaxRAMPercentage=75`; viết endpoint cấp phát direct buffer liên tục để tái hiện OOMKilled (exit 137), khác với OutOfMemoryError trên heap.
5. **K8s local (kind/minikube)**: deploy Spring Boot với probe Actuator, graceful shutdown, `preStop`; chạy `hey` hoặc k6 liên tục trong khi `kubectl rollout restart` và đếm số lỗi; so sánh khi có và không có `preStop` và `server.shutdown=graceful`.
6. **CI pipeline**: GitHub Actions build + test + JaCoCo + Trivy scan; cố tình dùng base image cũ có CVE để thấy pipeline fail.

---

## Tài liệu tham khảo

- Apache Maven: https://maven.apache.org/guides/ (Introduction to the Build Lifecycle, Dependency Mechanism)
- Maven Enforcer Plugin: https://maven.apache.org/enforcer/
- Gradle User Manual: https://docs.gradle.org/
- Spring Boot Reference — Build Tool Plugins, Container Images, Efficient Container Images, Kubernetes probes, Graceful shutdown: https://docs.spring.io/spring-boot/
- Paketo Buildpacks: https://paketo.io/ ; Cloud Native Buildpacks: https://buildpacks.io/
- Jib: https://github.com/GoogleContainerTools/jib
- Docker documentation (multi-stage builds, best practices): https://docs.docker.com/
- Kubernetes documentation (Pods, Deployments, Probes, HPA): https://kubernetes.io/docs/
- The Twelve-Factor App: https://12factor.net/
- SonarQube docs: https://docs.sonarsource.com/
- Trivy: https://trivy.dev/
- Argo CD: https://argo-cd.readthedocs.io/
- Pro Git (sách miễn phí): https://git-scm.com/book
- Trunk Based Development: https://trunkbaseddevelopment.com/
- Conventional Commits: https://www.conventionalcommits.org/
- DORA research (Accelerate): https://dora.dev/
