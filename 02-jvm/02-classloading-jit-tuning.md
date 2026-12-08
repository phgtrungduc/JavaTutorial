# 02. Class Loading, JIT, JVM Tuning và Troubleshooting

> Mức độ ưu tiên: ⭐⭐ (Senior hay bị hỏi phần troubleshooting production) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Class loading — loading, linking, initialization](#phần-1-class-loading--loading-linking-initialization)
- [Phần 2: Các ClassLoader và parent delegation](#phần-2-các-classloader-và-parent-delegation)
- [Phần 3: Execution engine — interpreter và JIT](#phần-3-execution-engine--interpreter-và-jit)
- [Phần 4: Các tối ưu của JIT](#phần-4-các-tối-ưu-của-jit)
- [Phần 5: Khởi động nhanh: CDS, AOT, GraalVM Native Image, CRaC](#phần-5-khởi-động-nhanh-cds-aot-graalvm-native-image-crac)
- [Phần 6: JVM flags quan trọng](#phần-6-jvm-flags-quan-trọng)
- [Phần 7: JVM trong container](#phần-7-jvm-trong-container)
- [Phần 8: GC logging](#phần-8-gc-logging)
- [Phần 9: Công cụ troubleshoot](#phần-9-công-cụ-troubleshoot)
- [Phần 10: Phân tích thread dump](#phần-10-phân-tích-thread-dump)
- [Phần 11: Phân tích heap dump](#phần-11-phân-tích-heap-dump)
- [Phần 12: Quy trình xử lý sự cố production](#phần-12-quy-trình-xử-lý-sự-cố-production)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Kể được ba pha của class loading (Loading, Linking gồm Verification/Preparation/Resolution, Initialization) và mỗi pha làm gì.
- [ ] Giải thích được vì sao static field có giá trị mặc định ở Preparation rồi mới có giá trị thật ở Initialization (`<clinit>`).
- [ ] Liệt kê được các trường hợp kích hoạt class initialization (active use) và các trường hợp không kích hoạt (passive use).
- [ ] Giải thích được vì sao class initialization là thread-safe, và dùng điều đó cho holder idiom singleton; biết khi nào init vòng tròn gây deadlock.
- [ ] Phân biệt được Bootstrap, Platform (Java 9+, trước là Extension), Application classloader, và khi nào cần custom classloader.
- [ ] Giải thích được parent delegation model: vì sao có nó, và những trường hợp nó bị phá vỡ (Tomcat, SPI/TCCL, OSGi, hot reload).
- [ ] Giải thích được vì sao danh tính class là "tên đầy đủ + classloader", dẫn tới lỗi `ClassCastException: X cannot be cast to X`.
- [ ] So sánh được interpreter và JIT; C1 và C2; mô tả tiered compilation 5 level, code cache và deoptimization.
- [ ] Giải thích được các tối ưu chính của JIT: inlining, escape analysis, loop unrolling, dead code elimination, devirtualization, intrinsics.
- [ ] Giải thích được hiện tượng warm-up và vì sao benchmark Java phải dùng JMH.
- [ ] So sánh được CDS/AppCDS, GraalVM Native Image, CRaC như các cách giảm thời gian khởi động.
- [ ] Biết ý nghĩa và cách dùng các flag quan trọng: `-Xms/-Xmx/-Xss`, `-XX:MaxRAMPercentage`, `-XX:+HeapDumpOnOutOfMemoryError`, `-XX:+ExitOnOutOfMemoryError`, các flag GC, `-XX:+PrintFlagsFinal`.
- [ ] Giải thích được JVM nhận biết container thế nào, CPU limit ảnh hưởng gì, và khi nào dùng `ActiveProcessorCount`.
- [ ] Bật và đọc được GC log bằng unified logging `-Xlog:gc*` (Java 9+) thay cho `-XX:+PrintGCDetails`.
- [ ] Biết dùng các công cụ `jps`, `jcmd`, `jstack`, `jmap`, `jstat`, `jinfo`, JFR + JMC, VisualVM, async-profiler, Eclipse MAT, Arthas cho từng loại vấn đề.
- [ ] Đọc được thread dump: hiểu trạng thái thread, phát hiện deadlock, lock contention, tìm thread ăn CPU.
- [ ] Trình bày được quy trình xử lý các sự cố: CPU 100%, memory leak, latency spike, thread pool hoặc connection pool cạn kiệt.

---

## Phần 1: Class loading — loading, linking, initialization

### 1.1. Bài toán: JVM không nạp hết class ngay khi khởi động

Một ứng dụng Spring Boot có thể có hàng chục nghìn class (của bạn và của thư viện). Nếu JVM đọc và chuẩn bị tất cả ngay khi khởi động, việc khởi động sẽ rất chậm và tốn bộ nhớ cho cả những class không bao giờ dùng tới. Vì vậy JVM nạp class **lười (lazily)**: chỉ khi code thực sự cần một class lần đầu, JVM mới tìm, đọc, kiểm tra và khởi tạo nó.

Hiểu quá trình này giúp bạn trả lời những câu như: "static block chạy khi nào?", "vì sao `NoSuchMethodError` dù compile thành công?", "vì sao holder idiom singleton thread-safe mà không cần `synchronized`?".

Toàn bộ vòng đời của một class:

```
            ┌──────────────────────── LINKING ────────────────────────┐
LOADING ──► │ VERIFICATION ──► PREPARATION ──► RESOLUTION (có thể lười)│ ──► INITIALIZATION ──► USING ──► UNLOADING
            └─────────────────────────────────────────────────────────┘
```

Đọc sơ đồ: đầu tiên class được **nạp** (Loading), sau đó được **liên kết** (Linking, gồm ba bước con), rồi được **khởi tạo** (Initialization), sau đó được dùng, và cuối cùng có thể bị **gỡ** (Unloading) khi classloader của nó chết. Các mục dưới đi qua từng bước.

### 1.2. Loading: tìm và đọc class

1. JVM tìm file nhị phân của class theo **tên đầy đủ** (fully qualified name, ví dụ `com.app.order.OrderService`). Nguồn có thể là classpath, module path, file jar, thậm chí từ mạng hoặc sinh ra động lúc chạy.
2. Đọc chuỗi byte và chuyển thành cấu trúc dữ liệu nội bộ trong **Method Area (Metaspace)**.
3. Tạo một object `java.lang.Class` trên heap đại diện cho class đó. Đây là object bạn lấy được qua `OrderService.class`.

Muốn xem class nào được nạp lúc nào, chạy với `-Xlog:class+load` (Java 9+; trước đó dùng `-verbose:class`). Bạn sẽ thấy mỗi dòng ghi tên class và nơi nó được nạp từ (jar nào), rất hữu ích khi điều tra xung đột thư viện.

### 1.3. Linking: kiểm tra, cấp chỗ, nối tham chiếu

**Bước 1: Verification (kiểm tra).** JVM đảm bảo bytecode hợp lệ và an toàn trước khi chạy: đúng định dạng class file (bắt đầu bằng "magic number" `0xCAFEBABE`), kiểu dữ liệu trên operand stack đúng, không có lệnh nhảy ra ngoài method, không truy cập trái quyền... Đây là lý do bạn không thể sửa tay file `.class` để làm JVM chạy code nguy hiểm. Từ Java 6/7, verifier dùng thông tin **StackMapTable** do compiler sinh sẵn để kiểm tra nhanh hơn. Lỗi ở bước này là `VerifyError`. (Các cờ tắt verify `-Xverify:none`/`-noverify` đã bị deprecate từ Java 13.)

**Bước 2: Preparation (chuẩn bị).** JVM cấp phát bộ nhớ cho các **static field** và gán cho chúng **giá trị mặc định** (0, `null`, `false`). Lưu ý: ở bước này **chưa chạy bất kỳ code khởi tạo nào** của bạn. Nếu bạn viết `static int maxRetry = 3;`, sau Preparation thì `maxRetry` vẫn là 0; số 3 chỉ được gán ở bước Initialization.

Ngoại lệ: static final là **compile-time constant** (hằng số biết được lúc compile), ví dụ `static final int MAX = 100;` hoặc `static final String NAME = "x";`. Compiler ghi sẵn giá trị vào thuộc tính `ConstantValue` của field, nên JVM gán luôn giá trị thật ở Preparation.

**Bước 3: Resolution (phân giải).** Trong file `.class`, mọi tham chiếu tới class, method, field khác đều được ghi dưới dạng **symbolic reference** (tham chiếu tượng trưng), tức là chuỗi tên như `"com/app/Inventory.reserve(I)V"`. Resolution thay các chuỗi đó bằng **direct reference** (tham chiếu trực tiếp: con trỏ hoặc offset trong bộ nhớ). HotSpot làm việc này **lười**: chỉ khi một lệnh bytecode dùng tới tham chiếu đó lần đầu.

Lỗi ở bước này rất hay gặp trong thực tế: `NoSuchMethodError`, `NoSuchFieldError`, `IllegalAccessError`, `NoClassDefFoundError`. Nguyên nhân điển hình là **xung đột phiên bản dependency**: bạn compile với thư viện version A (có method `foo()`), nhưng lúc chạy classpath lại có version B (không có `foo()`). Code compile thành công, chạy vẫn bình thường cho tới khi tới đúng dòng gọi `foo()` lần đầu, lúc đó Resolution thất bại.

### 1.4. Initialization: chạy code khởi tạo static

Ở bước này JVM chạy method `<clinit>` ("class init") do compiler tự sinh. `<clinit>` gồm tất cả phép gán static field và các khối `static {}`, **theo đúng thứ tự xuất hiện trong source**. Superclass luôn được initialize trước subclass. (Với interface thì khác: initialize một class không bắt buộc initialize các superinterface của nó, trừ trường hợp interface có default method.)

**Khi nào class được initialize?** JVM spec (§5.5) quy định chính xác: chỉ khi có **"active use"** (sử dụng chủ động):
1. Tạo instance bằng `new`.
2. Gọi static method.
3. Đọc hoặc ghi static field (trừ compile-time constant).
4. Dùng reflection: `Class.forName("X")` mặc định sẽ initialize; còn `Class.forName(name, false, loader)` chỉ nạp mà không initialize.
5. Initialize một subclass, khi đó superclass được initialize trước.
6. Class chứa method `main` khi JVM khởi động.
7. Lần đầu gọi một `MethodHandle` trỏ tới static member của class.

**Ví dụ các trường hợp KHÔNG kích hoạt initialization** (passive use):

```java
class Parent {
    static { System.out.println("Parent init"); }
    static int value = 10;
    static final String CONST = "constant"; // compile-time constant
}
class Child extends Parent {
    static { System.out.println("Child init"); }
}

public class InitDemo {
    public static void main(String[] args) {
        System.out.println(Child.value);   // (1)
        System.out.println(Parent.CONST);  // (2)
        Parent[] arr = new Parent[10];     // (3)
        Class<?> c = Parent.class;         // (4)
    }
}
```

Kết quả chạy:

```
Parent init
10
constant
```

Giải thích từng dòng:
1. `Child.value`: `value` được khai báo ở `Parent`, nên dù bạn viết qua `Child`, JVM chỉ initialize class **khai báo** field, tức `Parent`. In "Parent init" rồi 10. Dòng "Child init" **không bao giờ xuất hiện**.
2. `Parent.CONST`: là compile-time constant, nên compiler đã chép thẳng chuỗi `"constant"` vào bytecode của `InitDemo` lúc compile. Lúc chạy không có tham chiếu nào tới `Parent` cả.
3. `new Parent[10]`: chỉ tạo một class mảng đặc biệt (`[LParent;`), không tạo object `Parent` nào, nên không initialize `Parent`.
4. `Parent.class`: lấy class literal không phải active use.

**Thread-safety của initialization.** JVM đảm bảo `<clinit>` của mỗi class chỉ chạy **đúng một lần**, kể cả khi nhiều thread cùng chạm vào class lúc đó: một thread chạy, các thread khác chờ trên lock khởi tạo của class. Đây là nền tảng của **holder idiom** (initialization-on-demand holder) cho lazy singleton:

```java
public final class Registry {
    private Registry() {}
    private static final class Holder {
        static final Registry INSTANCE = new Registry(); // chỉ chạy khi Holder được truy cập lần đầu
    }
    public static Registry getInstance() { return Holder.INSTANCE; } // lazy + thread-safe, không cần synchronized
}
```

Cách hoạt động: nạp class `Registry` không làm `Holder` bị initialize. Chỉ khi `getInstance()` được gọi lần đầu và truy cập `Holder.INSTANCE`, JVM mới initialize `Holder`, tạo đúng một `Registry`. Sự an toàn đa luồng do chính JVM đảm bảo, không cần `synchronized` hay `volatile`.

**Các bẫy với static initializer:**
- Nếu static initializer ném exception, JVM ném `ExceptionInInitializerError` và **đánh dấu class là hỏng vĩnh viễn**. Mọi lần dùng class sau đó đều ném `NoClassDefFoundError: Could not initialize class X`. Khi gặp lỗi này trong log, đừng đi tìm jar bị thiếu; hãy kéo lên tìm `ExceptionInInitializerError` đầu tiên, đó mới là nguyên nhân thật.
- **Deadlock khi khởi tạo class vòng tròn** giữa hai thread: thread 1 đang initialize A, và static init của A cần B; cùng lúc thread 2 đang initialize B, và B cần A. Cả hai chờ nhau mãi. Điều đáng sợ là thread dump thường cho thấy thread kẹt trong `<clinit>` (trạng thái có thể là `RUNNABLE` hoặc `WAITING` tùy phiên bản JDK) mà **không** được báo là deadlock. Cách phòng: tránh static init phức tạp phụ thuộc lẫn nhau.
- Static init chạy lâu (gọi mạng, đọc file lớn) làm chậm lần đầu dùng class và khiến code khó test.

### 1.5. Unloading

Class chỉ được gỡ khỏi bộ nhớ khi classloader đã nạp nó không còn reachable (xem file 01, phần classloader leak). Class do Bootstrap, Platform, Application classloader nạp thì trong thực tế không bao giờ bị gỡ.

> 💡 **Liên hệ .NET**: static constructor (`.cctor`) trong C# tương đương `<clinit>`. Khác biệt: nếu type không có static constructor tường minh, C# đánh dấu `beforefieldinit`, cho phép runtime chạy static init **sớm hơn** lần dùng đầu; còn Java đặc tả chính xác thời điểm. Khi static init lỗi, .NET ném `TypeInitializationException` lặp lại mỗi lần truy cập; Java ném `ExceptionInInitializerError` lần đầu, các lần sau là `NoClassDefFoundError`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Class loading có ba pha: Loading tìm và đọc bytecode, tạo object `Class`; Linking gồm Verification kiểm tra bytecode, Preparation cấp chỗ cho static field với giá trị mặc định, Resolution thay symbolic reference bằng direct reference một cách lười; và Initialization chạy `<clinit>` gồm static block và phép gán static theo thứ tự source. Class chỉ được initialize khi có active use như `new`, gọi static method, đọc static field không phải hằng. JVM đảm bảo `<clinit>` chạy đúng một lần và thread-safe, nên holder idiom là cách làm lazy singleton không cần lock. `NoSuchMethodError` thường đến từ Resolution khi phiên bản dependency lúc chạy khác lúc compile."*

---

## Phần 2: Các ClassLoader và parent delegation

### 2.1. Các classloader có sẵn

**Classloader** là object chịu trách nhiệm nạp class (bước Loading ở Phần 1). JVM có sẵn ba classloader xếp tầng, mỗi cái phụ trách một nhóm class:

- **Bootstrap classloader** được viết bằng C++ bên trong JVM, không phải một object Java. Vì vậy với class do nó nạp, `getClassLoader()` trả về `null`. Nó nạp các class lõi như `java.lang.*`, `java.util.*`. Ở Java 8 chúng nằm trong `rt.jar`; từ Java 9 là các module như `java.base`, đóng gói trong file `lib/modules`.
- **Platform classloader** (Java 9+) thay cho **Extension classloader** của Java 8. Extension classloader nạp jar trong thư mục `jre/lib/ext`; cơ chế "ext" này đã bị gỡ ở Java 9. Platform classloader nạp các module platform như `java.sql`, `java.xml.crypto`.
- **Application classloader** (còn gọi System classloader, lấy qua `ClassLoader.getSystemClassLoader()`) nạp class trên classpath (`-cp`) hoặc module path của ứng dụng, tức là code của bạn và thư viện.
- Ngoài ra còn các **custom classloader** (kế thừa `ClassLoader` hoặc `URLClassLoader`): Tomcat dùng cho từng webapp, hệ thống plugin, hot reload, và Spring Boot dùng `LaunchedClassLoader` để đọc fat jar.

| ClassLoader | Java 8 | Java 9+ | Nạp gì |
|---|---|---|---|
| **Bootstrap** | Viết bằng C++, `getClassLoader()` trả `null` | Như cũ | Class lõi: `java.lang.*`, `java.util.*`... (Java 8: `rt.jar`; Java 9+: module `java.base`... trong `lib/modules`) |
| **Extension** → **Platform** | `ExtClassLoader` nạp `jre/lib/ext` | `PlatformClassLoader` (cơ chế ext bị gỡ) | Module platform như `java.sql`, `java.xml.crypto` |
| **Application / System** | `AppClassLoader` | `AppClassLoader` | Classpath / module path của ứng dụng |
| **Custom** | Kế thừa `ClassLoader` / `URLClassLoader` | Như cũ | Webapp của Tomcat, plugin, hot reload, `LaunchedClassLoader` của Spring Boot fat jar |

```java
System.out.println(String.class.getClassLoader());              // null (bootstrap)
System.out.println(java.sql.Connection.class.getClassLoader()); // ...PlatformClassLoader@... (Java 9+)
System.out.println(MyApp.class.getClassLoader());               // ...AppClassLoader@... (hoặc LaunchedClassLoader trong Spring Boot fat jar)
```

### 2.2. Parent delegation model

**Bài toán**: giả sử trong classpath của bạn có một thư viện "độc" chứa class tên `java.lang.String` do kẻ xấu viết. Nếu Application classloader nạp class đó, toàn bộ ứng dụng sẽ dùng `String` giả. Làm sao ngăn chặn?

**Ý tưởng**: khi được yêu cầu nạp một class, classloader **hỏi classloader cha (parent) trước**; chỉ khi cha không tìm thấy, nó mới tự tìm. Vì Bootstrap luôn ở trên cùng và luôn tìm thấy `java.lang.String` thật, class giả không bao giờ có cơ hội được nạp.

```
          loadClass("com.app.Foo")
 App ClassLoader ──ủy quyền──► Platform ──ủy quyền──► Bootstrap
       ▲                           │                     │
       │                       không thấy             không thấy
       └──────── tự tìm trong classpath ◄─────────────────┘
```

Đi từng bước với `loadClass("com.app.Foo")`:
1. Application classloader nhận yêu cầu. Nó kiểm tra mình đã nạp class này chưa. Chưa.
2. Nó ủy quyền cho cha là Platform classloader. Platform lại ủy quyền cho Bootstrap.
3. Bootstrap tìm trong các module lõi, không có `com.app.Foo`, trả về "không thấy".
4. Platform tự tìm trong module platform, cũng không thấy.
5. Quay về Application classloader, nó tự tìm trong classpath, thấy `com/app/Foo.class` và nạp.

Mã nguồn đơn giản hóa của `ClassLoader.loadClass` thể hiện đúng các bước trên:

```java
protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
    synchronized (getClassLoadingLock(name)) {
        Class<?> c = findLoadedClass(name);           // 1. đã nạp chưa?
        if (c == null) {
            try {
                if (parent != null) c = parent.loadClass(name, false); // 2. hỏi cha
                else c = findBootstrapClassOrNull(name);
            } catch (ClassNotFoundException ignored) { }
            if (c == null) c = findClass(name);        // 3. tự tìm — custom loader override findClass
        }
        if (resolve) resolveClass(c);
        return c;
    }
}
```

**Lợi ích của parent delegation:**
1. **Bảo mật**: không ai thay được class lõi như `java.lang.String` bằng class giả trong classpath, vì Bootstrap luôn thắng. Thêm một lớp bảo vệ: JVM cấm mọi classloader không phải bootstrap/platform định nghĩa class trong package `java.*` (ném `SecurityException: Prohibited package name`).
2. **Tránh nạp trùng**: mỗi class lõi chỉ có đúng một bản trong JVM.
3. **Nhất quán kiểu**: mọi nơi trong ứng dụng thấy cùng một `String`, cùng một `List`.

> 💡 **Hình dung đời thường**: parent delegation giống quy trình xin cấp giấy tờ trong công ty. Nhân viên (Application loader) nhận yêu cầu thì chuyển lên trưởng phòng (Platform), trưởng phòng chuyển lên giám đốc (Bootstrap). Giám đốc có bản chính thức thì dùng bản đó; giám đốc không có, trưởng phòng không có, thì nhân viên mới tự làm. Không ai ở dưới tự ý "làm giả" được giấy tờ mà cấp trên đã có.

### 2.3. Danh tính class: tên đầy đủ cộng classloader

Một điều rất bất ngờ với nhiều người: trong JVM, một class được xác định bởi **cặp (tên đầy đủ, classloader đã định nghĩa nó)**, không chỉ bởi tên. Cùng một file `.class` được nạp bởi hai classloader khác nhau sẽ tạo ra **hai kiểu khác nhau**, và object của kiểu này không thể ép sang kiểu kia. Kết quả là lỗi trông rất vô lý:

```
java.lang.ClassCastException: class com.app.User cannot be cast to class com.app.User
  (com.app.User is in unnamed module of loader 'app';
   com.app.User is in unnamed module of loader org.springframework.boot.devtools.restart.classloader.RestartClassLoader @1a2b3c)
```

Đọc kỹ message: hai `com.app.User` đến từ hai loader khác nhau, một là `'app'` (Application classloader), một là `RestartClassLoader`.

Lỗi này hay gặp nhất với **Spring Boot DevTools**. DevTools dùng hai classloader: `RestartClassLoader` cho code của bạn (để nạp lại nhanh khi bạn sửa code), và base classloader cho thư viện. Nếu một thư viện ở base loader giữ (cache) object `User` được tạo trước lần restart, hoặc tự deserialize ra `User` bằng loader của nó, thì `User` đó thuộc kiểu khác với `User` trong code của bạn. Lỗi tương tự cũng gặp trong app server có nhiều webapp chia sẻ thư viện.

### 2.4. Phá vỡ parent delegation: khi nào và vì sao

Parent delegation là mặc định, nhưng có nhiều tình huống chính đáng cần làm khác:

1. **Tomcat / servlet container**: `WebappClassLoader` **tìm trong webapp trước** (`WEB-INF/classes`, `WEB-INF/lib`), sau đó mới hỏi cha (trừ class lõi Java và Servlet API, luôn lấy từ cha). Nhờ vậy mỗi webapp có thể dùng phiên bản thư viện riêng mà không ảnh hưởng nhau. Webapp A dùng Jackson 2.12, webapp B dùng Jackson 2.17, cùng chạy trên một Tomcat.
2. **SPI và Thread Context ClassLoader (TCCL)**: **SPI** (Service Provider Interface) là mô hình trong đó interface nằm trong JDK, còn implementation do bên thứ ba cung cấp. Ví dụ interface `java.sql.Driver` nằm trong module platform, nhưng driver PostgreSQL nằm trong classpath ứng dụng. Code JDK (ở loader cha) cần nạp class driver (ở loader con), nhưng với parent delegation thì cha không "nhìn xuống" được con. Giải pháp: mỗi thread có một **context classloader** (lấy qua `Thread.currentThread().getContextClassLoader()`, thường là Application classloader), và code JDK dùng nó để nạp implementation. `ServiceLoader.load(Driver.class)` dùng chính TCCL.
3. **OSGi**: mô hình dạng mạng lưới, mỗi bundle có một classloader riêng, khai báo package nào được import và export.
4. **Hot reload / hot swap**: tạo một classloader mới để nạp lại các class đã thay đổi (Spring DevTools; JRebel làm ở mức khác bằng biến đổi bytecode).
5. **Spring Boot fat jar**: JDK mặc định không đọc được jar nằm trong jar. `LaunchedClassLoader` của Spring Boot đọc các jar lồng trong `BOOT-INF/lib/`.
6. **Java agent / bytecode instrumentation**: API `java.lang.instrument` cho phép biến đổi bytecode của class ngay khi nạp. Các APM agent như OpenTelemetry, Datadog dùng cách này để chèn code đo đạc mà bạn không phải sửa code.

### 2.5. Viết custom classloader

```java
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class DirectoryClassLoader extends ClassLoader {
    private final Path root;

    public DirectoryClassLoader(Path root, ClassLoader parent) {
        super(parent);         // vẫn giữ parent delegation
        this.root = root;
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        Path file = root.resolve(name.replace('.', '/') + ".class");
        try {
            byte[] bytes = Files.readAllBytes(file);
            return defineClass(name, bytes, 0, bytes.length); // biến byte[] thành Class
        } catch (IOException e) {
            throw new ClassNotFoundException(name, e);
        }
    }
}
```

Điểm quan trọng: ta **override `findClass`** chứ không override `loadClass`. Như đoạn code `loadClass` ở mục 2.2 cho thấy, `findClass` chỉ được gọi ở bước 3, sau khi cha đã không tìm thấy. Vì vậy override `findClass` là giữ nguyên parent delegation. Override `loadClass` thì bạn tự quyết định thứ tự, tức là phá delegation; chỉ làm vậy khi thực sự cần (như Tomcat).

Nếu tạo hai instance `DirectoryClassLoader` trỏ cùng thư mục và nạp cùng một class (mà class đó không có trên classpath của cha), bạn sẽ được hai object `Class` khác nhau: `a.getClass() != b.getClass()`, và ép kiểu giữa chúng gây `ClassCastException` như mục 2.3.

### 2.6. Module system (JPMS) ảnh hưởng gì?

- Từ Java 9, các class lõi được tổ chức thành **module** (JPMS, Java Platform Module System). Package nào không được module khai báo `exports` thì code bên ngoài không truy cập được, **kể cả bằng reflection**. Cơ chế này gọi là **strong encapsulation**, được áp dụng mặc định từ Java 16/17.
- Lỗi hay gặp khi nâng cấp từ Java 8: `InaccessibleObjectException: Unable to make field private final ... accessible: module java.base does not "opens java.lang" to unnamed module`. Nguyên nhân là thư viện cũ dùng reflection để truy cập field private của JDK. Cách sửa: nâng cấp thư viện, hoặc tạm thời thêm `--add-opens java.base/java.lang=ALL-UNNAMED`.
- Phần lớn ứng dụng Spring Boot vẫn chạy trên classpath (gọi là **unnamed module**), không khai báo `module-info.java`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Có ba classloader có sẵn: Bootstrap viết bằng native nạp class lõi, Platform thay Extension từ Java 9, và Application nạp classpath. Theo parent delegation, loader luôn hỏi cha trước rồi mới tự tìm, để không ai thay được class lõi và mỗi class lõi chỉ có một bản. Danh tính class là tên cộng classloader, nên cùng một class nạp bởi hai loader là hai kiểu khác nhau, gây lỗi 'User cannot be cast to User' hay gặp với DevTools. Delegation bị phá có chủ đích ở Tomcat để cô lập webapp, ở SPI qua thread context classloader như JDBC driver, ở OSGi và hot reload. Viết custom loader thì override `findClass` để giữ delegation."*

---

## Phần 3: Execution engine — interpreter và JIT

### 3.1. Bài toán: chạy bytecode sao cho vừa khởi động nhanh vừa chạy nhanh

Bytecode không chạy trực tiếp trên CPU. Có hai cách để thực thi nó:

- **Interpreter** (bộ thông dịch) đọc từng lệnh bytecode và thực hiện nó. Ưu điểm: bắt đầu chạy ngay, không tốn thời gian chuẩn bị. Nhược điểm: chậm, vì mỗi lệnh đều phải qua một bước "dịch".
- **JIT (Just-In-Time) compiler** biên dịch những method "nóng" (hot, tức là được gọi rất nhiều lần) thành mã máy native và lưu vào **code cache**. Lần gọi sau chạy thẳng mã máy, nhanh ngang C. Nhược điểm: tốn thời gian và CPU để biên dịch lúc đầu.

HotSpot kết hợp cả hai. Nhưng điểm hay nhất là JIT không chỉ biên dịch, mà còn tối ưu dựa trên **profile thực tế** của chương trình đang chạy, điều mà compiler AOT (biên dịch trước, như của C/C++) khó làm được.

### 3.2. Tối ưu theo profile và "đặt cược"

Cơ chế **profile-guided optimization** của HotSpot diễn ra như sau:

1. Khi method còn chạy bằng interpreter (hoặc C1 có profiling), JVM thu thập thông tin: method được gọi bao nhiêu lần, vòng lặp chạy bao nhiêu vòng, tại mỗi lời gọi `shape.area()` thì `shape` thực tế là những class nào, nhánh `if` nào hay chạy.
2. Khi method đủ nóng, JIT dùng profile để **tối ưu theo giả định** (speculative optimization). Ví dụ: "ở lời gọi này, `shape` luôn là `Circle`, vậy inline luôn `Circle.area()`"; "nhánh `else` này chưa bao giờ chạy, bỏ nó đi".
3. JIT chèn một "bẫy" nhỏ (gọi là **uncommon trap**) ở chỗ giả định có thể sai. Nếu một ngày `shape` là `Square`, bẫy bật lên và JVM **deoptimize**: bỏ mã đã biên dịch, quay về interpreter, rồi có thể biên dịch lại với profile mới (xem 3.6).

> 💡 **Hình dung đời thường**: JIT giống một nhân viên giao hàng mới. Mấy ngày đầu anh ta đi theo bản đồ từng ngã rẽ (interpreter). Sau một thời gian, anh ta nhận ra 95% đơn đi cùng một khu, nên học thuộc đường tắt và đi rất nhanh (mã đã JIT). Nhưng anh ta vẫn để ý biển báo; nếu một hôm đường tắt bị chặn (giả định sai), anh ta quay lại dùng bản đồ (deoptimize) rồi học đường mới.

### 3.3. C1 và C2

HotSpot có hai JIT compiler với mục tiêu khác nhau:

- **C1** (Client compiler) biên dịch **nhanh**, tối ưu ở mức cơ bản (inlining đơn giản, bỏ bớt kiểm tra). Mục tiêu là sớm có mã máy để ứng dụng nhanh lên trong lúc khởi động.
- **C2** (Server compiler) biên dịch **chậm** nhưng tối ưu **tích cực**: escape analysis, inlining sâu, tối ưu vòng lặp, vector hóa. Mục tiêu là hiệu năng đỉnh trong thời gian dài.

| | C1 (Client compiler) | C2 (Server compiler) |
|---|---|---|
| Tốc độ biên dịch | Nhanh | Chậm |
| Mức tối ưu | Cơ bản: inlining đơn giản, bỏ bớt kiểm tra | Tích cực: escape analysis, inlining sâu, tối ưu vòng lặp, vector hóa |
| Mục tiêu | Khởi động nhanh | Hiệu năng đỉnh lâu dài |

Ngoài ra còn **Graal JIT**, một compiler viết bằng Java có thể thay thế C2. Nó là JIT mặc định trong Oracle GraalVM. Bản experimental của Graal JIT trong OpenJDK đã bị gỡ ở Java 17.

### 3.4. Tiered compilation (mặc định từ Java 8)

**Tiered compilation** (biên dịch phân tầng) kết hợp interpreter, C1 và C2 thành 5 level:

| Level | Thực thi bởi | Profiling |
|---|---|---|
| 0 | Interpreter | Đầy đủ |
| 1 | C1 | Không (method đơn giản, không cần profile) |
| 2 | C1 | Giới hạn (chỉ đếm số lần gọi, số vòng lặp) |
| 3 | C1 | Đầy đủ |
| 4 | C2 | Không (dùng profile đã thu thập) |

Đường đi phổ biến nhất của một method nóng là **0 → 3 → 4**:
1. Ban đầu chạy bằng interpreter (level 0).
2. Khi được gọi đủ nhiều, C1 biên dịch nó kèm profiling đầy đủ (level 3). Ứng dụng đã nhanh hơn nhiều, và profile tiếp tục được thu thập.
3. Khi đủ nóng hơn nữa, C2 biên dịch lại với tối ưu tích cực dựa trên profile (level 4).

Ngưỡng chuyển level phụ thuộc số lần gọi và số vòng lặp (back-edge). Ví dụ giá trị tham khảo là `Tier3InvocationThreshold=200`, `Tier4InvocationThreshold=5000`. Đây là giá trị nội bộ, có thể thay đổi theo phiên bản và theo tải biên dịch; không nên tinh chỉnh chúng.

Xem method nào được biên dịch ở level nào bằng `-XX:+PrintCompilation`. Muốn phân tích chi tiết hơn, dùng JITWatch hoặc event JFR `jdk.Compilation`.

### 3.5. OSR (On-Stack Replacement)

**Bài toán**: method `main` chỉ được gọi **một lần**, nhưng bên trong có vòng lặp chạy một tỉ lần. Đếm theo số lần gọi thì nó không bao giờ "nóng", và lần gọi duy nhất đó đang chạy dở bằng interpreter. Biên dịch xong thì cũng không có lần gọi sau nào để dùng.

**Giải pháp**: **OSR (On-Stack Replacement)**, "thay thế ngay trên stack". JIT biên dịch method dựa trên số vòng lặp, rồi **thay frame đang chạy giữa vòng lặp** bằng phiên bản đã biên dịch, và vòng lặp tiếp tục chạy bằng mã máy. Trong output của `-XX:+PrintCompilation`, các lần biên dịch OSR có ký hiệu `%`.

### 3.6. Deoptimization

Như đã nói ở 3.2, tối ưu của C2 dựa trên giả định. Khi giả định sai, JVM phải **deoptimize**. Các tình huống điển hình:
- C2 đã inline vì thấy interface chỉ có một implementation duy nhất, sau đó một class mới được nạp implement interface đó.
- Một nhánh "chưa bao giờ chạy" bỗng nhiên chạy.
- Kiểu thực tế tại một call site thay đổi.

Khi đó JVM bỏ mã đã biên dịch, chuyển frame về interpreter, và sau đó có thể biên dịch lại. Trong `PrintCompilation` bạn thấy dòng "made not entrant" (mã cũ không được dùng nữa). Deoptimization thỉnh thoảng là bình thường. Nhưng deopt liên tục ("deopt storm") làm hiệu năng giảm và CPU tăng, vì JVM liên tục biên dịch rồi bỏ.

### 3.7. Code cache

Mã máy do JIT sinh ra được lưu trong **code cache** (`-XX:ReservedCodeCacheSize`, mặc định 240MB khi bật tiered). Từ Java 9, code cache chia thành 3 vùng (segment): non-method (code nội bộ của JVM), profiled (mã C1 có profiling), non-profiled (mã C2).

Khi code cache đầy, JVM in cảnh báo `CodeCache is full. Compiler has been disabled.` và **JIT ngừng biên dịch**. Code mới (hoặc code bị deoptimize) phải chạy bằng interpreter, nên ứng dụng chậm dần một cách khó hiểu. Thường gặp ở ứng dụng rất lớn hoặc sinh nhiều class động. Theo dõi bằng `jcmd <pid> Compiler.codecache`.

### 3.8. Warm-up và hệ quả thực tế

Vì JIT cần thời gian thu thập profile và biên dịch, **ứng dụng Java chạy chậm hơn ngay sau khi khởi động**: các request đầu tiên có latency cao. Hiện tượng này gọi là **warm-up** (khởi động nóng máy).

Với Kubernetes, điều này có hậu quả thật: pod mới vừa báo sẵn sàng đã nhận ngay 1/N lượng traffic, xử lý chậm, gây timeout, và timeout có thể lan dây chuyền sang service gọi nó.

Các cách giảm thiểu:
- **Warm-up chủ động**: gửi request giả tới các endpoint chính trước khi readiness probe báo sẵn sàng.
- **CDS/AppCDS, CRaC, GraalVM Native Image** (Phần 5).
- **Slow start** ở load balancer: tăng dần lượng traffic cho instance mới.

**Hệ quả với benchmark**: đo hiệu năng bằng `System.currentTimeMillis()` (hoặc `nanoTime()`) quanh một vòng lặp là **sai**. Các yếu tố làm sai lệch: lần đầu chạy bằng interpreter (chưa warm-up), OSR thay code giữa chừng, dead code elimination (nếu kết quả không được dùng, JIT xóa luôn code bạn muốn đo), GC chen vào giữa. Hãy dùng **JMH** (Java Microbenchmark Harness): nó có các vòng warm-up, chạy trong JVM riêng (fork), và có `Blackhole` để "tiêu thụ" kết quả, ngăn JIT xóa code.

```java
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1)       // 5 vòng warm-up, mỗi vòng 1 giây, không tính kết quả
@Measurement(iterations = 5, time = 1)  // 5 vòng đo thật
@Fork(2)                                // chạy trong 2 JVM riêng biệt để tránh nhiễu profile
@State(Scope.Benchmark)
public class ConcatBenchmark {
    @Param({"10", "1000"})
    int n;

    @Benchmark
    public void stringBuilder(Blackhole bh) {
        var sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(i);
        bh.consume(sb.toString()); // tránh JIT loại bỏ code vì kết quả không được dùng
    }
}
```

JMH in ra thời gian trung bình mỗi lần gọi (ns/op) cho từng giá trị `n`, kèm sai số. Nếu bạn bỏ `bh.consume(...)`, rất có thể kết quả sẽ gần 0 ns, vì JIT nhận ra chuỗi không được dùng và xóa cả vòng lặp.

> 💡 **Liên hệ .NET**: .NET cũng có tiered compilation (Tier0 là JIT nhanh, Tier1 là JIT tối ưu), OSR (từ .NET 7) và Dynamic PGO (mặc định từ .NET 8). Khác biệt chính: .NET không có interpreter (trừ một số nền tảng đặc biệt), Tier0 đã là mã máy. JMH bên Java tương đương BenchmarkDotNet bên .NET.

**Khi phỏng vấn, trả lời gọn như sau:** *"HotSpot bắt đầu bằng interpreter để khởi động nhanh và thu thập profile, rồi dùng JIT biên dịch method nóng thành mã máy. Có hai compiler: C1 biên dịch nhanh, tối ưu cơ bản; C2 chậm nhưng tối ưu sâu dựa trên profile. Tiered compilation có 5 level, method nóng thường đi 0, 3, 4. C2 tối ưu theo giả định, nếu sai thì deoptimize về interpreter. OSR cho phép thay code giữa một vòng lặp dài. Hệ quả là ứng dụng Java cần warm-up, nên trên Kubernetes tôi chỉ cho readiness sau khi warm-up, và benchmark thì phải dùng JMH."*

---

## Phần 4: Các tối ưu của JIT

Phần này giải thích những tối ưu quan trọng nhất mà JIT (chủ yếu là C2) thực hiện. Bạn không cần nhớ hết chi tiết, nhưng hiểu chúng giúp bạn viết code "thân thiện với JIT" và giải thích được những hiện tượng hiệu năng lạ.

### 4.1. Inlining: "mẹ của mọi tối ưu"

**Inlining** là thay lời gọi method bằng chính thân của method đó. Ví dụ:

```java
// Code bạn viết
int total = order.getQuantity() * order.getPrice();

// Sau khi JIT inline hai getter, tương đương với:
int total = order.quantity * order.price;
```

Lợi ích trực tiếp là bỏ được chi phí gọi method (đẩy frame, nhảy, trả về). Nhưng lợi ích lớn hơn nhiều là **mở đường cho các tối ưu khác**: khi thân method đã nằm chung với code gọi, JIT mới thấy được object có thoát ra không (escape analysis), giá trị nào là hằng (constant folding), nhánh nào không bao giờ chạy (dead code elimination). Vì vậy người ta gọi inlining là "mẹ của mọi tối ưu".

Hệ quả thực tế: getter, setter, method nhỏ gần như **miễn phí** sau khi JIT. Bạn không cần (và không nên) tránh tách method nhỏ vì sợ chậm.

Giới hạn của inlining (giá trị mặc định của HotSpot):
- `MaxInlineSize=35`: method có bytecode tối đa 35 byte thì được inline kể cả khi ít được gọi.
- `FreqInlineSize=325`: với method nóng, giới hạn được nới lên 325 byte bytecode.
- `MaxInlineLevel`: độ sâu inline lồng nhau tối đa (15 từ Java 14, trước đó là 9).

Method quá lớn sẽ không được inline. Đó là một lý do nên tách phần nóng của method lớn thành method nhỏ.

### 4.2. Devirtualization: biến lời gọi đa hình thành gọi trực tiếp

**Bài toán**: trong Java, mọi method instance không phải `final`/`private` đều là **virtual**: lời gọi `shape.area()` phải tra bảng method (vtable, hoặc itable với interface) lúc chạy để biết gọi `Circle.area()` hay `Square.area()`. Việc tra bảng này vừa tốn thời gian, vừa **chặn inlining** (vì không biết inline method nào).

**Devirtualization** là JIT biến lời gọi virtual thành lời gọi trực tiếp (rồi inline), dựa trên hai nguồn thông tin:
- **CHA (Class Hierarchy Analysis)**: nếu trong toàn bộ class đã nạp, interface `Shape` chỉ có đúng một implementation, thì mọi lời gọi `shape.area()` chắc chắn là của class đó.
- **Profile kiểu tại call site**: JVM ghi lại tại từng chỗ gọi, những class thực tế nào đã xuất hiện.

Tùy số kiểu quan sát được tại một call site:
- **Monomorphic** (1 kiểu): inline trực tiếp, kèm một kiểm tra kiểu rẻ.
- **Bimorphic** (2 kiểu): inline cả hai, kèm một phép so sánh kiểu để chọn nhánh.
- **Megamorphic** (từ 3 kiểu trở lên): bỏ cuộc, dùng tra bảng vtable/itable bình thường, và không inline được.

Hệ quả: call site megamorphic trên đường nóng (hot path) có thể chậm hơn rõ rệt. Đây là lý do code đơn giản, ít đa hình ở hot path thường chạy nhanh nhất.

### 4.3. Các tối ưu khác

- **Escape analysis**: scalar replacement và lock elision, đã giải thích ở file 01 (Phần 4.3). Object tạm ngắn hạn có thể không được cấp phát.
- **Lock coarsening** (gộp lock): nhiều lần lock/unlock liên tiếp trên cùng một object được gộp thành một lần. Ví dụ gọi `StringBuffer.append` nhiều lần liền (mỗi lần là một method `synchronized`).
- **Loop optimizations**: **loop unrolling** (trải vòng lặp: mỗi vòng xử lý nhiều phần tử để giảm số lần kiểm tra điều kiện), **loop invariant code motion** (đưa phép tính không đổi ra ngoài vòng lặp), **range check elimination** (bỏ kiểm tra chỉ số mảng khi chứng minh được không vượt biên), loop strip mining. Nhờ vậy duyệt mảng trong Java có thể nhanh như C.
- **Auto-vectorization (SIMD)**: dùng lệnh SSE/AVX của CPU để xử lý nhiều phần tử mảng trong một lệnh, cho các vòng lặp đơn giản. Muốn vector hóa tường minh có Vector API (đang ở dạng incubator).
- **Dead code elimination**: bỏ code không ảnh hưởng tới kết quả. Đây chính là lý do microbenchmark tự viết hay cho kết quả "0 ns".
- **Null check elimination / implicit null check**: thay vì chèn lệnh `if (x == null)` trước mỗi lần truy cập, JIT để CPU tự gây lỗi phần cứng (SIGSEGV) khi truy cập địa chỉ null, rồi JVM bắt tín hiệu đó và ném `NullPointerException`. Liên quan tới cờ `OmitStackTraceInFastThrow` (xem bên dưới).
- **Intrinsics**: thay một số method của JDK bằng mã máy viết tay tối ưu cho từng CPU. Ví dụ `System.arraycopy`, `Math.*`, `String.equals`/`indexOf`, `Integer.bitCount`, CRC32, AES, các thao tác `Unsafe`.
- **Constant folding / propagation**: tính sẵn biểu thức hằng lúc biên dịch. Field `static final` được JIT coi là hằng. Field `final` của instance thì JIT không hoàn toàn tin là hằng (vì reflection có thể sửa), trừ một số trường hợp đặc biệt như record hoặc hidden class.
- **Sắp xếp nhánh theo profile**: JIT xếp mã sao cho nhánh hay chạy nằm liền mạch, còn nhánh hiếm biến thành uncommon trap. Nếu phân bố dữ liệu đổi đột ngột (nhánh hiếm thành phổ biến), có thể gây deoptimization.

> ⚠️ **`OmitStackTraceInFastThrow`**: khi một exception "ngầm" như `NullPointerException` hay `ArithmeticException` bị ném liên tục ở cùng một chỗ trong code đã được C2 biên dịch, JVM có thể thay bằng một exception dựng sẵn **không có stack trace** để chạy nhanh hơn. Hậu quả là log production đầy dòng `java.lang.NullPointerException` mà không có dòng `at ...` nào. Thêm `-XX:-OmitStackTraceInFastThrow` để luôn giữ stack trace, hoặc tìm lần xuất hiện đầu tiên trong log (lần đó vẫn có stack trace).

Bảng tóm tắt:

| Tối ưu | Làm gì | Hệ quả thực tế |
|---|---|---|
| **Inlining** | Thay lời gọi method bằng thân method; mở đường cho tối ưu khác | Getter/setter, method nhỏ gần như miễn phí; method quá lớn (vượt `FreqInlineSize=325` byte bytecode) không được inline |
| **Devirtualization** | Biến lời gọi virtual thành gọi trực tiếp dựa trên CHA và profile kiểu | Call site monomorphic/bimorphic nhanh; megamorphic (từ 3 kiểu) chậm hơn rõ rệt ở hot path |
| **Escape analysis** | Scalar replacement, lock elision | Object tạm ngắn hạn có thể không được cấp phát |
| **Lock coarsening** | Gộp nhiều lock/unlock liên tiếp trên cùng object | Gọi `StringBuffer.append` liên tục không tốn nhiều lần lock |
| **Loop optimizations** | Unrolling, đưa phép tính bất biến ra ngoài, bỏ range check | Duyệt mảng nhanh như C |
| **Auto-vectorization** | Dùng lệnh SIMD cho vòng lặp đơn giản trên mảng | Xử lý nhiều phần tử mỗi lệnh |
| **Dead code elimination** | Bỏ code không ảnh hưởng kết quả | Microbenchmark tự viết cho kết quả "0 ns" |
| **Implicit null check** | Dùng trap phần cứng thay kiểm tra tường minh | Liên quan `OmitStackTraceInFastThrow` |
| **Intrinsics** | Thay method JDK bằng mã máy viết tay | `System.arraycopy`, `String.equals`, CRC32, AES rất nhanh |
| **Constant folding** | Tính sẵn biểu thức hằng | `static final` thành hằng cho JIT |
| **Sắp xếp nhánh theo profile** | Nhánh hiếm thành uncommon trap | Phân bố dữ liệu đổi đột ngột có thể gây deopt |

**Khi phỏng vấn, trả lời gọn như sau:** *"Tối ưu quan trọng nhất là inlining, vì nó bỏ chi phí gọi và mở đường cho escape analysis, constant folding, dead code elimination. Devirtualization dựa trên CHA và profile kiểu cho phép inline lời gọi interface khi call site chỉ thấy một hoặc hai kiểu; từ ba kiểu trở lên là megamorphic và chậm hơn. Ngoài ra có loop unrolling, range check elimination, vector hóa, intrinsics. Bài học thực tế là viết code đơn giản, method nhỏ, ít đa hình ở hot path, và không micro-optimize theo cảm tính mà đo bằng JMH hoặc profiler."*

---

## Phần 5: Khởi động nhanh: CDS, AOT, GraalVM Native Image, CRaC

**Bài toán**: một ứng dụng Spring Boot có thể mất vài giây đến vài chục giây để khởi động, rồi thêm thời gian warm-up. Với microservice cần scale nhanh khi tải tăng đột biến, hay với serverless (mỗi lần gọi có thể khởi động một instance mới), khoảng thời gian này là vấn đề lớn. Thời gian khởi động tốn chủ yếu vào ba việc: nạp và kiểm tra hàng chục nghìn class, khởi tạo framework (quét bean, tạo proxy), và JIT warm-up. Có bốn hướng giải quyết, từ nhẹ nhàng đến triệt để.

**1. CDS (Class Data Sharing).** Thay vì mỗi lần khởi động đều phải đọc, phân tích và verify lại các class, JVM lưu sẵn metadata class đã xử lý vào một file archive. Khi khởi động, JVM chỉ cần map file đó vào bộ nhớ. Nhiều JVM trên cùng máy còn có thể dùng chung vùng nhớ này, giảm footprint. Từ JDK 12, JDK có sẵn archive mặc định cho các class của JDK. Gần như không có nhược điểm.

**2. AppCDS** (Java 10+) mở rộng CDS cho class của **ứng dụng**. Từ Java 13 có **dynamic archive** (`-XX:ArchiveClassesAtExit=app.jsa`): chạy ứng dụng một lần, khi thoát JVM ghi lại các class đã dùng vào archive. Spring Boot 3.3+ hỗ trợ tạo archive tiện lợi qua `-Dspring.context.exit=onRefresh` (khởi động tới khi context sẵn sàng rồi thoát, để ghi archive). Nhược điểm: archive phải khớp chính xác với phiên bản JDK và classpath; đổi một trong hai là phải tạo lại.

**3. AOT cache** (JEP 483, Java 24) thuộc **Project Leyden**: cache không chỉ metadata mà cả trạng thái class đã được nạp và liên kết sẵn, nên khởi động nhanh hơn CDS. Đây là tính năng mới, vẫn đang được phát triển tiếp.

**4. GraalVM Native Image.** Biên dịch AOT (Ahead-Of-Time, trước khi chạy) toàn bộ ứng dụng thành một file thực thi native, không cần JVM lúc chạy. Nó dựa trên **closed-world assumption** (giả định thế giới đóng): mọi class sẽ dùng phải được biết lúc build. Spring Boot 3 hỗ trợ chính thức thông qua Spring AOT (sinh trước code cấu hình bean lúc build).
- Lợi ích: khởi động trong vài chục mili giây, dùng ít RAM. Rất hợp với serverless, CLI.
- Nhược điểm: build lâu (vài phút); reflection, dynamic proxy, class sinh động phải được khai báo trước (gọi là "hint" hoặc reachability metadata), nếu không sẽ lỗi lúc chạy; throughput đỉnh có thể thấp hơn JIT (trừ khi dùng PGO); debug và profile khác với JVM thông thường.

**5. CRaC (Coordinated Restore at Checkpoint).** Ý tưởng: khởi động ứng dụng, warm-up cho JIT biên dịch xong, rồi **chụp snapshot toàn bộ trạng thái process** xuống đĩa (dựa trên công cụ CRIU của Linux). Lần sau chỉ cần khôi phục từ snapshot, ứng dụng chạy gần như tức thì với code đã được JIT sẵn.
- Nhược điểm: cần JDK hỗ trợ (Azul Zulu, BellSoft Liberica...), không phải OpenJDK nào cũng có; phải xử lý tài nguyên như socket, file đang mở khi checkpoint (đóng trước, mở lại sau restore). Spring Boot 3.2+ hỗ trợ CRaC.

> 💡 **Hình dung đời thường**: CDS giống nấu sẵn nguyên liệu sơ chế để mỗi lần nấu đỡ mất công. Native Image giống làm đồ ăn đóng hộp: mở ra ăn ngay, nhưng không thể nêm nếm lại theo khẩu vị (không có JIT tối ưu theo profile). CRaC giống đông lạnh cả nồi canh đã nấu chín: hâm lại là có ngay món đã "đậm đà".

| Kỹ thuật | Cơ chế | Lợi ích | Trade-off |
|---|---|---|---|
| **CDS** | Lưu metadata class đã xử lý vào archive, map vào bộ nhớ khi khởi động; JDK 12+ có archive mặc định | Giảm thời gian khởi động và footprint (chia sẻ giữa các JVM) | Gần như không có |
| **AppCDS** (Java 10+), dynamic archive `-XX:ArchiveClassesAtExit` (Java 13+) | Mở rộng CDS cho class ứng dụng | Khởi động nhanh hơn rõ rệt (Spring Boot 3.3+ hỗ trợ qua `-Dspring.context.exit=onRefresh`) | Archive phải khớp JDK và classpath |
| **AOT cache** (JEP 483, Java 24) | Project Leyden: cache cả class đã nạp và liên kết | Khởi động nhanh hơn CDS | Tính năng mới, đang phát triển |
| **GraalVM Native Image** | Biên dịch AOT toàn bộ ứng dụng thành file native (closed-world) | Khởi động vài chục ms, RAM thấp | Build lâu, reflection/proxy cần hint, throughput đỉnh có thể thấp hơn JIT |
| **CRaC** | Chụp snapshot JVM đã warm-up rồi khôi phục (CRIU) | Khởi động gần như tức thì với code đã JIT | Cần JDK hỗ trợ, phải xử lý socket/file khi checkpoint |

> 💡 **Liên hệ .NET**: CDS/AppCDS gần với **ReadyToRun (R2R)** của .NET (biên dịch trước một phần để giảm JIT lúc khởi động). GraalVM Native Image tương đương **Native AOT** của .NET 7+; cả hai đều gặp khó với reflection.

**Khi phỏng vấn, trả lời gọn như sau:** *"Thời gian khởi động Java tốn vào nạp class, khởi tạo framework và JIT warm-up. CDS và AppCDS lưu sẵn metadata class đã xử lý, nhẹ nhàng và gần như không có nhược điểm, Spring Boot 3.3 hỗ trợ tạo archive dễ dàng. GraalVM Native Image biên dịch AOT thành file native, khởi động vài chục mili giây và ít RAM, nhưng build lâu, reflection cần hint và throughput đỉnh có thể thấp hơn JIT. CRaC chụp snapshot JVM đã warm-up để khôi phục tức thì nhưng cần JDK hỗ trợ. Tôi chọn tùy bài toán: service chạy lâu thì AppCDS là đủ, serverless thì cân nhắc Native Image."*

---

## Phần 6: JVM flags quan trọng

Flag của JVM có ba dạng:
- `-X...`: không thuộc chuẩn nhưng ổn định, ví dụ `-Xmx`, `-Xss`.
- `-XX:+Flag` / `-XX:-Flag`: bật/tắt một flag boolean, ví dụ `-XX:+UseG1GC`.
- `-XX:Flag=value`: đặt giá trị, ví dụ `-XX:MaxRAMPercentage=75.0`.

Muốn biết JVM **thực sự** đang dùng giá trị nào (sau khi tự tính toán theo máy), dùng `java -XX:+PrintFlagsFinal -version` (in mọi flag), hoặc với process đang chạy: `jcmd <pid> VM.flags` hay `jinfo -flags <pid>`.

### 6.1. Bộ nhớ

| Flag | Ý nghĩa | Gợi ý |
|---|---|---|
| `-Xms<size>` | Heap ban đầu (`-XX:InitialHeapSize`) | Trên server, đặt bằng `-Xmx` để tránh chi phí mở rộng heap và lộ ngay vấn đề thiếu RAM khi khởi động |
| `-Xmx<size>` | Heap tối đa (`-XX:MaxHeapSize`) | Không quá khoảng 75% RAM khả dụng |
| `-Xss<size>` | Kích thước stack mỗi thread | Mặc định 1MB (Linux x64); giảm nếu có rất nhiều thread |
| `-Xmn<size>` | Kích thước young gen | **Không dùng với G1** |
| `-XX:MaxRAMPercentage=75.0` | Heap tối đa theo phần trăm RAM (nhận biết container) | Dùng trong container thay cho `-Xmx` cố định |
| `-XX:InitialRAMPercentage` | Heap ban đầu theo phần trăm RAM | Thường đặt bằng `MaxRAMPercentage` |
| `-XX:MaxMetaspaceSize=256m` | Giới hạn Metaspace | Nên đặt để phát hiện classloader leak sớm |
| `-XX:MaxDirectMemorySize` | Giới hạn direct buffer | Đặt khi dùng nhiều Netty/NIO để kiểm soát non-heap |
| `-XX:ReservedCodeCacheSize` | Kích thước code cache | Tăng nếu thấy cảnh báo "CodeCache is full" |
| `-XX:+AlwaysPreTouch` | Chạm vào toàn bộ heap ngay lúc khởi động | Tránh page fault khi đang chạy, đổi lại khởi động chậm hơn |

Vì sao nên đặt `-Xms` bằng `-Xmx` trên server? Nếu `-Xms` nhỏ, JVM phải mở rộng heap dần khi cần, mỗi lần mở rộng có thể kèm full GC; hành vi kém dự đoán. Đặt bằng nhau thì heap cố định từ đầu, và nếu máy không đủ RAM thì lỗi xuất hiện ngay lúc khởi động thay vì giữa giờ cao điểm.

### 6.2. GC

| Flag | Ý nghĩa |
|---|---|
| `-XX:+UseG1GC` / `+UseZGC` / `+UseParallelGC` / `+UseSerialGC` / `+UseShenandoahGC` | Chọn bộ GC |
| `-XX:+ZGenerational` | Bật Generational ZGC (Java 21–22; mặc định từ Java 23) |
| `-XX:MaxGCPauseMillis=200` | Mục tiêu thời gian pause (G1, Parallel) |
| `-XX:InitiatingHeapOccupancyPercent=45` | Ngưỡng bắt đầu concurrent marking (G1) |
| `-XX:G1HeapRegionSize` | Kích thước region của G1 |
| `-XX:ParallelGCThreads` / `-XX:ConcGCThreads` | Số thread GC song song (trong pause) / concurrent (chạy nền) |
| `-XX:+DisableExplicitGC` / `-XX:+ExplicitGCInvokesConcurrent` | Cách xử lý lời gọi `System.gc()` |
| `-XX:+UseStringDeduplication` | Gộp các String trùng nội dung |

Chi tiết từng GC xem file 01, Phần 7.

### 6.3. Chẩn đoán và an toàn

| Flag | Ý nghĩa |
|---|---|
| `-XX:+HeapDumpOnOutOfMemoryError` `-XX:HeapDumpPath=/dumps` | Tự động ghi heap dump khi OOM |
| `-XX:+ExitOnOutOfMemoryError` / `-XX:+CrashOnOutOfMemoryError` | Thoát ngay khi OOM (để orchestrator restart) / cố ý crash để tạo crash dump |
| `-XX:OnOutOfMemoryError="cmd"` | Chạy một lệnh shell khi OOM |
| `-XX:ErrorFile=/logs/hs_err_pid%p.log` | Vị trí file crash log khi JVM crash ở tầng native |
| `-Xlog:gc*:file=...` | GC log (Phần 8) |
| `-XX:StartFlightRecording=...` | Bật JFR ngay khi khởi động |
| `-XX:NativeMemoryTracking=summary` | Theo dõi native memory (overhead nhỏ, khoảng 5–10%) |
| `-XX:-OmitStackTraceInFastThrow` | Luôn giữ stack trace cho exception ngầm như NPE (xem Phần 4.3) |
| `-XX:+UnlockDiagnosticVMOptions` | Mở khóa các flag chẩn đoán |
| `-Djava.security.egd=file:/dev/./urandom` | Mẹo cũ để tránh bị chặn khi sinh số ngẫu nhiên; không còn cần với JDK hiện đại |

### 6.4. Ví dụ cấu hình production cho Spring Boot trong container

```bash
JAVA_TOOL_OPTIONS="\
 -XX:MaxRAMPercentage=75.0 \
 -XX:InitialRAMPercentage=75.0 \
 -XX:+UseG1GC \
 -XX:MaxMetaspaceSize=256m \
 -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps \
 -XX:+ExitOnOutOfMemoryError \
 -Xlog:gc*,safepoint:file=/logs/gc.log:time,uptime,level,tags:filecount=5,filesize=20m \
 -XX:StartFlightRecording=disk=true,maxage=6h,maxsize=500m,dumponexit=true,filename=/logs/app.jfr"
```

Ý nghĩa: heap cố định ở 75% RAM container; dùng G1 tường minh (tránh bị chọn Serial GC khi ít CPU); giới hạn Metaspace; tự dump heap và thoát khi OOM; ghi GC log kèm safepoint, xoay vòng; và chạy JFR liên tục giữ lại tối đa 6 giờ hoặc 500MB gần nhất, ghi ra file khi JVM thoát.

Lưu ý: JVM tự đọc biến môi trường `JAVA_TOOL_OPTIONS` (và in dòng "Picked up JAVA_TOOL_OPTIONS..." ra stderr), rất tiện cho container vì không cần sửa lệnh khởi động trong image. Biến `JDK_JAVA_OPTIONS` (Java 9+) thì chỉ áp dụng cho launcher `java`, không áp dụng cho các công cụ khác.

**Khi phỏng vấn, trả lời gọn như sau:** *"Trong container tôi dùng `MaxRAMPercentage` khoảng 75% thay cho Xmx cố định, đặt Initial bằng Max để heap ổn định, chỉ định GC tường minh, giới hạn Metaspace. Về an toàn tôi luôn bật HeapDumpOnOutOfMemoryError ghi vào volume, ExitOnOutOfMemoryError để orchestrator restart, GC log xoay vòng và JFR chạy liên tục. Muốn biết giá trị thực JVM đang dùng thì xem `PrintFlagsFinal` hoặc `jcmd VM.flags`."*

---

## Phần 7: JVM trong container

### 7.1. Container awareness: JVM có biết nó đang ở trong container?

**Bài toán lịch sử**: container (Docker, Kubernetes) giới hạn RAM và CPU bằng cơ chế **cgroup** của Linux. Nhưng các JVM cũ không đọc cgroup; chúng hỏi hệ điều hành "máy có bao nhiêu RAM, bao nhiêu CPU" và nhận về con số của **cả máy host**.

Hậu quả trước **Java 8u191 / Java 10**:
- Host có 64GB RAM, container giới hạn 2GB. JVM tính heap mặc định bằng 1/4 RAM "của máy", tức 16GB, vượt xa giới hạn 2GB. Heap lớn dần và process bị kernel OOMKill.
- Host có 32 CPU, container giới hạn 2 CPU. JVM tạo 32 thread GC, `ForkJoinPool` 31 thread, gây tranh chấp và throttling.

Từ Java 10 (và backport về 8u191), flag `-XX:+UseContainerSupport` **bật mặc định**: JVM đọc giới hạn từ cgroup. Một lưu ý quan trọng: **cgroup v2** (phiên bản mới của cgroup) chỉ được hỗ trợ từ Java 15 (backport về 11.0.16 và 8u372). Các host Linux mới (Ubuntu 22.04+, các bản Kubernetes mới) dùng cgroup v2, nên chạy JDK cũ trên đó có thể **mất container awareness** mà không có cảnh báo nào.

Kiểm tra JVM thực sự thấy gì:

```bash
java -XshowSettings:system -version         # Java 11+ (Linux): in thông tin container/cgroup
java -XX:+PrintFlagsFinal -version | grep -E "MaxHeapSize|UseContainerSupport|ActiveProcessorCount"
```

Lệnh đầu in ra phiên bản cgroup, giới hạn bộ nhớ, số CPU JVM nhận được. Lệnh sau cho biết heap tối đa JVM đã tính ra.

### 7.2. Heap mặc định trong container

Khi không đặt `-Xmx`, JVM dùng `MaxRAMPercentage` mặc định là **25%** RAM của container. Với một container chỉ chạy duy nhất một JVM, điều này rất lãng phí: container 4GB mà heap chỉ được 1GB. Riêng khi RAM rất nhỏ (dưới khoảng 250MB), JVM dùng `MinRAMPercentage` (mặc định 50%).

Vì vậy **luôn đặt `MaxRAMPercentage`** (thường 60–80% tùy lượng non-heap ứng dụng cần: nhiều thread, nhiều direct buffer thì để thấp hơn).

### 7.3. CPU

JVM tính số CPU khả dụng (`Runtime.availableProcessors()`) từ CPU quota/limit của cgroup. Con số này ảnh hưởng tới rất nhiều thứ:
- Số thread GC.
- Kích thước `ForkJoinPool.commonPool` (dùng cho parallel stream và `CompletableFuture` không chỉ định executor).
- Số thread JIT compiler.
- Thread pool mặc định của nhiều framework (event loop của Netty, `Schedulers.parallel()` của Reactor).
- Lựa chọn GC: dưới 2 CPU thì JVM coi là máy "client-class" và chọn **Serial GC** nếu bạn không chỉ định.

Một thay đổi quan trọng: **từ JDK 19 (và backport về 11.0.17, 17.0.5)**, JVM **không còn dùng CPU shares** (tương ứng `requests` trong Kubernetes) để tính số CPU, mà chỉ dùng quota (tương ứng `limits`). Nếu bạn không đặt CPU limit, JVM thấy toàn bộ CPU của node. Bạn có thể ép con số bằng `-XX:ActiveProcessorCount=4`.

**CPU throttling** là cái bẫy lớn nhất. Kubernetes thực thi CPU limit bằng **CFS quota** của Linux, tính theo chu kỳ 100ms. Limit 1 CPU nghĩa là process được dùng tổng cộng 100ms CPU trong mỗi chu kỳ 100ms, **cộng dồn trên mọi thread**. Giả sử JVM có 8 thread GC chạy song song khi GC: chúng tiêu hết 100ms quota chỉ trong khoảng 12ms thời gian thực, và **toàn bộ process bị dừng** trong 88ms còn lại của chu kỳ. Kết quả là latency spike, dù CPU trung bình theo phút trên dashboard chỉ 40%.

Theo dõi bằng metric `container_cpu_cfs_throttled_periods_total`. Cách xử lý: nhiều team bỏ CPU limit cho JVM (chỉ đặt request), hoặc đặt `ActiveProcessorCount` khớp với limit để JVM không tạo quá nhiều thread song song.

> 💡 **Hình dung đời thường**: CFS quota giống một gói cước 100 phút gọi điện mỗi giờ dùng chung cho cả gia đình. Nếu 8 người cùng gọi một lúc, gói cước hết sau 12 phút, và cả nhà mất liên lạc 48 phút còn lại, dù tính trung bình cả ngày thì gia đình gọi rất ít.

### 7.4. Checklist khi chạy JVM trong container

1. JDK đủ mới (từ 17 trở lên) để chắc chắn hỗ trợ cgroup v2.
2. Đặt `MaxRAMPercentage` để lại headroom cho non-heap (Metaspace, thread stack, code cache, direct buffer).
3. Chỉ định GC tường minh.
4. Dùng base image tối giản (`eclipse-temurin:21-jre`, distroless) và chạy bằng user không phải root.
5. Dùng layered jar của Spring Boot để tận dụng cache layer của Docker (thư viện ít đổi nằm ở layer riêng, build lại nhanh).
6. Heap dump và JFR ghi ra volume có đủ dung lượng.
7. Graceful shutdown (`server.shutdown=graceful`) và readiness probe chỉ báo sẵn sàng sau khi warm-up.

**Khi phỏng vấn, trả lời gọn như sau:** *"Từ Java 10 và 8u191 JVM đọc giới hạn từ cgroup, cgroup v2 thì từ Java 15 hoặc 11.0.16, nên tôi dùng JDK từ 17 trở lên. Heap mặc định chỉ 25% RAM container nên tôi luôn đặt MaxRAMPercentage khoảng 75%. Số CPU JVM thấy quyết định số thread GC, ForkJoinPool, và dưới 2 CPU thì JVM tự chọn Serial GC. Từ JDK 19 JVM chỉ dựa vào CPU limit chứ không dựa vào request. CPU limit thấp còn gây throttling theo chu kỳ CFS 100ms làm latency spike dù CPU trung bình thấp, nên tôi theo dõi metric throttled và cân nhắc bỏ limit hoặc đặt ActiveProcessorCount."*

---

## Phần 8: GC logging

### 8.1. Unified logging (Java 9+, JEP 158/271)

GC log là nguồn thông tin quan trọng nhất khi điều tra vấn đề bộ nhớ và latency, và chi phí bật nó rất thấp. Vì vậy **luôn bật GC log trên production**.

Từ Java 9, JVM dùng một hệ thống log thống nhất gọi là **unified logging**, với cú pháp:

```
-Xlog:<tags>:<output>:<decorators>:<output-options>
```

- `<tags>`: nhóm log muốn bật, ví dụ `gc` (tóm tắt), `gc*` (gc và mọi tag con), `safepoint`, `gc+age=trace` (tuổi object, mức trace).
- `<output>`: nơi ghi, ví dụ `stdout` hoặc `file=/logs/gc.log`.
- `<decorators>`: thông tin kèm mỗi dòng, ví dụ `time` (giờ thực), `uptime` (thời gian từ khi JVM chạy), `level`, `tags`.
- `<output-options>`: ví dụ xoay vòng file.

```bash
# Cơ bản
-Xlog:gc
# Chi tiết, ghi file, xoay vòng 5 file × 20MB
-Xlog:gc*:file=/logs/gc.log:time,uptime,level,tags:filecount=5,filesize=20m
# Kèm safepoint và tuổi object
-Xlog:gc*,gc+age=trace,safepoint:file=gc.log:time,uptime
```

Các flag GC log của Java 8 đã bị gỡ. Dùng chúng trên Java 9+ thì JVM báo lỗi hoặc cảnh báo (với flag đã gỡ hẳn, JVM báo `Unrecognized VM option` và **không khởi động**). Bảng chuyển đổi:

| Java 8 | Java 9+ |
|---|---|
| `-XX:+PrintGC` | `-Xlog:gc` |
| `-XX:+PrintGCDetails` | `-Xlog:gc*` |
| `-XX:+PrintGCDateStamps` | decorator `time` |
| `-Xloggc:gc.log` | `-Xlog:gc*:file=gc.log` |
| `-XX:+UseGCLogFileRotation -XX:NumberOfGCLogFiles=5 -XX:GCLogFileSize=20M` | `filecount=5,filesize=20m` |
| `-XX:+PrintTenuringDistribution` | `-Xlog:gc+age=trace` |
| `-XX:+PrintGCApplicationStoppedTime` | `-Xlog:safepoint` |

### 8.2. Đọc một dòng GC log của G1

```
[2024-05-01T10:00:00.123+0700][12.345s][info][gc] GC(42) Pause Young (Normal) (G1 Evacuation Pause) 512M->128M(1024M) 15.234ms
   │                              │                 │       │                    │                      │                │
   thời gian                      uptime         số thứ tự  loại pause           nguyên nhân             heap trước->sau(tổng)  thời gian pause
```

Đọc dòng trên bằng lời: lúc 10:00:00 (JVM đã chạy 12,3 giây), lần GC thứ 42 là một young pause bình thường, nguyên nhân là G1 cần evacuate (Eden đầy). Heap đang dùng giảm từ 512MB xuống 128MB, trên tổng dung lượng heap 1024MB. Ứng dụng bị dừng 15,2ms.

Các loại pause cần biết:
- `Pause Young (Normal)`: young GC bình thường.
- `Pause Young (Concurrent Start)`: young GC đồng thời bắt đầu chu kỳ concurrent marking.
- `Pause Remark`, `Pause Cleanup`: hai pha STW cuối của chu kỳ marking.
- `Pause Young (Mixed)`: mixed GC, dọn young cộng một số region old.
- `Pause Young (Normal) (G1 Humongous Allocation)`: GC bị kích hoạt vì cấp phát humongous object; xuất hiện nhiều thì nên điều tra object lớn.
- `To-space exhausted` / `Evacuation Failure`: **nguy hiểm**, G1 không còn chỗ để copy object, thường dẫn tới full GC.
- **`Pause Full (...)`**: **cần điều tra ngay**. Phần trong ngoặc cho biết nguyên nhân: `(Allocation Failure)`, `(System.gc())`, `(Metadata GC Threshold)` (Metaspace chạm ngưỡng), `(G1 Compaction Pause)`.

**Công cụ phân tích**: GCeasy (web), GCViewer, JDK Mission Control (từ file JFR), Grafana với metric Micrometer (`jvm.gc.pause`, `jvm.gc.memory.allocated`, `jvm.gc.memory.promoted`, `jvm.memory.used`).

**Các chỉ số quan trọng cần nhìn**:
- **Throughput GC**: phần trăm thời gian ứng dụng không bị GC chặn. Mục tiêu thường trên 95–99%.
- **Phân bố pause**: p99 và max, không chỉ trung bình.
- **Allocation rate** (MB/s): tốc độ ứng dụng cấp phát object. Cao bất thường thì young GC sẽ rất thường xuyên.
- **Promotion rate**: tốc độ object được promote sang old. Cao thì old gen đầy nhanh.
- **Heap sau GC**: xu hướng dài hạn. Tăng dần là dấu hiệu leak.

**Khi phỏng vấn, trả lời gọn như sau:** *"Từ Java 9 dùng unified logging, ví dụ `-Xlog:gc*,safepoint:file=gc.log:time,uptime,level,tags:filecount=5,filesize=20m`; các flag Java 8 như PrintGCDetails đã bị gỡ. Mỗi dòng log G1 cho biết loại pause, nguyên nhân, heap trước và sau, thời gian pause. Tôi đặc biệt chú ý Pause Full, To-space exhausted và Humongous Allocation. Chỉ số tôi theo dõi là throughput GC, p99 pause, allocation rate, promotion rate và xu hướng heap sau GC. GC log rất rẻ nên luôn bật trên production."*

---

## Phần 9: Công cụ troubleshoot

Khi production gặp sự cố, bạn cần biết dùng công cụ nào cho loại vấn đề nào. Phần này giới thiệu bộ công cụ theo ba nhóm: công cụ dòng lệnh có sẵn trong JDK, JFR, và các công cụ bên ngoài.

### 9.1. Công cụ dòng lệnh trong JDK

**`jcmd`** là công cụ quan trọng nhất, được khuyến nghị dùng thay cho `jmap`, `jstack`, `jinfo` cũ. Nó gửi "lệnh chẩn đoán" tới một JVM đang chạy: lấy thread dump, heap dump, xem flag, điều khiển JFR... Chạy `jcmd` không tham số để liệt kê các process Java, `jcmd <pid> help` để xem các lệnh hỗ trợ.

Các công cụ khác:
- **`jps`** liệt kê các process Java đang chạy (`jps -lv` in kèm main class và tham số JVM).
- **`jstack`** lấy thread dump (`jstack -l <pid>`, cờ `-l` in thêm thông tin lock của `java.util.concurrent`).
- **`jmap`** lấy heap dump và histogram object.
- **`jstat`** in thống kê GC, class, compiler theo thời gian thực, rất tiện để xem nhanh tình trạng heap.
- **`jinfo`** xem và sửa flag, system property của process đang chạy.
- **`jfr`** đọc và tổng hợp file JFR từ dòng lệnh.
- **`jhsdb`** debug process hoặc core dump bằng Serviceability Agent, dùng khi JVM bị treo cứng hoặc đã crash.

| Công cụ | Dùng để | Lệnh ví dụ |
|---|---|---|
| `jps` | Liệt kê process Java | `jps -lv` |
| **`jcmd`** | Công cụ "tất cả trong một" (khuyến nghị thay jmap/jstack/jinfo) | `jcmd` (liệt kê), `jcmd <pid> help` |
| `jstack` | Thread dump | `jstack -l <pid> > td.txt` |
| `jmap` | Heap dump, histogram | `jmap -dump:live,format=b,file=heap.hprof <pid>`, `jmap -histo:live <pid> \| head -30` |
| `jstat` | Thống kê GC/class/compiler theo thời gian thực | `jstat -gcutil <pid> 1000` (mỗi giây) |
| `jinfo` | Xem/sửa flag và system property | `jinfo -flags <pid>` |
| `jfr` | Đọc/tổng hợp file JFR | `jfr print --events jdk.GarbageCollection app.jfr`, `jfr summary app.jfr` |
| `jhsdb` | Debug process/core dump (Serviceability Agent) | `jhsdb jstack --pid <pid>` |

Các lệnh `jcmd` hay dùng nhất:

```bash
jcmd <pid> VM.version
jcmd <pid> VM.flags                         # flag đang dùng
jcmd <pid> VM.system_properties
jcmd <pid> VM.command_line
jcmd <pid> Thread.print -l                  # thread dump (tương đương jstack -l)
jcmd <pid> GC.heap_info                     # tổng quan heap
jcmd <pid> GC.class_histogram               # histogram object theo class (chỉ đếm live objects → gây full GC)
jcmd <pid> GC.heap_dump /tmp/heap.hprof     # heap dump (mặc định chỉ live objects → full GC trước)
jcmd <pid> GC.run                           # gọi System.gc()
jcmd <pid> VM.native_memory summary         # cần chạy JVM với -XX:NativeMemoryTracking
jcmd <pid> VM.classloader_stats
jcmd <pid> Compiler.codecache
jcmd <pid> JFR.start name=rec duration=60s filename=/tmp/rec.jfr settings=profile
jcmd <pid> JFR.dump name=rec filename=/tmp/rec.jfr
jcmd <pid> JFR.stop name=rec
jcmd <pid> Thread.dump_to_file -format=json /tmp/threads.json   # Java 21: gồm cả virtual threads
```

> ⚠️ `GC.class_histogram`, `GC.heap_dump` (mặc định) và `jmap -histo:live` đều **kích hoạt full GC** trước khi đếm, vì chúng chỉ tính object còn sống. Trên production đang chịu tải, đó là một pause STW có thể dài.

**Đọc output của `jstat -gcutil`:**

```
  S0     S1     E      O      M     CCS    YGC   YGCT    FGC  FGCT     CGC  CGCT    GCT
  0.00 100.00  45.12  78.30  96.10  92.50  1520  12.345   3   2.100    40  0.800  15.245
```

Các cột S0, S1, E, O, M, CCS là phần trăm sử dụng của Survivor 0, Survivor 1, Eden, Old, Metaspace, Compressed Class Space. YGC/FGC/CGC là số lần young GC, full GC, concurrent GC; các cột kết thúc bằng T là tổng thời gian tương ứng (giây); GCT là tổng thời gian GC. Ví dụ trên: đã có 1520 young GC tốn 12,3 giây, 3 full GC tốn 2,1 giây, Old đang dùng 78%. Khi bạn chạy lệnh này mỗi giây và thấy cột O tiến dần tới 100% trong khi FGC tăng liên tục, đó là dấu hiệu sắp OOM.

**Lưu ý khi chạy trong container**: các công cụ này giao tiếp với JVM qua **Attach API**, dùng một file socket trong `/tmp`. Vì vậy công cụ phải chạy với **cùng user** và trong **cùng namespace** với JVM (dùng `kubectl exec` vào chính container đó). Image JRE tối giản có thể không có `jcmd`; khi đó dùng image JDK, hoặc `kubectl debug` với ephemeral container chia sẻ process namespace, hoặc dựa vào JFR đã bật sẵn. Nếu `/tmp` của hai container khác nhau thì không attach được.

### 9.2. Java Flight Recorder (JFR) và JDK Mission Control (JMC)

**JFR** là "hộp đen máy bay" tích hợp sẵn trong JVM: nó liên tục ghi lại các sự kiện xảy ra bên trong JVM với **overhead rất thấp** (khoảng 1% với cấu hình `default`, khoảng 2% với `profile`). Vì rẻ như vậy, bạn có thể **bật liên tục trên production** ở chế độ vòng (giữ N giờ gần nhất), và khi có sự cố thì dump ra file để phân tích. JFR miễn phí trong OpenJDK từ Java 11 (trước đó là tính năng thương mại của Oracle JDK).

JFR ghi lại: CPU sampling (method nào đang nóng), allocation (theo TLAB, biết đoạn code nào cấp phát nhiều), GC, lock contention (event `jdk.JavaMonitorEnter`), thread park, I/O file và socket, exception, class loading, safepoint, JIT compilation, và cả sự kiện tùy biến do bạn định nghĩa.

Phân tích bằng **JMC** (JDK Mission Control, có GUI với tính năng "Automated Analysis" tự gợi ý vấn đề), IntelliJ IDEA Profiler, hoặc CLI `jfr`. Từ Java 14 còn có **JFR Event Streaming** cho phép đọc sự kiện real-time ngay trong process.

```bash
java -XX:StartFlightRecording=duration=120s,filename=startup.jfr,settings=profile -jar app.jar
```

Lệnh trên ghi JFR 120 giây đầu tiên với cấu hình `profile` (chi tiết hơn), rất hữu ích để phân tích ứng dụng khởi động chậm.

### 9.3. Công cụ khác

- **VisualVM**: GUI miễn phí để theo dõi heap, CPU, thread; lấy thread dump và heap dump; có sampler/profiler. Hợp cho môi trường dev/test, kết nối remote qua JMX.
- **async-profiler**: profiler kiểu sampling, overhead thấp, và đặc biệt **không bị "safepoint bias"**. (Safepoint bias là lỗi của nhiều profiler cũ: chúng chỉ lấy mẫu được khi thread ở safepoint, nên kết quả lệch về những chỗ có safepoint poll thay vì chỗ thực sự tốn CPU.) Nó sinh ra **flame graph** rất trực quan, profile được CPU, allocation, lock, wall-clock. Rất phổ biến khi điều tra CPU cao trên production Linux.
- **Eclipse MAT**: phân tích heap dump (leak suspects, dominator tree, OQL), xem Phần 11.
- **Arthas** (của Alibaba): chẩn đoán online không cần restart. `dashboard` xem tổng quan, `thread -n 3` liệt kê 3 thread tốn CPU nhất, `watch`/`trace` theo dõi tham số và thời gian của method, decompile class đang chạy để kiểm tra đúng phiên bản code.
- **JITWatch**: phân tích log của JIT.
- **fastThread / GCeasy / HeapHero**: phân tích thread dump, GC log, heap dump online. Cẩn thận vì có thể chứa dữ liệu nhạy cảm.
- **APM** (OpenTelemetry, Datadog, New Relic, Elastic APM, Pinpoint): tracing phân tán và metrics. Phải được cài **trước khi** sự cố xảy ra.
- **Spring Boot Actuator**: các endpoint `/actuator/threaddump`, `/actuator/heapdump`, `/actuator/metrics`, `/actuator/prometheus`. **Bắt buộc phải bảo vệ** (xác thực, cổng quản trị riêng), vì heap dump chứa dữ liệu nhạy cảm.

| Công cụ | Ghi chú |
|---|---|
| **VisualVM** | GUI miễn phí theo dõi heap/CPU/thread, lấy dump, sampler; hợp dev/test |
| **async-profiler** | Sampling overhead thấp, không bị safepoint bias, sinh flame graph; điều tra CPU cao trên Linux |
| **Eclipse MAT** | Phân tích heap dump (leak suspects, dominator tree, OQL) |
| **Arthas** | Chẩn đoán online không restart: `dashboard`, `thread -n 3`, `watch`/`trace`, decompile |
| **JITWatch** | Phân tích log JIT |
| **fastThread / GCeasy / HeapHero** | Phân tích dump/log online (cẩn thận dữ liệu nhạy cảm) |
| **APM** | Tracing phân tán, metrics; phải có sẵn trước sự cố |
| **Spring Boot Actuator** | threaddump, heapdump, metrics, prometheus; phải bảo vệ |

**Khi phỏng vấn, trả lời gọn như sau:** *"Công cụ chính tôi dùng là `jcmd` để lấy thread dump, heap dump, xem flag, điều khiển JFR; `jstat -gcutil` để xem nhanh heap và số lần GC. JFR chạy liên tục trên production vì overhead chỉ khoảng 1–2%, phân tích bằng JMC. Khi CPU cao tôi dùng async-profiler để có flame graph vì nó không bị safepoint bias. Heap dump thì phân tích bằng Eclipse MAT. Trong Kubernetes phải chạy công cụ cùng user và namespace với JVM, image JRE có thể không có jcmd nên tôi chuẩn bị sẵn `kubectl debug` hoặc bật JFR từ đầu."*

---

## Phần 10: Phân tích thread dump

**Thread dump** là "ảnh chụp" tại một thời điểm của tất cả thread trong JVM: mỗi thread đang ở trạng thái nào, đang chạy dòng code nào (stack trace), đang giữ hoặc chờ lock nào. Đây là công cụ số một khi ứng dụng bị treo, chậm, hoặc ăn CPU.

### 10.1. Cấu trúc thông tin của một thread

```
"http-nio-8080-exec-7" #45 daemon prio=5 os_prio=0 cpu=1520.33ms elapsed=3600.12s tid=0x00007f... nid=0x1a2b waiting for monitor entry [0x00007f...]
   java.lang.Thread.State: BLOCKED (on object monitor)
        at com.app.InventoryService.reserve(InventoryService.java:42)
        - waiting to lock <0x000000071234abcd> (a java.lang.Object)
        at com.app.OrderService.place(OrderService.java:88)
        ...
   Locked ownable synchronizers:
        - None
```

Đọc từng phần:
- **Tên thread** (`http-nio-8080-exec-7`) cho biết thread thuộc pool nào: `http-nio-8080-exec-*` là thread xử lý request của Tomcat, `HikariPool-1 housekeeper` của HikariCP, `ForkJoinPool.commonPool-worker-*` của common pool, `scheduling-1` của `@Scheduled`. Bài học: **luôn đặt tên có ý nghĩa cho thread pool bạn tự tạo**, nếu không bạn sẽ thấy hàng trăm thread `pool-3-thread-12` không biết của ai.
- **`nid`** là native thread id ở dạng hex, dùng để đối chiếu với `top -H` (xem 10.5).
- **`cpu=`** (Java 11+) là tổng thời gian CPU thread đã dùng; **`elapsed=`** là thời gian thread đã tồn tại.
- **`java.lang.Thread.State`** là trạng thái (xem 10.2).
- **Stack trace** đọc từ trên xuống: dòng trên cùng là chỗ thread đang đứng. Ví dụ trên: thread đang ở `InventoryService.java:42`, chờ lock object `<0x...abcd>`, được gọi từ `OrderService.place`.
- **`waiting to lock <0x...>`** nghĩa là đang chờ lấy lock; ngược lại **`locked <0x...>`** nghĩa là đang giữ lock. Tìm địa chỉ `<0x...abcd>` ở các thread khác để biết ai đang giữ nó.

### 10.2. Trạng thái thread

- **`NEW`**: thread đã tạo nhưng chưa `start()`. Hiếm thấy trong dump.
- **`RUNNABLE`**: đang chạy hoặc sẵn sàng chạy. **Bẫy quan trọng**: trạng thái này **bao gồm cả lúc thread đang blocking I/O ở tầng native**, ví dụ đang chờ đọc socket. Nếu thấy thread `RUNNABLE` tại `java.net.SocketInputStream.socketRead0` (hoặc tương đương ở JDK mới), thread đó thực chất đang **chờ mạng**, không hề dùng CPU.
- **`BLOCKED`**: đang chờ vào một monitor (`synchronized`) mà thread khác đang giữ. Trong dump thấy dòng `waiting to lock <0x...>`.
- **`WAITING`**: chờ vô thời hạn, do `Object.wait()`, `Thread.join()`, hoặc `LockSupport.park()`. `park()` là cơ chế bên dưới của `ReentrantLock`, `BlockingQueue`, `CompletableFuture.get()`. Trong dump thấy dòng như `parking to wait for <0x...> (a java.util.concurrent.locks.ReentrantLock$NonfairSync)`. Lưu ý: thread chờ `ReentrantLock` hiện là **WAITING** chứ không phải BLOCKED.
- **`TIMED_WAITING`**: chờ có thời hạn: `sleep`, `wait(timeout)`, `parkNanos`, `poll(timeout)`. Worker rảnh của thread pool thường ở trạng thái này.
- **`TERMINATED`**: đã kết thúc.

| Trạng thái | Ý nghĩa | Thường thấy trong dump |
|---|---|---|
| `NEW` | Chưa start | Hiếm |
| `RUNNABLE` | Đang chạy hoặc sẵn sàng chạy, **kể cả đang blocking I/O native** | `socketRead0`: đang chờ mạng dù là RUNNABLE |
| `BLOCKED` | Chờ vào monitor `synchronized` đang bị giữ | `waiting to lock <0x...>` |
| `WAITING` | Chờ vô thời hạn: `wait()`, `join()`, `park()` (ReentrantLock, BlockingQueue, `CompletableFuture.get`) | `parking to wait for <0x...>` |
| `TIMED_WAITING` | Chờ có thời hạn: `sleep`, `wait(timeout)`, `parkNanos`, `poll(timeout)` | Worker rảnh của thread pool |
| `TERMINATED` | Đã kết thúc | |

### 10.3. Phát hiện deadlock

**Deadlock** xảy ra khi hai (hoặc nhiều) thread chờ nhau vòng tròn: thread 0 giữ lock A và chờ lock B, trong khi thread 1 giữ lock B và chờ lock A. Không ai nhả, cả hai đứng im mãi mãi.

Tin tốt: `jstack` và `jcmd Thread.print` **tự động phát hiện deadlock** (cả với monitor `synchronized` lẫn `ReentrantLock`) và in ở cuối dump:

```
Found one Java-level deadlock:
=============================
"Thread-1":
  waiting to lock monitor 0x00007f..., (object 0x000000071a, a java.lang.Object),
  which is held by "Thread-0"
"Thread-0":
  waiting to lock monitor 0x00007f..., (object 0x000000071b, a java.lang.Object),
  which is held by "Thread-1"
```

Code tái hiện:

```java
public class DeadlockDemo {
    private static final Object A = new Object();
    private static final Object B = new Object();

    public static void main(String[] args) {
        new Thread(() -> {
            synchronized (A) {
                sleep(100);                       // đợi để Thread-1 kịp lấy B
                synchronized (B) { System.out.println("T0 done"); } // chờ B
            }
        }, "Thread-0").start();
        new Thread(() -> {
            synchronized (B) {
                sleep(100);
                synchronized (A) { System.out.println("T1 done"); } // chờ A → deadlock
            }
        }, "Thread-1").start();
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
```

Kết quả chạy: chương trình **không in gì cả và không bao giờ kết thúc**. Thread-0 lấy được A, Thread-1 lấy được B, sau 100ms mỗi thread cố lấy lock còn lại và chờ nhau mãi. Lấy thread dump sẽ thấy đúng phần "Found one Java-level deadlock" như trên.

Cách sửa: **luôn lấy các lock theo cùng một thứ tự toàn cục** (ví dụ luôn A trước B; với tài khoản ngân hàng thì luôn khóa tài khoản có ID nhỏ hơn trước); hoặc dùng `ReentrantLock.tryLock(timeout)` để bỏ cuộc sau một khoảng thời gian thay vì chờ mãi.

Phát hiện bằng code: `ManagementFactory.getThreadMXBean().findDeadlockedThreads()`.

> ⚠️ **Deadlock ở tầng DB** (hai transaction khóa các row theo thứ tự ngược nhau) **không** hiện trong thread dump như deadlock Java. Thread chỉ đơn giản là `RUNNABLE` trong `socketRead` chờ DB trả lời. DB thường tự phát hiện và rollback một bên; phía Spring bạn nhận được `DeadlockLoserDataAccessException` (hoặc `CannotAcquireLockException` tùy driver).

### 10.4. Các pattern thường gặp khi đọc thread dump

Đây là phần mang tính kinh nghiệm, rất có giá trị khi phỏng vấn:

- **Nhiều thread `BLOCKED` chờ cùng một lock `<0x...>`**: lock contention. Một thread giữ lock quá lâu, thường do làm I/O (gọi DB, HTTP) bên trong khối `synchronized`. Tìm thread đang `locked <0x...>` đó để xem nó làm gì.
- **Toàn bộ `http-nio-*-exec` đều `RUNNABLE` trong `socketRead0` của JDBC hoặc HTTP client**: hạ nguồn (DB, service khác) chậm, và thường là thiếu timeout.
- **Nhiều thread `WAITING` tại `HikariPool.getConnection` / `ConcurrentBag.borrow`**: **cạn connection pool**. Nguyên nhân có thể là transaction dài, connection leak, pool quá nhỏ, hoặc gọi HTTP bên trong transaction (giữ connection trong lúc chờ mạng).
- **Nhiều thread `TIMED_WAITING` tại `LinkedBlockingQueue.poll` trong ThreadPoolExecutor**: bình thường, đó là worker đang rảnh chờ task.
- **Số thread tăng mãi theo thời gian**: thread leak, ví dụ tạo thread hoặc executor mới cho mỗi request mà không shutdown.
- **Thread `RUNNABLE` ở cùng một vị trí qua nhiều dump liên tiếp, CPU cao**: vòng lặp vô hạn hoặc thuật toán chậm (regex catastrophic backtracking, `HashMap` bị hỏng do dùng chung nhiều thread).
- **Thread kẹt trong `<clinit>`**: deadlock khởi tạo class (Phần 1.4).
- **Tất cả `ForkJoinPool.commonPool-worker-*` bận chờ I/O**: có code blocking trong parallel stream hoặc `CompletableFuture.supplyAsync` không chỉ định executor, chiếm hết common pool.

| Hiện tượng trong dump | Gợi ý nguyên nhân |
|---|---|
| Nhiều thread `BLOCKED` chờ cùng một lock | Lock contention: một thread giữ lock lâu, thường do I/O trong `synchronized` |
| Mọi request thread `RUNNABLE` trong `socketRead0` | Hạ nguồn chậm, thiếu timeout |
| Nhiều thread `WAITING` tại `HikariPool.getConnection` | Cạn connection pool: transaction dài, leak, pool nhỏ, HTTP trong transaction |
| Nhiều thread `TIMED_WAITING` tại `LinkedBlockingQueue.poll` | Bình thường: worker rảnh |
| Số thread tăng mãi | Thread leak |
| Thread `RUNNABLE` cùng vị trí qua nhiều dump, CPU cao | Vòng lặp vô hạn, regex backtracking, `HashMap` hỏng |
| Thread kẹt trong `<clinit>` | Deadlock khởi tạo class |
| `ForkJoinPool.commonPool-worker-*` bận chờ I/O | Blocking trong parallel stream/CompletableFuture không chỉ định executor |

**Nguyên tắc vàng**: lấy **nhiều thread dump** (3–5 lần, cách nhau 5–10 giây). Một dump chỉ là một ảnh chụp; một thread tình cờ đang ở `socketRead` trong một dump là bình thường. Chỉ khi thread **nằm cùng chỗ qua nhiều dump** thì đó mới là vấn đề.

### 10.5. Tìm thread ăn CPU cao (Linux)

```bash
# 1. Tìm process Java
top                       # hoặc: jps -l
# 2. Tìm thread ăn CPU trong process
top -H -p <pid>           # cột PID ở đây là thread id (TID) dạng thập phân, ví dụ 6699
# 3. Đổi TID sang hex để khớp với nid trong thread dump
printf '%x\n' 6699        # → 1a2b
# 4. Lấy thread dump và tìm nid
jcmd <pid> Thread.print > td.txt
grep -A 30 'nid=0x1a2b' td.txt
```

Giải thích: `top -H` hiển thị từng thread thay vì từng process, nên bạn thấy thread nào đang chiếm CPU, kèm ID dạng thập phân. Thread dump lại ghi ID dưới dạng hex trong trường `nid`. Đổi sang hex rồi `grep` là tìm ra stack trace của đúng thread đó.

Thread ăn CPU có thể là:
- **Thread ứng dụng**: vòng lặp, regex, serialize JSON khổng lồ, tính toán nặng. Stack trace chỉ thẳng vào code.
- **Thread GC** (`GC Thread#0`, `G1 Conc#0`, `G1 Refine#0`): vấn đề nằm ở **bộ nhớ** (allocation rate cao, heap gần đầy, GC chạy liên tục), không phải ở logic code. Chuyển sang điều tra GC log và heap.
- **Thread JIT** (`C2 CompilerThread0`): thường chỉ xảy ra lúc khởi động; nếu kéo dài thì nghi deopt storm hoặc code cache.

Cách nhanh hơn: `async-profiler` (`asprof -d 30 -f flame.html <pid>`) tạo flame graph cho cả JVM trong 30 giây; hoặc Arthas `thread -n 5`; hoặc JFR + JMC (tab Method Profiling, Threads).

**Khi phỏng vấn, trả lời gọn như sau:** *"Thread dump cho biết trạng thái, stack trace và lock của mọi thread. Tôi luôn lấy 3 đến 5 dump cách nhau vài giây và tìm thread đứng yên cùng chỗ. Cần nhớ RUNNABLE trong socketRead là đang chờ mạng, còn thread chờ ReentrantLock hiện là WAITING chứ không phải BLOCKED. Deadlock Java được jstack tự báo; deadlock ở DB thì không. Các pattern hay gặp: nhiều thread chờ HikariPool.getConnection là cạn connection pool, nhiều thread BLOCKED cùng lock là contention. Để tìm thread ăn CPU tôi dùng `top -H`, đổi TID sang hex để khớp nid, hoặc dùng async-profiler; nếu thread nóng là thread GC thì vấn đề là bộ nhớ."*

---

## Phần 11: Phân tích heap dump

**Heap dump** là ảnh chụp toàn bộ object trong heap tại một thời điểm, kèm các reference giữa chúng. Nó là công cụ chính để tìm memory leak và hiểu "cái gì đang chiếm bộ nhớ".

### 11.1. Lấy heap dump

```bash
jcmd <pid> GC.heap_dump /dumps/heap.hprof          # chỉ live objects (kích hoạt full GC trước)
jcmd <pid> GC.heap_dump -all /dumps/heap-all.hprof # gồm cả object không reachable (Java 11+)
jmap -dump:live,format=b,file=/dumps/heap.hprof <pid>
# Tự động khi OOM
-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps
```

**Lưu ý khi lấy trên production**:
- Lấy dump gây **STW**: heap 8GB có thể dừng ứng dụng vài giây đến vài chục giây. Hãy rút instance khỏi load balancer trước.
- File dump lớn bằng phần heap đang dùng, nên phải đảm bảo đủ disk. Nén trước khi tải về; từ Java 15 có thể nén ngay khi dump với `jcmd <pid> GC.heap_dump -gz=1 ...`.
- Dump chứa **dữ liệu nhạy cảm** (password, token, thông tin khách hàng), phải tuân thủ chính sách bảo mật khi lưu trữ và chia sẻ.
- MAT cần nhiều RAM để mở dump lớn; chỉnh `-Xmx` trong file `MemoryAnalyzer.ini`.

### 11.2. Phân tích với Eclipse MAT

Quy trình phân tích thường đi theo các bước:

1. **Leak Suspects Report**: MAT tự đề xuất các nghi phạm, tức những object chiếm tỉ lệ lớn retained heap. Đây là điểm bắt đầu tốt.
2. **Histogram**: số lượng instance, shallow size và retained size theo từng class. Tìm class có số lượng bất thường, ví dụ 5 triệu `HashMap$Node`, 2 triệu `byte[]`, hay hàng triệu entity domain.
3. **Dominator Tree**: liệt kê object nào "thống trị" (giữ) nhiều bộ nhớ nhất. Object X "dominate" object Y nếu mọi đường từ GC root tới Y đều phải đi qua X, tức là thu hồi X thì Y cũng được thu hồi. Mở rộng cây để thấy cấu trúc bên trong.
4. **Path to GC Roots** (chọn exclude weak/soft/phantom references): chuỗi reference từ GC root tới object đang nghi ngờ. Bước này **cho biết ai đang giữ object**, và là bước quyết định để biết sửa code ở đâu.
5. **OQL** (Object Query Language): truy vấn kiểu SQL trên heap, ví dụ `SELECT * FROM java.lang.String s WHERE s.value.@length > 10000` để tìm các chuỗi rất dài.
6. **So sánh hai dump** (Compare Basket hoặc so histogram) để thấy class nào tăng giữa hai thời điểm.

**Ví dụ một chuỗi suy luận hoàn chỉnh**: Dominator Tree cho thấy một `org.apache.catalina.loader.ParallelWebappClassLoader` giữ 1,2GB. Path to GC Roots chỉ ra nó được giữ bởi một `ThreadLocalMap$Entry` trong thread `http-nio-8080-exec-3`, với value là `com.app.RequestContext`. Kết luận: có đoạn code set ThreadLocal trong filter mà không `remove()`, và vì value thuộc class của webapp nên giữ luôn cả classloader cũ sau redeploy. Sửa: thêm `remove()` trong `finally`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi lấy heap dump bằng `jcmd GC.heap_dump` hoặc tự động khi OOM, trên instance đã rút khỏi load balancer vì dump gây STW, và coi file dump là dữ liệu nhạy cảm. Trong MAT tôi bắt đầu bằng Leak Suspects, xem Histogram tìm class có số lượng bất thường, Dominator Tree tìm object giữ nhiều bộ nhớ nhất, rồi Path to GC Roots bỏ qua weak và soft reference để biết ai đang giữ nó. Nếu có hai dump cách nhau vài giờ thì so sánh để thấy class nào tăng đều."*

---

## Phần 12: Quy trình xử lý sự cố production

Đây là phần mà vòng senior hay hỏi nhất dưới dạng tình huống: "service bị X, bạn làm gì?". Interviewer không chỉ muốn nghe công cụ, mà muốn thấy bạn có **quy trình** rõ ràng.

### 12.0. Nguyên tắc chung

1. **Khôi phục dịch vụ trước, tìm nguyên nhân sau**, nhưng phải **thu thập bằng chứng trước khi restart** (thread dump, heap dump nếu khả thi, GC log, metrics). Restart là xóa sạch bằng chứng; nếu sự cố tái diễn bạn lại không biết gì.
2. **Xác định phạm vi**: một instance hay tất cả? Bắt đầu từ khi nào? Có trùng với lần deploy, thay đổi cấu hình, traffic tăng, job định kỳ, hay sự cố ở hạ nguồn không?
3. **Dùng dữ liệu theo thứ tự**: metrics (Prometheus/Grafana qua Micrometer), log, tracing, sau đó mới tới công cụ JVM.
4. **Thay đổi từng thứ một và xác minh**. Đổi ba thứ cùng lúc thì không biết cái nào có tác dụng.
5. **Viết postmortem** theo tinh thần không đổ lỗi (blameless): nguyên nhân gốc, làm sao phát hiện sớm hơn, hành động phòng ngừa.

### 12.1. CPU 100%

```
CPU cao
  │
  ├─ 1. Xác định process/instance (top, metrics container) — có bị CPU throttling không?
  │
  ├─ 2. Thread nào? top -H -p <pid> → TID → hex → thread dump (lấy 3–5 lần)
  │      hoặc async-profiler flame graph 30–60s / JFR
  │
  ├─ 3a. Thread GC chiếm CPU ──► vấn đề bộ nhớ: kiểm tra GC log, jstat -gcutil
  │        → heap gần đầy/full GC liên tục → xem quy trình memory leak (12.2)
  │        → allocation rate cao → tìm nơi cấp phát nhiều (JFR allocation, async-profiler -e alloc)
  │
  ├─ 3b. Thread ứng dụng ──► xem stack trace lặp lại ở đâu:
  │        - vòng lặp vô hạn / điều kiện dừng sai
  │        - regex catastrophic backtracking (ReDoS) với input xấu
  │        - thuật toán O(n²) với dữ liệu lớn bất thường
  │        - serialize/deserialize JSON lớn, log quá nhiều (string formatting)
  │        - HashMap dùng chung nhiều thread (Java 7: vòng lặp vô hạn)
  │        - spin lock / busy wait, retry không backoff
  │        - hashCode tệ
  │
  ├─ 3c. Thread JIT ──► khởi động, code cache đầy, deopt storm
  │
  └─ 4. Giảm thiểu: scale out, rate limit, tắt feature (feature flag), rollback deploy
        Sửa gốc + test tái hiện + thêm alert
```

Diễn giải bằng lời:
1. Đầu tiên xác định instance nào bị, và kiểm tra xem có phải CPU throttling của container không (khi đó "CPU 100%" là 100% của quota nhỏ).
2. Tìm thread nào đang nóng: dùng `top -H` kết hợp thread dump (Phần 10.5), hoặc chạy async-profiler 30–60 giây để có flame graph.
3. Phân loại theo loại thread nóng. Nếu là thread GC, vấn đề là bộ nhớ: xem GC log, nếu heap gần đầy thì theo quy trình memory leak, nếu allocation rate cao thì tìm code cấp phát nhiều. Nếu là thread ứng dụng, stack trace lặp lại sẽ chỉ ra code. Một ví dụ kinh điển là **ReDoS** (Regular expression Denial of Service): regex như `(a+)+$` gặp input dạng `"aaaa...ab"` khiến engine regex thử số khả năng tăng theo hàm mũ. Nếu là thread JIT thì xem lại khởi động, code cache, deopt.
4. Giảm thiểu ngay bằng scale out, rate limit, tắt tính năng qua feature flag, hoặc rollback. Sau đó sửa gốc, viết test tái hiện, thêm alert.

### 12.2. Memory leak / OOM

```
Heap tăng / OOM / GC liên tục
  │
  ├─ 1. Loại OOM nào? (heap space, Metaspace, native thread, direct buffer, OOMKilled 137) → Phần 10 file 01
  │
  ├─ 2. Xác nhận leak: heap SAU GC tăng dần theo thời gian (không phải chỉ heap tổng dao động)
  │
  ├─ 3. Thu thập: heap dump (tự động khi OOM hoặc jcmd), histogram định kỳ (jcmd GC.class_histogram),
  │      GC log, thời điểm bắt đầu (liên hệ deploy)
  │
  ├─ 4. Phân tích MAT: Leak Suspects → Dominator Tree → Path to GC Roots → so sánh 2 dump
  │
  ├─ 5. Nguyên nhân thường gặp: cache/static collection không giới hạn, ThreadLocal, listener,
  │      session lớn, query trả quá nhiều dòng (findAll), Hibernate persistence context lớn,
  │      metrics tag cardinality cao, hàng đợi không giới hạn, đọc cả file vào bộ nhớ
  │
  └─ 6. Giảm thiểu tạm: tăng heap, restart định kỳ, giới hạn kích thước request
        Sửa gốc → xác minh heap sau GC phẳng
```

Điểm mấu chốt ở bước 2: heap **tổng** luôn dao động lên xuống theo răng cưa, điều đó bình thường. Cái cần nhìn là **heap ngay sau GC** (đáy răng cưa). Nếu nó tăng dần theo thời gian thì mới là leak.

Với trường hợp **OOMKilled (exit 137) mà không có OOM Java**: vấn đề nằm ngoài heap. Kiểm tra non-heap bằng NMT (file 01, Phần 2.6), giảm `MaxRAMPercentage`, giới hạn direct memory và Metaspace, kiểm tra số thread.

### 12.3. Latency spike (response time tăng đột biến)

```
p99 latency tăng
  │
  ├─ 1. Phạm vi: mọi endpoint hay một endpoint? Mọi instance hay một? Tương quan với traffic?
  │
  ├─ 2. Distributed tracing: thời gian nằm ở đâu — app, DB, service khác, cache, queue?
  │
  ├─ 3. Nếu ở trong JVM:
  │      a. GC pause? → GC log/metric jvm.gc.pause đối chiếu thời điểm (Full GC, humongous, evacuation failure)
  │      b. Safepoint dài (time-to-safepoint)? → -Xlog:safepoint
  │      c. Lock contention? → thread dump (nhiều BLOCKED), JFR jdk.JavaMonitorEnter
  │      d. Thread pool cạn? → Tomcat threads busy = max, hàng đợi task dài
  │      e. Connection pool cạn? → HikariCP metrics: hikaricp.connections.pending, usage, timeout
  │      f. CPU throttling container? → cfs_throttled metrics
  │      g. Warm-up sau deploy/scale (JIT chưa xong)? → spike chỉ vài phút đầu
  │
  ├─ 4. Nếu ở hạ nguồn:
  │      - DB: slow query log, thiếu index, lock wait, N+1 query, plan thay đổi
  │      - Service khác chậm → thiếu timeout → thread kẹt → lan truyền (cascading failure)
  │
  └─ 5. Phòng ngừa: timeout ở mọi lời gọi ra ngoài, circuit breaker/bulkhead (Resilience4j),
        giới hạn pool hợp lý, cache, async/queue cho tác vụ chậm, chọn GC phù hợp (ZGC cho latency),
        load test định kỳ, alert theo p99 và saturation
```

Điều quan trọng nhất ở đây là **dùng distributed tracing để khoanh vùng trước**: thời gian bị tiêu ở đâu, trong JVM hay ở hạ nguồn. Nếu không có tracing, bạn sẽ đoán mò. Một hiện tượng nguy hiểm cần nhắc khi phỏng vấn là **cascading failure** (lỗi lan truyền): service B chậm, service A gọi B mà không có timeout nên thread của A kẹt dần, A cạn thread và cũng chậm theo, kéo theo service gọi A... Phòng ngừa bằng timeout ở mọi lời gọi ra ngoài, **circuit breaker** (ngắt mạch: khi B lỗi nhiều, A ngừng gọi B một thời gian và trả lỗi ngay) và **bulkhead** (vách ngăn: giới hạn số thread được dùng để gọi B, để B chậm không chiếm hết thread của A).

### 12.4. Ứng dụng "treo" (không phản hồi nhưng CPU thấp)

CPU thấp mà không phản hồi nghĩa là các thread đang **chờ** cái gì đó. Lấy thread dump để xem tất cả request thread đang `WAITING`/`BLOCKED` ở đâu:
- **Deadlock**: jstack báo "Found one Java-level deadlock".
- **Chờ connection pool (Hikari)**: tìm xem ai đang giữ connection. Có thread khác đang `socketRead` chờ DB rất lâu không? Có transaction đang mở trong khi gọi HTTP không?
- **Chờ hạ nguồn không có timeout**: thread đứng mãi ở `socketRead0`. Lưu ý `RestTemplate` / `HttpURLConnection` mặc định **không có timeout** (chờ vô hạn), nên luôn phải cấu hình timeout.
- **Chờ lock phân tán hoặc khóa DB**.

Ngoài ra kiểm tra cạn tài nguyên hệ thống: file descriptor (`Too many open files`), disk đầy (log không ghi được, thread kẹt khi ghi log đồng bộ), DNS.

### 12.5. Bảng tóm tắt "triệu chứng → công cụ đầu tiên"

| Triệu chứng | Công cụ đầu tiên |
|---|---|
| CPU cao | `top -H`, thread dump, async-profiler, JFR |
| Heap tăng / OOM | GC log, `jstat -gcutil`, heap dump + MAT |
| RSS lớn hơn heap, OOMKilled | NMT `jcmd VM.native_memory`, đếm thread |
| Latency spike | Tracing (APM), GC log, thread dump, metric của các pool |
| Treo | Thread dump nhiều lần |
| Metaspace tăng | `jcmd VM.classloader_stats`, `-Xlog:class+load` |
| JVM crash (process biến mất, có `hs_err_pid*.log`) | Đọc `hs_err` (native frame, thư viện JNI, hết RAM), core dump + `jhsdb` |
| Khởi động chậm | `-Xlog:class+load`, Spring Boot `ApplicationStartup` (`BufferingApplicationStartup`), JFR |

**Khi phỏng vấn, trả lời gọn như sau:** *"Nguyên tắc của tôi là khôi phục dịch vụ trước nhưng luôn thu thập thread dump, heap dump nếu được, GC log và metrics trước khi restart. Sau đó khoanh phạm vi: một hay mọi instance, bắt đầu khi nào, có trùng deploy không. CPU cao thì tìm thread nóng bằng top -H hoặc async-profiler, phân biệt thread GC với thread ứng dụng. Memory thì xem heap sau GC có tăng dần không rồi phân tích heap dump. Latency thì dùng tracing để biết thời gian nằm trong JVM hay ở hạ nguồn, rồi kiểm tra GC pause, pool cạn, throttling. Treo mà CPU thấp thì thread dump để xem đang chờ gì. Cuối cùng là sửa gốc, thêm alert và viết postmortem."*

---

## Góc nhìn từ .NET

| Java / JVM | .NET | Ghi chú |
|---|---|---|
| ClassLoader | AssemblyLoadContext (.NET Core) / AppDomain (.NET Framework) | ALC collectible tương tự classloader có thể unload |
| Parent delegation | Default ALC + các sự kiện resolving | .NET không có mô hình delegation chặt như Java |
| Class nạp lười, `<clinit>` | Type nạp lười, static constructor (`.cctor`) | `beforefieldinit` trong .NET cho phép chạy static init sớm hơn; Java đặc tả chính xác thời điểm |
| `ExceptionInInitializerError` rồi `NoClassDefFoundError` | `TypeInitializationException` (lặp lại mỗi lần truy cập) | |
| Fat jar, classpath | Assembly, `deps.json`, NuGet | Xung đột version: Java ném `NoSuchMethodError`; .NET ném `FileLoadException`/`MissingMethodException` |
| Interpreter + JIT C1/C2 tiered | Tier0 (JIT nhanh, không có interpreter) + Tier1, OSR (.NET 7) | .NET không có interpreter (trừ một số nền tảng) |
| Tối ưu theo profile, có đặt cược | Dynamic PGO (.NET 8 bật mặc định) | Cùng ý tưởng |
| CDS / AppCDS | ReadyToRun (R2R) | Giảm chi phí lúc khởi động |
| GraalVM Native Image | Native AOT | Cả hai đều gặp vấn đề với reflection |
| JMH | BenchmarkDotNet | |
| `-Xmx`, `-XX:...` flags | `runtimeconfig.json`, biến môi trường `DOTNET_*` | |
| `jcmd`, `jstack`, `jmap` | `dotnet-dump`, `dotnet-stack`, `dotnet-gcdump` | |
| `jstat` | `dotnet-counters` | |
| JFR + JMC | EventPipe + `dotnet-trace` + PerfView / Visual Studio profiler | |
| async-profiler flame graph | `dotnet-trace` → speedscope, PerfView | |
| Eclipse MAT | Visual Studio memory analysis, dotMemory, PerfView | |
| Thread dump (text) | `dotnet-dump analyze` → `clrstack -all`, `syncblk` | Thread dump của Java đọc trực tiếp dễ hơn |
| Spring Boot Actuator | ASP.NET Core Health Checks + `dotnet-monitor` | |

**Khác biệt 1: class loading tường minh hơn.** Trong .NET hiếm khi bạn phải nghĩ về việc assembly được nạp bởi ai. Trong Java, classloader là khái niệm bạn sẽ gặp thường xuyên: DevTools với hai classloader, fat jar của Spring Boot, Tomcat với mỗi webapp một loader. Lỗi "X cannot be cast to X" gần như không có tương đương phổ biến bên .NET Core.

**Khác biệt 2: có interpreter.** .NET luôn JIT (Tier0 đã là mã máy, chỉ tối ưu ít). Java bắt đầu bằng interpreter, nên giai đoạn warm-up của Java rõ rệt hơn. Đây là lý do readiness probe và warm-up được nhấn mạnh nhiều trong thế giới Java.

**Khác biệt 3: hệ sinh thái công cụ chẩn đoán.** Thread dump của Java là văn bản thuần, lấy bằng một lệnh và đọc ngay được, không cần công cụ phân tích dump như `dotnet-dump analyze`. JFR tương đương EventPipe nhưng được dùng phổ biến hơn ở chế độ bật liên tục trên production.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Các giai đoạn của class loading là gì?**
<details><summary>Đáp án</summary>

Ba giai đoạn: Loading, Linking (gồm Verification, Preparation, Resolution) và Initialization.

Loading đọc bytecode, tạo cấu trúc trong Metaspace và object `Class`. Verification kiểm tra bytecode hợp lệ và an toàn. Preparation cấp chỗ cho static field và gán giá trị mặc định. Resolution thay symbolic reference bằng direct reference, thường làm lười. Initialization chạy `<clinit>`: static block và phép gán static field theo thứ tự trong source. Xem Phần 1.

**Điểm cộng**: phân biệt giá trị mặc định ở Preparation với giá trị thật ở Initialization; biết compile-time constant được gán ngay; biết `NoSuchMethodError` phát sinh ở Resolution khi xung đột phiên bản dependency.

</details>

**Q2. Parent delegation model là gì? Tại sao cần?**
<details><summary>Đáp án</summary>

Classloader luôn ủy quyền cho classloader cha nạp trước, chỉ tự nạp khi cha không tìm thấy.

Thứ tự hỏi là Application, rồi Platform, rồi Bootstrap; kết quả tìm từ trên xuống. Lợi ích: bảo mật (không thay được class lõi như `java.lang.String` bằng class giả trong classpath), tránh nạp trùng một class, và nhất quán kiểu trong toàn ứng dụng. Xem Phần 2.2.

**Điểm cộng**: nói được các trường hợp delegation bị phá có chủ đích (Tomcat, SPI/TCCL) và việc JVM cấm định nghĩa class trong package `java.*`.

</details>

**Q3. Kể tên các classloader có sẵn trong Java.**
<details><summary>Đáp án</summary>

Bootstrap, Platform (Java 9+, thay Extension của Java 8) và Application/System.

Bootstrap là native, nạp module lõi, và `getClassLoader()` trả `null` với class của nó. Platform nạp module platform như `java.sql`. Application nạp classpath của ứng dụng. Ngoài ra có các custom classloader như `WebappClassLoader` của Tomcat, `LaunchedClassLoader` của Spring Boot, `RestartClassLoader` của DevTools.

**Điểm cộng**: biết cơ chế `jre/lib/ext` đã bị gỡ ở Java 9.

</details>

**Q4. JIT compiler là gì? Vì sao Java cần cả interpreter và JIT?**
<details><summary>Đáp án</summary>

JIT biên dịch method nóng thành mã máy lúc runtime; Java dùng cả hai để cân bằng giữa khởi động nhanh và hiệu năng đỉnh.

Interpreter cho phép chạy ngay và thu thập profile (số lần gọi, kiểu thực tế tại call site, nhánh hay chạy). JIT dùng profile đó để tối ưu mạnh tay: inlining, devirtualization theo kiểu thực tế, bỏ nhánh hiếm. Đây là điều mà compiler AOT tĩnh khó làm vì không biết dữ liệu thực tế. Xem Phần 3.

**Điểm cộng**: nhắc đến speculative optimization và deoptimization khi giả định sai.

</details>

**Q5. `-Xms` và `-Xmx` là gì? Có nên đặt bằng nhau?**
<details><summary>Đáp án</summary>

`-Xms` là heap ban đầu, `-Xmx` là heap tối đa; trên server thường nên đặt bằng nhau.

Đặt bằng nhau tránh chi phí mở rộng/thu hẹp heap (có thể kèm full GC), làm hành vi dễ dự đoán, và lộ vấn đề thiếu RAM ngay khi khởi động thay vì giữa giờ cao điểm. Trong container nên dùng `-XX:MaxRAMPercentage` và `InitialRAMPercentage` thay cho giá trị tuyệt đối.

**Điểm cộng**: biết heap mặc định trong container chỉ 25% RAM nếu không cấu hình.

</details>

**Q6. Làm sao lấy thread dump và heap dump?**
<details><summary>Đáp án</summary>

Thread dump bằng `jcmd <pid> Thread.print` hoặc `jstack -l <pid>`; heap dump bằng `jcmd <pid> GC.heap_dump file.hprof` hoặc tự động khi OOM.

Các cách khác cho thread dump: `kill -3 <pid>` (in ra stdout của JVM), VisualVM, `/actuator/threaddump`. Cho heap dump: `jmap -dump:live,format=b,file=... <pid>`, `-XX:+HeapDumpOnOutOfMemoryError`, `/actuator/heapdump`.

**Điểm cộng**: biết heap dump gây STW và chứa dữ liệu nhạy cảm, thread dump thì nên lấy nhiều lần.

</details>

**Q7. Các trạng thái của thread trong thread dump?**
<details><summary>Đáp án</summary>

NEW, RUNNABLE, BLOCKED, WAITING, TIMED_WAITING, TERMINATED.

RUNNABLE gồm cả lúc đang chờ I/O ở tầng native. BLOCKED là chờ vào monitor `synchronized`. WAITING là chờ vô thời hạn (`wait`, `join`, `park`). TIMED_WAITING là chờ có thời hạn (`sleep`, `wait(timeout)`, `parkNanos`). Xem Phần 10.2.

**Điểm cộng**: biết RUNNABLE trong `socketRead0` thực chất đang chờ mạng, và thread chờ `ReentrantLock` hiện là WAITING (parking) chứ không phải BLOCKED.

</details>

**Q8. JFR là gì? Có dùng được trên production không?**
<details><summary>Đáp án</summary>

JFR (Java Flight Recorder) là bộ ghi sự kiện tích hợp trong JVM, và dùng được trên production vì overhead chỉ khoảng 1–2%.

Nó ghi CPU sampling, allocation, GC, lock, I/O, exception, class loading, safepoint, JIT. Có thể bật liên tục ở chế độ vòng (giữ vài giờ gần nhất) rồi dump khi có sự cố. Miễn phí trong OpenJDK từ Java 11. Phân tích bằng JDK Mission Control. Xem Phần 9.2.

**Điểm cộng**: biết cách bật lúc khởi động (`-XX:StartFlightRecording`) và cho process đang chạy (`jcmd JFR.start`).

</details>

**Q9. Khi nào class được initialize?**
<details><summary>Đáp án</summary>

Khi có active use: `new`, gọi static method, truy cập static field không phải hằng compile-time, `Class.forName` (mặc định), initialize subclass, hoặc là class chứa `main`.

Không initialize khi: truy cập static field của class cha qua subclass (chỉ cha được init), dùng hằng compile-time (đã được inline), tạo mảng kiểu đó, lấy `X.class`, hoặc `Class.forName(name, false, loader)`. Xem ví dụ ở Phần 1.4.

**Điểm cộng**: giải thích được vì sao hằng compile-time không kích hoạt init (compiler đã chép giá trị vào class dùng nó).

</details>

**Q10. GC log bật thế nào ở Java 17?**
<details><summary>Đáp án</summary>

Dùng unified logging: `-Xlog:gc*:file=gc.log:time,uptime,level,tags:filecount=5,filesize=20m`.

Các flag của Java 8 như `-XX:+PrintGCDetails`, `-Xloggc` đã bị thay thế; dùng trên Java 9+ sẽ bị cảnh báo hoặc lỗi không khởi động được. Thêm tag `safepoint` để thấy thời gian dừng ở safepoint. Xem Phần 8.

**Điểm cộng**: nhớ được vài cặp chuyển đổi (PrintGCDetails thành `gc*`, PrintTenuringDistribution thành `gc+age=trace`).

</details>

### Trung cấp

**Q11. Khi nào parent delegation bị phá vỡ? Cho ví dụ.**
<details><summary>Đáp án</summary>

Khi cần cô lập, nạp lại class, hoặc cho phép code ở loader cha truy cập class ở loader con.

Ví dụ: `WebappClassLoader` của Tomcat tìm trong webapp trước để mỗi app dùng phiên bản thư viện riêng; SPI như JDBC, JNDI dùng Thread Context ClassLoader để code JDK nạp được driver nằm trong classpath ứng dụng; OSGi với mô hình mạng lưới; hot reload (DevTools tạo classloader mới); fat jar của Spring Boot đọc jar lồng nhau. Xem Phần 2.4.

**Điểm cộng**: giải thích được vấn đề "cha không nhìn xuống được con" mà TCCL giải quyết.

</details>

**Q12. Vì sao có lỗi `ClassCastException: com.app.User cannot be cast to com.app.User`?**
<details><summary>Đáp án</summary>

Vì hai class cùng tên nhưng được định nghĩa bởi hai classloader khác nhau, nên JVM coi là hai kiểu khác nhau.

Hay gặp với Spring DevTools: code của bạn nằm trong `RestartClassLoader`, thư viện nằm trong base classloader; nếu thư viện cache hoặc deserialize ra object `User` bằng loader của nó, object đó không ép được sang `User` của bạn. Cũng gặp ở app server nhiều webapp và hệ thống plugin. Cách xử lý: cấu hình DevTools để đưa thư viện liên quan vào restart classloader (`restart.include`/`restart.exclude` trong `spring-devtools.properties`), tắt DevTools để xác nhận nguyên nhân, đảm bảo class dùng chung được nạp bởi loader cha. Xem Phần 2.3.

**Điểm cộng**: đọc được message lỗi để nhận ra hai loader khác nhau.

</details>

**Q13. Tiered compilation là gì?**
<details><summary>Đáp án</summary>

Là cơ chế kết hợp interpreter, C1 và C2 qua 5 level để vừa nhanh có mã máy vừa đạt tối ưu sâu.

Level 0 là interpreter; level 1–3 là C1 với mức profiling khác nhau; level 4 là C2. Method nóng thường đi 0, 3, 4: C1 sớm cho mã máy nhanh kèm profiling, rồi C2 tối ưu sâu dựa trên profile khi method đủ nóng. Mặc định từ Java 8. Xem Phần 3.4.

**Điểm cộng**: biết xem bằng `-XX:+PrintCompilation`, và biết OSR (ký hiệu `%`).

</details>

**Q14. Inlining là gì và vì sao quan trọng?**
<details><summary>Đáp án</summary>

Inlining là thay lời gọi method bằng thân method; nó quan trọng vì mở đường cho hầu hết các tối ưu khác.

Ngoài bỏ chi phí gọi, inlining giúp JIT thấy toàn cảnh để làm escape analysis, constant folding, dead code elimination. Giới hạn theo kích thước bytecode (`MaxInlineSize=35`, `FreqInlineSize=325`) và độ sâu. Call site megamorphic (từ 3 kiểu runtime) không inline được. Hệ quả: viết method nhỏ, ít đa hình ở hot path. Xem Phần 4.1.

**Điểm cộng**: liên hệ với devirtualization và monomorphic/bimorphic/megamorphic.

</details>

**Q15. Deoptimization là gì?**
<details><summary>Đáp án</summary>

Là khi JVM bỏ mã máy đã biên dịch và quay về interpreter vì giả định tối ưu của JIT không còn đúng.

Tình huống: class mới được nạp phá vỡ kết quả CHA, nhánh hiếm bỗng được chạy, kiểu tại call site thay đổi. Sau đó method có thể được biên dịch lại với profile mới. Deopt liên tục gây chậm và tốn CPU. Quan sát bằng `-XX:+PrintCompilation` (dòng "made not entrant") hoặc event JFR `jdk.Deoptimization`. Xem Phần 3.6.

**Điểm cộng**: giải thích vai trò của uncommon trap.

</details>

**Q16. Tại sao benchmark Java bằng `System.nanoTime()` quanh vòng lặp không đáng tin? Dùng gì?**
<details><summary>Đáp án</summary>

Vì warm-up, OSR, dead code elimination và GC làm sai lệch kết quả; nên dùng JMH.

Lần đầu code chạy bằng interpreter; OSR thay code giữa chừng; nếu kết quả không được dùng thì JIT xóa luôn code cần đo; constant folding có thể tính sẵn kết quả; GC chen giữa; profile từ phép đo trước ảnh hưởng phép đo sau. JMH có warm-up iteration, fork JVM riêng, `Blackhole.consume`, `@State`, và thống kê sai số. Xem Phần 3.8.

**Điểm cộng**: biết bỏ `Blackhole` thường dẫn tới kết quả "0 ns".

</details>

**Q17. JVM chạy trong Docker cần lưu ý gì?**
<details><summary>Đáp án</summary>

Cần JDK nhận biết cgroup, đặt heap theo phần trăm có headroom, chú ý số CPU và throttling, và chuẩn bị sẵn công cụ chẩn đoán.

Cụ thể: JDK đủ mới để nhận cgroup (từ 8u191/10; cgroup v2 từ 15 hoặc 11.0.16); dùng `MaxRAMPercentage` chừa chỗ cho non-heap để tránh OOMKilled; số CPU JVM thấy quyết định thread GC, ForkJoinPool và lựa chọn GC (dưới 2 CPU thì Serial); CPU limit thấp gây throttling; image JRE có thể thiếu `jcmd`; ghi heap dump vào volume; graceful shutdown; readiness sau warm-up. Xem Phần 7.

**Điểm cộng**: biết từ JDK 19 JVM không còn dùng CPU shares (request) để tính số CPU.

</details>

**Q18. Cách phát hiện deadlock trong Java?**
<details><summary>Đáp án</summary>

Lấy thread dump: `jstack`/`jcmd Thread.print` tự in "Found one Java-level deadlock" cho cả monitor và `ReentrantLock`.

Cũng có thể dùng `ThreadMXBean.findDeadlockedThreads()` trong code, hoặc JMC/VisualVM. Phòng tránh: lấy lock theo thứ tự nhất quán, dùng `tryLock(timeout)`, thu hẹp phạm vi lock, không gọi code lạ (callback, I/O) khi đang giữ lock. Xem Phần 10.3.

**Điểm cộng**: biết deadlock ở DB không hiện như deadlock Java trong thread dump, và deadlock khởi tạo class cũng không được báo.

</details>

**Q19. `NoSuchMethodError` lúc runtime dù compile thành công. Nguyên nhân và cách điều tra?**
<details><summary>Đáp án</summary>

Nguyên nhân là xung đột phiên bản dependency: compile với version có method đó, nhưng runtime classpath lại có version không có.

Thường do transitive dependency: Maven chọn theo "nearest wins" (bản gần gốc cây nhất), Gradle chọn "highest wins" (bản cao nhất). Điều tra: `mvn dependency:tree -Dverbose` hoặc `gradle dependencyInsight --dependency xxx`; `-Xlog:class+load` (hoặc `-verbose:class`) để xem class được nạp từ jar nào; `X.class.getProtectionDomain().getCodeSource()` trong code. Sửa: dùng BOM của Spring Boot để quản lý version, khai báo exclusion, `dependencyManagement`, bật Maven Enforcer với rule `dependencyConvergence`. Xem Phần 1.3.

**Điểm cộng**: giải thích lỗi xảy ra ở Resolution nên chỉ bung ra khi tới đúng dòng gọi lần đầu.

</details>

**Q20. JFR khác async-profiler thế nào?**
<details><summary>Đáp án</summary>

JFR tích hợp sẵn trong JVM và ghi rất nhiều loại sự kiện, bật liên tục được; async-profiler là công cụ ngoài chuyên profile CPU/allocation/lock với flame graph và không bị safepoint bias.

JFR ghi GC, lock, I/O, exception, allocation, CPU sampling, phân tích bằng JMC. async-profiler (Linux/macOS) dùng `perf_events` kết hợp `AsyncGetCallTrace`, thấy được cả frame native và kernel, xuất flame graph trực quan, mạnh cho điều tra theo yêu cầu. Thực tế thường dùng cả hai.

**Điểm cộng**: giải thích safepoint bias là gì.

</details>

### Senior

**Q21. Service production CPU 100%. Mô tả từng bước bạn làm.**
<details><summary>Đáp án</summary>

Khoanh phạm vi, thu thập bằng chứng để tìm thread nóng, phân loại thread đó là GC, ứng dụng hay JIT, giảm thiểu, rồi sửa gốc.

1. Xác nhận phạm vi (một hay mọi instance), thời điểm bắt đầu, liên quan deploy hay traffic; kiểm tra có bị CPU throttling không.
2. Thu thập trước khi restart: `top -H -p <pid>` lấy TID nóng, `printf '%x'` đổi sang hex, khớp với `nid` trong 3–5 thread dump; hoặc chạy async-profiler/JFR 30–60 giây.
3. Phân loại: thread GC nóng thì vấn đề là bộ nhớ (xem GC log, heap); thread ứng dụng thì stack trace lặp lại chỉ ra code (regex ReDoS, vòng lặp vô hạn, O(n²), JSON khổng lồ, `HashMap` dùng chung); thread compiler thì là JIT.
4. Giảm thiểu: rollback, scale out, rate limit, feature flag, cô lập một instance để giữ bằng chứng.
5. Sửa gốc, viết test tái hiện, thêm alert và dashboard, viết postmortem.

Xem Phần 12.1.

**Điểm cộng**: nêu cụ thể lệnh, biết phân biệt thread GC với thread ứng dụng, nhấn mạnh thu thập bằng chứng trước khi restart.

</details>

**Q22. Sau khi deploy phiên bản mới, p99 latency tăng từ 100ms lên 2s nhưng CPU và memory bình thường. Điều tra thế nào?**
<details><summary>Đáp án</summary>

CPU và memory bình thường gợi ý thread đang **chờ** (I/O, lock, pool) chứ không phải đang tính toán; tôi tìm xem chúng chờ cái gì.

1. Tracing: span nào chậm, DB hay HTTP client?
2. Lấy thread dump nhiều lần: thread ở `HikariPool.getConnection` (cạn pool, có thể code mới giữ connection lâu, gọi HTTP trong `@Transactional`, open-in-view), ở `socketRead0` (query mới chậm, thiếu index, N+1), hay BLOCKED trên một lock mới thêm (`synchronized` bao quanh I/O)?
3. Xem metric HikariCP (pending, active, timeout), Tomcat threads busy, slow query log của DB, so sánh query plan.
4. Kiểm tra thay đổi cấu hình: timeout, pool size, log level DEBUG (ghi log đồng bộ chậm).
5. Rollback để xác nhận nguyên nhân nằm ở bản deploy, rồi sửa.

**Điểm cộng**: lập luận từ triệu chứng (CPU thấp nghĩa là chờ) trước khi chọn công cụ.

</details>

**Q23. Giải thích vì sao ứng dụng Java chậm trong vài phút đầu sau khi khởi động và cách giảm thiểu trên Kubernetes.**
<details><summary>Đáp án</summary>

Vì class nạp lười, code còn chạy bằng interpreter chờ JIT, và các cache, pool còn lạnh; giảm thiểu bằng warm-up trước khi nhận traffic và các kỹ thuật khởi động nhanh.

Nguyên nhân chi tiết: class được nạp khi dùng lần đầu; C2 cần hàng nghìn lần gọi mới biên dịch; cache trống (metadata của Hibernate, cache ứng dụng), connection pool chưa đầy; bean lazy khởi tạo lần đầu.

Giảm thiểu: readiness probe chỉ báo sẵn sàng sau khi warm-up (gửi request mẫu qua endpoint nội bộ hoặc trong `ApplicationRunner`); đặt min-idle cho connection pool; warm-up cache; AppCDS/AOT cache; CRaC; GraalVM Native Image (đổi lấy throughput đỉnh); slow-start ở load balancer hoặc Istio; không đặt CPU limit quá thấp (JIT cần nhiều CPU lúc khởi động); rolling update từ từ. Xem Phần 3.8 và Phần 5.

**Điểm cộng**: nhắc tới nguy cơ timeout dây chuyền khi pod nhận traffic quá sớm.

</details>

**Q24. Pod bị throttle CPU và latency tăng mặc dù CPU trung bình chỉ 40%. Giải thích.**
<details><summary>Đáp án</summary>

Vì CFS quota tính theo chu kỳ 100ms và cộng dồn trên mọi thread; một đợt bùng nổ ngắn có thể tiêu hết quota và làm cả process bị dừng phần còn lại của chu kỳ.

Limit 1 CPU nghĩa là 100ms CPU mỗi chu kỳ 100ms. Khi JVM chạy GC với 8 thread song song, quota hết sau khoảng 12ms, toàn bộ process bị dừng khoảng 88ms còn lại, gây latency spike, trong khi CPU trung bình theo phút vẫn thấp. Xử lý: tăng hoặc bỏ CPU limit (giữ request); đặt `-XX:ActiveProcessorCount` khớp limit để giảm số thread GC; giảm `ParallelGCThreads`/`ConcGCThreads`; theo dõi metric `cfs_throttled`. Xem Phần 7.3.

**Điểm cộng**: giải thích được vì sao metric trung bình che giấu vấn đề.

</details>

**Q25. Thread dump cho thấy 200 thread Tomcat đều `WAITING` tại `HikariPool.getConnection`. Nguyên nhân có thể và cách xử lý?**
<details><summary>Đáp án</summary>

Connection pool đã cạn (mặc định Hikari `maximumPoolSize=10`); câu hỏi then chốt là ai đang giữ các connection đó.

Tìm những thread **không** chờ pool: có thể đang `socketRead` chờ query chậm, đang gọi HTTP sang service khác **bên trong** `@Transactional` (giữ connection trong lúc chờ mạng), hoặc có connection leak (lấy connection thủ công mà không đóng). Ngoài ra `spring.jpa.open-in-view=true` (mặc định) giữ connection suốt cả request khi có lazy loading trong view.

Xử lý: bật `leakDetectionThreshold`; theo dõi `hikaricp.connections.active/pending`; rút ngắn transaction (không gọi I/O ngoài trong transaction); tắt open-in-view; tối ưu query; đặt `connectionTimeout` hợp lý để fail fast; cân nhắc tăng pool nhưng không vô hạn vì DB có giới hạn connection (công thức tham khảo của HikariCP: connections ≈ (core_count × 2) + effective_spindle_count).

**Điểm cộng**: biết tăng pool size thường không phải giải pháp đúng.

</details>

**Q26. Metaspace tăng liên tục trong ứng dụng Spring Boot (không redeploy). Có thể là gì?**
<details><summary>Đáp án</summary>

Gần như chắc chắn là có code sinh class động liên tục mà không cache.

Các nguồn hay gặp: tạo proxy mới (CGLIB/ByteBuddy/JDK Proxy) cho mỗi request; `GroovyShell` hoặc script engine biên dịch script mỗi lần; serializer tạo class mới cho mỗi kiểu động; lambda sinh qua `LambdaMetafactory` từ `MethodHandles` động; thư viện expression (SpEL compiled mode, OGNL) với biểu thức khác nhau mỗi lần; ORM tạo proxy mới.

Điều tra: `jstat -class` (số loaded tăng mà unloaded không tăng); `jcmd VM.classloader_stats`; `-Xlog:class+load` để xem tên class sinh động (`$$EnhancerBySpringCGLIB$$`, `$Proxy`, `GeneratedMethodAccessor`); heap dump xem classloader. Sửa: cache proxy và script đã biên dịch, đặt `MaxMetaspaceSize` để lỗi lộ sớm.

**Điểm cộng**: phân biệt với classloader leak do redeploy.

</details>

**Q27. Bạn sẽ thiết lập những gì sẵn từ đầu để dễ troubleshoot JVM trên production?**
<details><summary>Đáp án</summary>

Các flag chẩn đoán, observability đầy đủ, công cụ sẵn sàng và runbook, vì bằng chứng chỉ có nếu đã chuẩn bị trước sự cố.

- Flag: GC log xoay vòng, `HeapDumpOnOutOfMemoryError` với path vào volume, `ExitOnOutOfMemoryError`, JFR chạy liên tục (ring buffer với `maxage`), NMT summary nếu chấp nhận overhead, `ErrorFile`.
- Observability: Micrometer + Prometheus/Grafana (heap/non-heap, GC pause, số thread và trạng thái, Hikari, Tomcat, CPU throttling), distributed tracing (OpenTelemetry), log có trace id (MDC), alert theo p99, error rate, saturation.
- Actuator được bảo vệ (threaddump, heapdump, metrics) qua cổng quản trị riêng.
- Image có công cụ chẩn đoán hoặc quy trình `kubectl debug`; runbook cho CPU cao, OOM, treo.
- Đặt tên thread pool có ý nghĩa; timeout ở mọi lời gọi ra ngoài.
- Load test và chaos test định kỳ.

**Điểm cộng**: nhấn mạnh "observability phải có trước sự cố".

</details>

**Q28. Ứng dụng JVM crash đột ngột, để lại file `hs_err_pid12345.log`. Bạn đọc file này thế nào?**
<details><summary>Đáp án</summary>

File `hs_err` được tạo khi JVM crash ở tầng native; tôi đọc loại lỗi, "problematic frame" để biết code nào gây crash, rồi xem thông tin bộ nhớ và môi trường.

1. Phần đầu: loại lỗi (`SIGSEGV`, `EXCEPTION_ACCESS_VIOLATION`, hoặc `Out of Memory Error ... native memory allocation (mmap) failed`) và phiên bản JVM.
2. **Problematic frame**: `C [libxyz.so+0x...]` là thư viện native/JNI, nghi phạm hàng đầu; `V [libjvm.so...]` là bug của JVM, nên nâng JDK; `J` là mã do JIT sinh, có thể là bug compiler, tạm thời loại trừ method đó bằng `-XX:CompileCommand=exclude,...`.
3. Stack của thread gây crash, danh sách thread, thông tin heap, memory map, tham số dòng lệnh, thông tin OS/container (RAM, swap, ulimit).

Nguyên nhân hay gặp: thư viện native/JNI lỗi, dùng `Unsafe` hoặc off-heap sai, hết native memory/swap, bug của JDK cũ (nâng patch release), lỗi phần cứng. Bật core dump (`ulimit -c unlimited`) để phân tích sâu với `jhsdb` hoặc gdb.

**Điểm cộng**: biết phân biệt các ký hiệu C, V, J trong problematic frame.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Static block chạy khi class được load."**
   - *Vì sao sai*: load và initialize là hai bước khác nhau. `Class.forName(name, false, loader)` nạp class mà không chạy static block.
   - *Trả lời đúng*: "Static block chạy khi class được initialize, tức là lần active use đầu tiên."

2. **"Đọc một `static final` thì class được initialize."**
   - *Vì sao sai*: nếu đó là hằng compile-time, giá trị đã được compiler chép vào class dùng nó, nên lúc chạy không chạm tới class khai báo.
   - *Trả lời đúng*: "Hằng compile-time không kích hoạt init vì đã được inline lúc compile."

3. **"Bootstrap classloader là một class Java."**
   - *Vì sao sai*: nó được viết bằng native code bên trong JVM.
   - *Trả lời đúng*: "Bootstrap là native, nên `getClassLoader()` trả `null` với class lõi."

4. **Nói về "Extension classloader" ở Java 9+.**
   - *Vì sao sai*: đã được thay bằng Platform classloader, thư mục `jre/lib/ext` không còn.
   - *Trả lời đúng*: "Từ Java 9 là Platform classloader."

5. **Override `loadClass` khi viết custom classloader.**
   - *Vì sao sai*: phá parent delegation không cần thiết, có thể nạp trùng class lõi hoặc gây lỗi kiểu.
   - *Trả lời đúng*: "Override `findClass` để giữ delegation, chỉ override `loadClass` khi thực sự cần child-first như Tomcat."

6. **Dùng flag GC log của Java 8 trên Java 17.**
   - *Vì sao sai*: flag đã bị gỡ, JVM báo `Unrecognized VM option` và không khởi động.
   - *Trả lời đúng*: "Dùng `-Xlog:gc*` của unified logging."

7. **Kết luận từ một thread dump duy nhất.**
   - *Vì sao sai*: một dump chỉ là ảnh chụp, thread đang chờ I/O một khoảnh khắc là bình thường.
   - *Trả lời đúng*: "Lấy 3–5 dump cách nhau vài giây, chỉ thread đứng yên cùng chỗ mới đáng nghi."

8. **"Thread `RUNNABLE` nghĩa là đang dùng CPU."**
   - *Vì sao sai*: RUNNABLE bao gồm cả lúc blocking I/O native, ví dụ chờ socket.
   - *Trả lời đúng*: "RUNNABLE trong `socketRead0` là đang chờ mạng; muốn biết CPU phải xem `top -H` hoặc profiler."

9. **Lấy heap dump trên instance đang phục vụ traffic.**
   - *Vì sao sai*: dump gây STW dài, người dùng bị ảnh hưởng.
   - *Trả lời đúng*: "Rút instance khỏi load balancer trước khi dump."

10. **Dùng `jmap -histo:live` hoặc `GC.class_histogram` thoải mái trên production.**
    - *Vì sao sai*: cả hai kích hoạt full GC để đếm live objects.
    - *Trả lời đúng*: "Biết rằng chúng gây full GC và cân nhắc thời điểm chạy."

11. **Restart ngay khi có sự cố.**
    - *Vì sao sai*: mất hết bằng chứng; follow-up thường gặp là "Bạn thu thập gì trước khi restart?".
    - *Trả lời đúng*: "Thu thập thread dump, heap dump nếu được, GC log, metrics, rồi mới restart."

12. **Tăng heap để "sửa" memory leak.**
    - *Vì sao sai*: chỉ trì hoãn thời điểm OOM.
    - *Trả lời đúng*: "Tăng heap chỉ là giảm thiểu tạm thời, phải tìm nguyên nhân bằng heap dump."

13. **Đặt CPU limit thấp cho JVM.**
    - *Vì sao sai*: gây throttling, JIT chậm lúc khởi động, và dưới 2 CPU thì JVM chọn Serial GC.
    - *Trả lời đúng*: "Cấp đủ CPU, cân nhắc bỏ limit hoặc đặt `ActiveProcessorCount`, chỉ định GC tường minh."

14. **"Phải bật `-XX:+UseContainerSupport` thủ công."**
    - *Vì sao sai*: nó bật mặc định từ Java 10 (và 8u191).
    - *Trả lời đúng*: "Mặc định đã bật; điều cần lo là JDK có hỗ trợ cgroup v2 không."

**Câu hỏi follow-up hay gặp**:
- "Tại sao có nhiều GC thread trong thread dump?" Vì G1/Parallel dùng nhiều thread song song, số lượng tính theo số CPU JVM thấy.
- "Làm sao biết JVM đang dùng GC nào?" Dùng `jcmd <pid> VM.flags`, hoặc xem dòng đầu GC log (ví dụ "Using G1").
- "Làm sao đổi log level mà không restart?" Dùng Actuator endpoint `/loggers`.

---

## Bài tập thực hành

1. **Class initialization**: viết các class có static block in log; thử truy cập static field qua subclass, dùng hằng compile-time, tạo mảng, `Class.forName(name, false, loader)` và `Class.forName(name)`; chạy với `-Xlog:class+load,class+init` (tag `class+init` có ở các bản JDK mới) để quan sát thứ tự.
2. **Custom classloader**: viết `DirectoryClassLoader`, nạp cùng một class bằng 2 instance classloader, chứng minh `ClassCastException` "X cannot be cast to X" và `a.getClass() != b.getClass()`.
3. **JIT**: chạy chương trình có method nóng với `-XX:+PrintCompilation`, quan sát level 3 rồi 4, ký hiệu `%` (OSR) và "made not entrant". Viết benchmark JMH so sánh call site monomorphic với megamorphic (3–4 implementation).
4. **Deadlock**: chạy `DeadlockDemo`, lấy thread dump bằng `jcmd Thread.print`, tìm phần "Found one Java-level deadlock". Sửa bằng thứ tự khóa nhất quán và bằng `tryLock(timeout)`.
5. **CPU cao**: viết endpoint Spring Boot có regex catastrophic backtracking (`(a+)+$` với input `"aaaa...b"`), gọi nó, dùng `top -H` kết hợp thread dump (hoặc flame graph của async-profiler) để tìm ra dòng code.
6. **JFR**: chạy ứng dụng với `-XX:StartFlightRecording=duration=60s,filename=app.jfr,settings=profile`, tạo tải bằng `wrk`/JMeter, mở bằng JDK Mission Control xem Method Profiling, Allocation, GC, Lock Instances.
7. **Container**: chạy JVM trong Docker với `--memory=512m --cpus=1`, in `-XshowSettings:system`, `Runtime.availableProcessors()`, `MaxHeapSize`, GC được chọn; thử lại với `-XX:MaxRAMPercentage=75 -XX:+UseG1GC` và so sánh.

---

## Tài liệu tham khảo

- The Java Virtual Machine Specification (Chương 5 – Loading, Linking, and Initializing): https://docs.oracle.com/javase/specs/
- Java SE 21 Documentation — Troubleshooting Guide, GC Tuning Guide, JDK Tool Specifications (`jcmd`, `jfr`, `java`): https://docs.oracle.com/en/java/javase/21/
- OpenJDK JEP Index (JEP 158/271 Unified Logging, JEP 310/350 AppCDS, JEP 328 JFR, JEP 483 AOT Class Loading): https://openjdk.org/jeps/0
- JDK Mission Control: https://www.oracle.com/java/technologies/jdk-mission-control.html
- JMH: https://github.com/openjdk/jmh
- async-profiler: https://github.com/async-profiler/async-profiler
- Eclipse Memory Analyzer: https://eclipse.dev/mat/
- VisualVM: https://visualvm.github.io/
- Spring Boot Reference (Actuator, container images, CDS/CRaC): https://docs.spring.io/spring-boot/
- Scott Oaks – *Java Performance* (2nd Edition, O'Reilly)
- Benjamin J. Evans, James Gough, Chris Newland – *Optimizing Java* (O'Reilly)
