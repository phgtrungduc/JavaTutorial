# Java Core — bản phân tích sâu

> **Cách dùng file này.** Bản này chỉ giữ những chủ đề gần như chắc chắn bị hỏi ở vòng senior, nhưng mỗi chủ đề được mổ xẻ tới tận gốc: bài toán thật, bên trong chạy từng bước với giá trị cụ thể (kèm trích mã nguồn JDK), vì sao thiết kế như vậy, sự cố production, chuỗi câu hỏi đào sâu kèm đáp án, và câu trả lời mẫu. Đọc xong một chủ đề là đủ để trả lời, không cần mở thêm tài liệu.
>
> Mã nguồn JDK được trích từ `src.zip` của JDK cài trên máy (OpenJDK 26); những đoạn trích ở đây không đổi logic so với Java 21 trừ khi có ghi chú. Bản đầy đủ (4 file): [OOP & ngôn ngữ cơ bản](../01-java-core/01-oop-va-ngon-ngu-co-ban.md), [Collections](../01-java-core/02-collections-framework.md), [Generics & Exceptions](../01-java-core/03-generics-exceptions.md), [Java 8 → 21](../01-java-core/04-java8-den-21-features.md). Code chạy thử: [01-java-core/examples/](../01-java-core/examples/README.md) (mọi ví dụ chạy thẳng được bằng `java <đường-dẫn-file>.java` từ thư mục gốc repo).

## Mục lục

- [1. equals/hashCode và HashMap bên trong](#1-equalshashcode-và-hashmap-bên-trong)
- [2. String: immutable, String pool, intern, StringBuilder](#2-string-immutable-string-pool-intern-stringbuilder)
- [3. ArrayList vs LinkedList](#3-arraylist-vs-linkedlist)
- [4. Fail-fast iterator và ConcurrentModificationException](#4-fail-fast-iterator-và-concurrentmodificationexception)
- [5. Generics: invariance, type erasure, bridge method, PECS](#5-generics-invariance-type-erasure-bridge-method-pecs)
- [6. Exception: checked/unchecked, finally, try-with-resources](#6-exception-checkedunchecked-finally-try-with-resources)
- [7. Stream API: pipeline lazy, short-circuit, Collectors, parallel](#7-stream-api-pipeline-lazy-short-circuit-collectors-parallel)
- [8. Optional: dùng đúng và dùng sai](#8-optional-dùng-đúng-và-dùng-sai)
- [9. Record, sealed và pattern matching](#9-record-sealed-và-pattern-matching)
- [10. Interface vs abstract class, overloading vs overriding](#10-interface-vs-abstract-class-overloading-vs-overriding)
- [11. Pass-by-value](#11-pass-by-value)
- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. equals/hashCode và HashMap bên trong

**Interviewer muốn kiểm tra gì.** Câu hỏi thường mở đầu bằng *"HashMap hoạt động thế nào?"* hoặc *"Override equals mà không override hashCode thì sao?"*. Từ câu đó, người hỏi dò dần ba tầng hiểu biết:

- **Tầng dùng được**: bạn biết contract giữa `equals` và `hashCode`, và biết phải override cả hai cùng lúc.
- **Tầng hiểu cơ chế**: bạn giải thích được hashCode được "trộn" ra sao, vị trí lưu được tính thế nào, chuyện gì xảy ra khi hai key đụng nhau, khi map phải nới rộng, khi một ngăn chứa quá nhiều phần tử.
- **Tầng từng gặp sự cố**: bạn kể được những lỗi thật như key bị sửa làm entry "biến mất", HashMap dùng chung giữa nhiều thread, hay `computeIfAbsent` gọi lồng vào chính nó.

Một câu trả lời ở mức senior cần đi được tới mã nguồn của method thật sự thêm phần tử vào HashMap, và giải thích được vì sao kích thước mảng bên trong luôn là lũy thừa của 2.

### 1.1. Bài toán cụ thể

Giả sử bạn viết hệ thống đặt lệnh chứng khoán. Client đôi khi gửi lại cùng một lệnh vì bị timeout, và bạn phải chặn lệnh trùng đó. Cách tự nhiên là giữ một `Set<OrderKey>` chứa các lệnh đã nhận trong phiên, mỗi lệnh mới đến thì kiểm tra xem đã có trong set chưa. Class `OrderKey` được viết như sau, với `equals` đúng nhưng quên `hashCode`:

```java
class OrderKey {
    final String accountId;
    final String clientOrderId;
    OrderKey(String accountId, String clientOrderId) { this.accountId = accountId; this.clientOrderId = clientOrderId; }

    @Override public boolean equals(Object o) {
        return o instanceof OrderKey k
                && accountId.equals(k.accountId)
                && clientOrderId.equals(k.clientOrderId);
    }
    // Quên hashCode()
}

Set<OrderKey> seen = new HashSet<>();
seen.add(new OrderKey("ACC-1", "C-100"));
boolean dup = seen.contains(new OrderKey("ACC-1", "C-100")); // gần như chắc chắn false
```

Hệ quả là lệnh gửi lại không bị phát hiện, và khách hàng bị khớp lệnh hai lần. Điều đáng sợ là unit test vẫn có thể "xanh": nếu test thêm một object rồi gọi `contains` với **chính object đó**, hai bên là cùng một reference nên vẫn tìm thấy. Lỗi chỉ lộ ra trên production, nơi lệnh gửi lại luôn được parse thành một object mới.

Vậy tại sao `equals` viết đúng mà `contains` vẫn trả `false`? Câu trả lời nằm trong cách `HashMap` tìm phần tử. (`HashSet` bên trong thực chất chỉ là một `HashMap` dùng phần tử của bạn làm key, còn value là một object giả dùng chung.)

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Ta sẽ đi theo đúng đường mà một lời gọi `put` đi qua: trộn hashCode, chọn ngăn, tìm key trong ngăn, rồi nới rộng khi map đầy. Hiểu đường đi này thì câu hỏi "vì sao thiếu `hashCode` thì `contains` sai" sẽ tự có lời giải.

**Cần nhớ:** contract `equals`/`hashCode` (5 tính chất + 3 quy tắc), bucket (ngăn), collision, load factor 0.75, resize, treeify (đổi ngăn thành cây).

**HashMap bên trong là một mảng các "ngăn chứa".** Mỗi ô của mảng gọi là một **bucket** (ngăn chứa). Mỗi cặp key/value bạn `put` vào được bọc trong một object nhỏ gọi là **node**, và node này ghi lại bốn thứ: hash của key, key, value, và tham chiếu tới node kế tiếp trong cùng ngăn.

```java
// Hình dạng của một Node (rút gọn từ java.util.HashMap.Node)
class Node<K,V> { final int hash; final K key; V value; Node<K,V> next; }
```

Chuyện hai key khác nhau rơi vào cùng một ngăn là bình thường và có tên là **collision** (va chạm). Khi đó các node trong ngăn được xâu thành một danh sách liên kết. Nếu danh sách trong một ngăn quá dài, HashMap đổi nó thành cây đỏ đen (các node đổi thành node dạng cây) để tìm nhanh hơn.

Có vài con số bạn nên thuộc vì interviewer hay hỏi:

- Số ngăn mặc định (gọi là **capacity**) là **16**.
- **Load factor** là **0.75**, nghĩa là khi số phần tử vượt 75% số ngăn thì map nới rộng gấp đôi.
- Một ngăn đổi thành cây khi danh sách dài hơn **8** node, nhưng chỉ khi map đã có ít nhất **64** ngăn. Cây co lại còn **6** node thì quay về danh sách.

Một chi tiết nhỏ: `new HashMap<>()` chưa cấp mảng nào. Mảng chỉ được tạo ở lần `put` đầu tiên, giống cách ArrayList làm (mục 3.2).

> 📎 **Để tra mã nguồn (không cần thuộc):** mảng ngăn là field `table`; node là class `HashMap.Node` (field `hash`, `key`, `value`, `next`), node dạng cây là `TreeNode`; các hằng số: `DEFAULT_INITIAL_CAPACITY` (16), `DEFAULT_LOAD_FACTOR` (0.75), `TREEIFY_THRESHOLD` (8), `MIN_TREEIFY_CAPACITY` (64), `UNTREEIFY_THRESHOLD` (6).

**Bước 1: trộn hashCode.** Trước khi dùng hashCode của key để chọn ngăn, HashMap "trộn" nó một chút. Đây là toàn bộ mã của bước này:

```java
// java.util.HashMap.hash (nguyên văn)
static final int hash(Object key) {
    int h;
    return (key == null) ? 0 : (h = key.hashCode()) ^ (h >>> 16);
}
```

Một hashCode có 32 bit. Phép `h >>> 16` dịch 16 bit cao xuống vị trí 16 bit thấp, rồi phép `^` (XOR) trộn chúng vào 16 bit thấp ban đầu. Kết quả là 16 bit thấp giờ mang thông tin của cả hashCode.

Vì sao phải làm vậy? Ở bước 2 bạn sẽ thấy HashMap chỉ dùng **vài bit thấp** của hash để chọn ngăn (với 16 ngăn thì chỉ 4 bit thấp). Nếu không trộn, hai key chỉ khác nhau ở các bit cao sẽ có 4 bit thấp giống hệt nhau, và luôn rơi vào cùng một ngăn. Bảng dưới là kết quả đo thật với key kiểu `Integer` (hashCode của `Integer` chính là giá trị số của nó) trên map 16 ngăn:

| Key | hashCode (nhị phân) | Không trộn: `h & 15` | Có trộn: `(h ^ h>>>16) & 15` |
|---|---|---|---|
| 65536 | `1 0000 0000 0000 0000` | 0 | 1 |
| 131072 | `10 0000 0000 0000 0000` | 0 | 2 |

Cả hai số 65536 và 131072 đều có 4 bit thấp bằng 0. Không trộn thì cả hai cùng dồn vào ngăn 0. Có trộn thì bit cao được kéo xuống, và chúng tách ra ngăn 1 và ngăn 2. Kiểu key như vậy gặp thường xuyên trong thực tế: id tăng theo bước lớn, timestamp, hay các giá trị được tạo bằng phép dịch bit.

**Bước 2: chọn ngăn.** HashMap tính vị trí ngăn bằng công thức `index = (n - 1) & hash`, trong đó `n` là số ngăn. Vì `n` luôn là lũy thừa của 2, số `n - 1` có dạng toàn bit 1 ở phần thấp (ví dụ `15 = 0b1111`). AND với một số như vậy nghĩa là "chỉ giữ lại 4 bit thấp của hash", và kết quả đúng bằng `hash % 16` với hash không âm. Khác biệt là phép AND rẻ hơn phép chia rất nhiều.

**Bước 3: tìm key trong ngăn và thêm vào.** Đây là phần lõi của `put`. Đi theo từng nhánh, các nhãn (a) đến (i) sẽ khớp với comment trong mã nguồn bên dưới:

- **(a)**: lần `put` đầu tiên, mảng chưa có, nên HashMap cấp mảng 16 ngăn (dùng chung method resize).
- **(b)**: ngăn được chọn đang trống, chỉ cần đặt node mới vào là xong.
- **(c), (d), (e), (g)**: ngăn đã có node. HashMap so key mới với node đầu (c); nếu ngăn là cây thì giao cho cây xử lý (d); nếu là danh sách thì đi dọc danh sách, gặp key trùng thì dừng (g), đi hết mà không gặp thì nối node mới vào **cuối** danh sách (e).
- **(f)**: vừa nối xong mà danh sách đã dài hơn 8 thì thử đổi ngăn này thành cây.
- **(h)**: tìm thấy key đã có, chỉ ghi đè value rồi trả về value cũ. Chú ý nhánh này `return` sớm, nên không tăng `modCount` (bộ đếm số lần thay đổi cấu trúc, dùng ở mục 4).
- **(i)**: thêm mới thành công thì tăng `size`, và nếu vượt ngưỡng thì nới rộng mảng.

Điều kiện nhận diện "cùng key" xuất hiện hai lần: *hash bằng nhau*, **và** *cùng reference hoặc `equals` đúng*. Thứ tự các phép so sánh được chọn có chủ ý. So hai số `int` trước vì gần như miễn phí, và loại được hầu hết các key khác. Tiếp theo so reference bằng `==`, cũng rất rẻ. Chỉ khi hai phép đó chưa quyết định được, HashMap mới gọi `equals`, vốn có thể đắt (ví dụ so hai chuỗi dài từng ký tự).

**Nếu muốn nhìn các nhánh này trong mã nguồn:** đoạn dưới là nguyên văn (chỉ bỏ Javadoc). Đây là phần để đối chiếu, không cần nhớ tên biến; chỉ cần dò theo các nhãn (a)–(i):

```java
// java.util.HashMap.putVal
final V putVal(int hash, K key, V value, boolean onlyIfAbsent, boolean evict) {
    Node<K,V>[] tab; Node<K,V> p; int n, i;
    if ((tab = table) == null || (n = tab.length) == 0)
        n = (tab = resize()).length;                       // (a) cấp mảng lần đầu
    if ((p = tab[i = (n - 1) & hash]) == null)
        tab[i] = newNode(hash, key, value, null);          // (b) bucket trống
    else {
        Node<K,V> e; K k;
        if (p.hash == hash &&
            ((k = p.key) == key || (key != null && key.equals(k))))
            e = p;                                          // (c) trùng node đầu
        else if (p instanceof TreeNode)
            e = ((TreeNode<K,V>)p).putTreeVal(this, tab, hash, key, value); // (d) bucket là cây
        else {
            for (int binCount = 0; ; ++binCount) {
                if ((e = p.next) == null) {
                    p.next = newNode(hash, key, value, null);  // (e) nối vào ĐUÔI
                    if (binCount >= TREEIFY_THRESHOLD - 1) // -1 for 1st
                        treeifyBin(tab, hash);              // (f) list quá dài
                    break;
                }
                if (e.hash == hash &&
                    ((k = e.key) == key || (key != null && key.equals(k))))
                    break;                                  // (g) tìm thấy key trùng
                p = e;
            }
        }
        if (e != null) { // existing mapping for key
            V oldValue = e.value;
            if (!onlyIfAbsent || oldValue == null)
                e.value = value;                            // (h) ghi đè value
            afterNodeAccess(e);
            return oldValue;                                // KHÔNG tăng modCount
        }
    }
    ++modCount;
    if (++size > threshold)
        resize();                                           // (i) vượt ngưỡng thì gấp đôi
    afterNodeInsertion(evict);
    return null;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** method thêm phần tử là `putVal` (gọi từ `put`, `putIfAbsent`...); điều kiện "cùng key" là `p.hash == hash && (k == key || key.equals(k))`; nhánh (d) là `TreeNode.putTreeVal`, nhánh (f) là `treeifyBin`, ngưỡng là `threshold`.

**Thử theo dõi một ví dụ cụ thể.** Ta thực hiện ba lời gọi `put("Aa", 1)`, `put("BB", 2)`, `put("Aa", 99)` trên một `new HashMap<>()`. Hai chuỗi "Aa" và "BB" được chọn vì chúng nổi tiếng có cùng hashCode. Công thức hashCode của String (xem mục 2.2) cho `"Aa"` là `65*31 + 97 = 2112` và cho `"BB"` là `66*31 + 66 = 2112`.

| Bước | Trạng thái | Giải thích |
|---|---|---|
| `new HashMap<>()` | chưa có mảng, ngưỡng = 0, `size = 0` | Chưa cấp mảng nào. |
| `put("Aa",1)`: hash | `2112 ^ (2112 >>> 16) = 2112 ^ 0 = 2112` | 2112 nhỏ hơn 65536 nên 16 bit cao bằng 0, trộn không đổi gì. |
| `put("Aa",1)`: (a) | cấp mảng 16 ngăn, ngưỡng = 12 | Lần đầu nên cấp mảng mặc định, ngưỡng là 16 × 0.75. |
| `put("Aa",1)`: index | `15 & 2112 = 0` | 2112 = `1000 0100 0000`, 4 bit thấp đều 0. |
| `put("Aa",1)`: (b) | ngăn 0 = [Aa=1], `modCount = 1`, `size = 1` | Bucket trống, tạo node mới. |
| `put("BB",2)`: index | hash 2112, index 0 | Cùng bucket với "Aa": collision. |
| `put("BB",2)`: (c) | hash của node đầu là 2112, khớp; nhưng `"Aa".equals("BB")` sai | Hash bằng nhau chưa đủ, phải qua `equals`. |
| `put("BB",2)`: (e) | ngăn 0 = Aa → BB, `modCount = 2`, `size = 2` | Danh sách mới có 2 node, còn xa ngưỡng 8, nên chưa đổi thành cây. |
| `put("Aa",99)`: (c) | Gặp ngay node đầu khớp (node "Aa") | Hash bằng và `equals` đúng. |
| `put("Aa",99)`: (h) | value đổi thành 99, trả về `1`; `modCount` vẫn là 2 | Ghi đè value không phải thay đổi cấu trúc, nên không tăng `modCount` (liên quan mục 4). |

**Giờ quay lại `OrderKey` thiếu `hashCode()`.** Khi class không override `hashCode`, nó dùng bản mặc định của `Object`, trả về **identity hash**: một con số gắn với từng object cụ thể (thường do JVM sinh ngẫu nhiên), không liên quan gì tới nội dung. Hai object `new OrderKey("ACC-1","C-100")` có nội dung giống hệt nhau nhưng identity hash khác nhau, nên gần như chắc chắn rơi vào hai ngăn khác nhau. `contains` đi tới ngăn của object thứ hai, thấy ngăn trống hoặc chỉ toàn node có hash khác, rồi kết luận "không có". Trong suốt quá trình đó, **`equals` của bạn không hề được gọi**. Vì thế contract mới bắt buộc: *hai object equals nhau thì hashCode phải bằng nhau*.

**Contract đầy đủ gồm những điều gì?** Interviewer thường hỏi thẳng "contract của equals và hashCode là gì", và câu trả lời là một danh sách cố định nên học thuộc. Với `equals`, có **năm tính chất** (ví dụ dùng ba object `x`, `y`, `z` khác null):

1. **Reflexive (phản xạ)**: `x.equals(x)` luôn là true.
2. **Symmetric (đối xứng)**: `x.equals(y)` là true thì `y.equals(x)` cũng phải true.
3. **Transitive (bắc cầu)**: `x.equals(y)` và `y.equals(z)` đều true thì `x.equals(z)` phải true.
4. **Consistent (nhất quán)**: gọi `x.equals(y)` bao nhiêu lần cũng cho cùng kết quả, miễn là không ai sửa hai object.
5. **So với null**: `x.equals(null)` luôn là false, không được ném NPE.

Với `hashCode`, có **ba quy tắc**:

1. Gọi nhiều lần trên một object không bị sửa thì phải trả cùng một số.
2. Hai object `equals` nhau thì **bắt buộc** có cùng hashCode. Đây là quy tắc mà `OrderKey` vi phạm.
3. Hai object khác nhau **được phép** trùng hashCode. Trùng chỉ là collision, làm map chậm đi chứ không làm sai kết quả (đúng như "Aa" và "BB" ở trên).

**Viết đúng cho `OrderKey` thì trông thế nào?** Có hai cách. Cách thứ nhất là tự viết cả hai method, dùng các hàm tiện ích của `Objects` để không phải tự xử lý null và tự trộn số:

```java
@Override public boolean equals(Object o) {
    if (this == o) return true;                              // cùng reference: chắc chắn bằng
    if (!(o instanceof OrderKey k)) return false;            // khác kiểu (hoặc null): không bằng
    return accountId.equals(k.accountId) && clientOrderId.equals(k.clientOrderId);
}
@Override public int hashCode() {
    return Objects.hash(accountId, clientOrderId);           // dùng ĐÚNG các field đã dùng trong equals
}
```

Điểm cần để ý là `hashCode` phải dựa trên **đúng tập field** mà `equals` dùng (hoặc một tập con của nó). Nếu `hashCode` dùng thêm một field mà `equals` bỏ qua, hai object equals nhau vẫn có thể ra hash khác nhau, và ta quay lại đúng lỗi ban đầu. Cách thứ hai gọn hơn nhiều, và là cách nên dùng từ Java 16: khai báo `record OrderKey(String accountId, String clientOrderId) {}`, compiler tự sinh cả hai method theo mọi component (xem mục 9.2).

> 💡 **Liên hệ .NET**: contract này giống hệt cặp `Equals`/`GetHashCode` của C#, và `Objects.hash(a, b)` tương đương `HashCode.Combine(a, b)`. Record của Java cũng tự sinh equality theo giá trị giống `record` của C# 9.

**Bước 4: nới rộng mảng (resize).** Khi số phần tử vượt ngưỡng (bằng capacity × 0.75), HashMap tạo một mảng mới gấp đôi rồi chia lại các node vào mảng mới. Câu hỏi là: mỗi node đi về ngăn nào trong mảng mới?

HashMap không tính lại index từ đầu. Với mỗi ngăn cũ `j`, nó chia các node thành hai danh sách: danh sách "lo" ở lại ngăn `j`, và danh sách "hi" chuyển sang ngăn `j + capacity cũ`. Việc chia chỉ dựa vào **một bit** của hash: AND hash với capacity cũ, ra 0 thì vào "lo", khác 0 thì vào "hi".

Vì sao chỉ cần một bit? Khi capacity tăng từ 16 lên 32, công thức chọn ngăn đổi từ "giữ 4 bit thấp" thành "giữ 5 bit thấp". Bốn bit cũ không đổi, nên index mới chỉ khác index cũ ở **bit thứ năm** (bit có giá trị 16, chính là capacity cũ). Bit đó bằng 0 thì node ở lại ngăn cũ, bằng 1 thì node sang ngăn cũ cộng 16.

Ví dụ với hai key `Integer` là 5 và 21 trong map 16 ngăn. Cả hai đang ở ngăn 5, vì `21 & 15 = 5`. Khi nới lên 32 ngăn:

- Key 5: `5 & 16 = 0`, nên ở lại ngăn 5.
- Key 21: `21 & 16 = 16`, nên sang ngăn `5 + 16 = 21`. Kiểm tra lại bằng công thức đầy đủ: `21 & 31 = 21`, khớp.

Mỗi danh sách "lo" và "hi" giữ nguyên thứ tự tương đối của các node như trong danh sách cũ. Chi tiết này nghe nhỏ nhưng chính là thứ giúp Java 8 tránh lỗi vòng lặp vô hạn của Java 7 (xem mục 1.3).

**Nếu muốn nhìn bước chia này trong mã nguồn:** đây là phần chia lại một ngăn dạng danh sách (nguyên văn, đã bỏ phần khởi tạo), để đối chiếu, không cần nhớ:

```java
// java.util.HashMap.resize (rút gọn: chỉ phần chia lại một bucket dạng list)
Node<K,V> loHead = null, loTail = null;
Node<K,V> hiHead = null, hiTail = null;
Node<K,V> next;
do {
    next = e.next;
    if ((e.hash & oldCap) == 0) { /* nối e vào list "lo" */ }
    else                         { /* nối e vào list "hi" */ }
} while ((e = next) != null);
if (loTail != null) { loTail.next = null; newTab[j] = loHead; }
if (hiTail != null) { hiTail.next = null; newTab[j + oldCap] = hiHead; }   // "hi" sang ngăn j + capacity cũ
```

**Bước 5: đổi ngăn thành cây (treeify).** Bạn có thể nghĩ cứ danh sách dài hơn 8 là thành cây. Thực tế method đổi ngăn thành cây có một nhánh kiểm tra trước, rất dễ bị bỏ qua:

```java
// java.util.HashMap.treeifyBin (đoạn đầu, nguyên văn)
if (tab == null || (n = tab.length) < MIN_TREEIFY_CAPACITY)   // 64
    resize();
else if ((e = tab[index = (n - 1) & hash]) != null) { /* đổi Node thành TreeNode */ }
```

Nghĩa là khi map còn ít hơn 64 ngăn, HashMap **nới rộng mảng thay vì dựng cây**. Lý do: ở map nhỏ, một ngăn dài thường là do map quá chật, chứ không phải do hàm hash tệ. Nới rộng sẽ tự phân tán các node ra, rẻ hơn dựng cây.

Để thấy điều này, ta tạo một loại key có `hashCode()` luôn trả 42 (cố tình làm mọi key va chạm), rồi dùng reflection soi vào bên trong map sau mỗi lần `put` (cần chạy với `--add-opens java.base/java.util=ALL-UNNAMED` để reflection được phép đọc field private). Kết quả đo thật:

| Số key va chạm | `new HashMap<>()` | `new HashMap<>(64)` |
|---|---|---|
| 1–8 | cap 16, bucket là danh sách | cap 64, danh sách |
| 9 | cap **32** (nới mảng thay vì dựng cây), vẫn danh sách | cap 64, **cây** |
| 10 | cap **64** (nới lần nữa), vẫn danh sách | cây |
| 11 | cap 64, **cây** | cây |

Đọc bảng theo cột trái: với map mặc định, key thứ 9 đáng lẽ gây treeify, nhưng map mới có 16 ngăn nên HashMap chỉ nới lên 32. Key thứ 10 lại nới lên 64. Đến key thứ 11, map đã đủ 64 ngăn, lúc này ngăn mới thật sự thành cây. Cột phải cho thấy nếu map đã 64 ngăn ngay từ đầu thì key thứ 9 đã đổi ngăn thành cây.

Còn "ngưỡng 8" chính xác là gì? Điều kiện ở nhánh (f) của bước 3 đúng khi danh sách đã có 8 node và đang nối node thứ 9. Vậy "ngưỡng 8" nghĩa là *danh sách dài hơn 8 node*. Chiều ngược lại, khi resize tách cây ra và một nửa còn từ 6 node trở xuống thì nó quay về danh sách. Khoảng cách giữa 6 và 8 là vùng đệm, để một ngăn dao động quanh ngưỡng không bị đổi qua đổi lại liên tục.

**Cây sắp xếp node theo gì?** Cây đỏ đen cần biết node nào "nhỏ hơn" để rẽ trái hay phải. Nó so hash trước. Khi hash bằng nhau (đúng là trường hợp đang va chạm), nó dùng `compareTo` nếu key implement `Comparable` với cùng kiểu. Nếu key không `Comparable`, cây vẫn dựng được nhờ dùng `System.identityHashCode` làm trọng tài khi chèn. Nhưng **lúc tìm** thì trọng tài đó vô dụng, vì key bạn đưa vào để tìm là một object khác, có identity hash khác. Cây không biết nên rẽ bên nào, nên phải tìm cả hai nhánh. Demo trong repo đo được: với 5.000 key cùng hashCode, tra hết 5.000 key mất khoảng 40 ms khi key không `Comparable`, so với 2 ms khi key `Comparable`.

> 📎 **Để tra mã nguồn (không cần thuộc):** chia lại khi nới mảng nằm trong `resize` (biến `loHead`/`hiHead`, phép `e.hash & oldCap`); đổi ngăn thành cây là `treeifyBin`, kiểm tra `MIN_TREEIFY_CAPACITY`; điều kiện ngưỡng 8 là `binCount >= TREEIFY_THRESHOLD - 1` trong `putVal`; cây quay về danh sách ở `untreeify` khi còn ≤ `UNTREEIFY_THRESHOLD`; trọng tài khi key không `Comparable` là `tieBreakOrder`.

> 💡 Hình dung đời thường: HashMap như dãy tủ gửi đồ ở siêu thị. `hashCode` là số tủ, `equals` là mở tủ ra xem có đúng túi của mình không. Quên `hashCode` là nhớ nhầm số tủ: bạn mở tủ khác, thấy không có túi, kết luận "mất đồ" dù túi vẫn nằm ở tủ đúng.

**So sánh ngắn với ConcurrentHashMap (Java 8+).** Interviewer gần như chắc chắn hỏi tiếp "thế còn đa luồng?". ConcurrentHashMap dùng cùng cấu trúc mảng ngăn như HashMap, cái khác là cách nó khóa khi ghi. Khi `put`, nó chạy một vòng lặp và xử lý theo từng tình huống của ngăn được chọn:

- **Ngăn đang trống**: chèn bằng **CAS** (compare-and-swap). Đây là một lệnh CPU nguyên tử với ý nghĩa "nếu ô này vẫn là null thì đặt node mới vào, nếu không thì báo thất bại". Không cần khóa. Nếu thread khác vừa chen vào trước, CAS thất bại và vòng lặp chạy lại.
- **Ngăn đang được chuyển do resize** (node đầu mang một dấu đặc biệt nghĩa là "ngăn này đã chuyển đi"): thread này không đứng chờ mà **phụ** chuyển dữ liệu sang mảng mới, xong rồi mới thử lại.
- **Ngăn đã có node**: khóa bằng `synchronized` trên **node đầu của chính ngăn đó**. Vì mỗi ngăn có khóa riêng, hai thread ghi vào hai ngăn khác nhau không chặn nhau.

Ngoài `put`, có thêm vài điểm đáng nhớ. `get` hoàn toàn không khóa, vì các field cần đọc được khai báo `volatile` nên thread đọc luôn thấy giá trị mới nhất. Bộ đếm `size` không phải một biến duy nhất mà là nhiều ô đếm phân tán (cùng ý tưởng với `LongAdder`), để các thread không tranh nhau tăng một biến. Java 7 làm khác hẳn: chia map thành 16 **segment**, mỗi segment có một lock riêng, nên tối đa chỉ 16 thread ghi song song.

**Nếu muốn nhìn ba tình huống này trong mã nguồn:** đoạn rút gọn dưới đây để đối chiếu, không cần nhớ tên method:

```java
// java.util.concurrent.ConcurrentHashMap.putVal (rút gọn)
if (key == null || value == null) throw new NullPointerException();
int hash = spread(key.hashCode());
for (Node<K,V>[] tab = table;;) {
    if (tab == null || (n = tab.length) == 0)
        tab = initTable();
    else if ((f = tabAt(tab, i = (n - 1) & hash)) == null) {
        if (casTabAt(tab, i, null, new Node<K,V>(hash, key, value)))
            break;                   // no lock when adding to empty bin
    }
    else if ((fh = f.hash) == MOVED)
        tab = helpTransfer(tab, f);  // đang resize: thread này phụ chuyển dữ liệu
    else {
        synchronized (f) { /* duyệt list/cây của bucket i như HashMap */ }   // ngăn có node: khóa node đầu
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** trộn hash là `spread`; cấp mảng lần đầu là `initTable`; đọc/CAS một ô là `tabAt`/`casTabAt`; dấu "đã chuyển" là hằng `MOVED` (node `ForwardingNode`); phụ resize là `helpTransfer` → `transfer`; các ô đếm phân tán là `CounterCell` (cộng dồn trong `addCount`).

### 1.3. Vì sao thiết kế như vậy — trade-off

Phần trên mô tả HashMap làm gì. Phần này trả lời câu interviewer thích hỏi hơn: vì sao người viết JDK chọn cách đó, và họ phải trả giá gì.

**Vì sao capacity luôn là lũy thừa của 2?** Lựa chọn này mang lại hai lợi ích. Thứ nhất, chọn ngăn bằng phép AND `(n-1) & hash` thay cho phép chia lấy dư, rẻ hơn nhiều. Thứ hai, khi resize, mỗi node chỉ cần nhìn một bit để biết ở lại hay chuyển đi, không phải tính lại hash. Cái giá là chỉ các bit thấp quyết định ngăn, nên một hàm hashCode kém ở bit thấp sẽ gây va chạm hàng loạt. Bước XOR 16 bit cao ở bước 1 tồn tại chính để bù cho điểm yếu này. Cách làm thay thế là dùng capacity là số nguyên tố kết hợp phép `%`, như `Hashtable` cũ và `Dictionary` của .NET. Cách đó phân bố tốt hơn khi hash tệ, nhưng mỗi lần tra cứu chậm hơn.

**Vì sao load factor là 0.75?** Đây là điểm cân bằng giữa bộ nhớ và độ dài danh sách trong mỗi ngăn. Load factor cao (1.0) tiết kiệm mảng nhưng danh sách dài hơn, tra cứu chậm hơn. Load factor thấp (0.5) cho danh sách ngắn nhưng phí một nửa mảng và resize sớm. Javadoc của HashMap còn đưa ra một phép tính: với hash phân bố ngẫu nhiên và load factor 0.75, xác suất một ngăn có tới 8 node chỉ khoảng 0,00000006 (sáu phần trăm triệu). Nói cách khác, với hash bình thường thì cây đỏ đen gần như không bao giờ xuất hiện.

**Vậy cần cây đỏ đen để làm gì?** Để chống **hash flooding**, một kiểu tấn công từ chối dịch vụ. Kẻ tấn công gửi một request có hàng nghìn tham số HTTP với tên được chọn sao cho trùng hash. Các tổ hợp của "Aa" và "BB" là ví dụ: "AaAa", "AaBB", "BBAa", "BBBB" đều có hashCode 2031744. Server parse tham số vào một HashMap, mọi tham số dồn vào một ngăn, mỗi lần `put` phải đi hết danh sách (O(n)), và xử lý cả request mất O(n²). Vài request như vậy là đủ treo CPU. Năm 2011 lỗi này ảnh hưởng thật tới nhiều web framework. Cây đỏ đen đưa trường hợp xấu nhất về O(log n). Cái giá là một node dạng cây to khoảng gấp đôi node thường, nên JDK chỉ dùng cây khi thật sự cần.

**Vì sao Java 8 nối node vào cuối danh sách, trong khi Java 7 chèn vào đầu?** Java 7 chèn vào đầu, và khi resize thì thứ tự trong danh sách bị đảo ngược. Nếu hai thread cùng resize một lúc, sự đảo ngược đó có thể tạo ra **vòng tròn**: node A trỏ tới B, B lại trỏ ngược về A. Sau đó bất kỳ lời gọi `get` nào rơi vào ngăn đó sẽ đi vòng mãi, CPU 100%. Java 8 nối vào cuối và giữ nguyên thứ tự khi chia lại, nên không còn tạo vòng tròn. Nhưng đừng hiểu nhầm là HashMap Java 8 đã an toàn đa luồng. Nó **vẫn không thread-safe**: hai thread cùng ghi vào một ô có thể làm mất dữ liệu, `size` có thể sai, và thread này có thể không thấy thay đổi của thread kia vì không có gì đảm bảo visibility (khả năng nhìn thấy ghi của thread khác).

**Vì sao HashMap cho phép null mà ConcurrentHashMap cấm?** Khi `get(k)` trả `null`, có hai khả năng: không có key `k`, hoặc có key `k` với value là `null`. Trong một thread, bạn phân biệt được bằng cách gọi tiếp `containsKey(k)`. Trong đa luồng thì không: giữa hai lời gọi đó, thread khác có thể đã thêm hoặc xóa key. Doug Lea, tác giả ConcurrentHashMap, chọn cấm null để `get` trả `null` chỉ còn một nghĩa duy nhất là "không có".

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

Bốn sự cố dưới đây đều bắt nguồn trực tiếp từ cơ chế vừa học. Với mỗi cái, hãy để ý triệu chứng trông ra sao, vì trên production bạn chỉ thấy triệu chứng chứ không thấy nguyên nhân.

**Sự cố 1: key bị sửa sau khi `put` làm entry "biến mất".** Triệu chứng là một cache hoặc map chống trùng có `size()` cứ tăng dần (rò bộ nhớ), trong khi `get` liên tục trả `null` và tỷ lệ cache hit thấp bất thường. Đoạn tái hiện dưới đây đã chạy thật, dùng một `List` làm key vì hashCode của list phụ thuộc vào nội dung:

```java
List<String> key = new ArrayList<>(List.of("x"));
Map<List<String>, Integer> m = new HashMap<>();
m.put(key, 1);
key.add("y");                         // hashCode của list đổi
m.get(key);                           // null: tìm ở bucket theo hash MỚI
m.containsKey(List.of("x"));          // false: đúng bucket cũ nhưng equals so với ["x","y"] sai
m.size();                             // 1: entry vẫn nằm đó, "mồ côi"
```

Nhớ lại cấu trúc node: hash lưu trong node là `final`, được tính một lần lúc `put` và không bao giờ cập nhật. Sau khi key bị sửa, entry vẫn nằm ở ngăn cũ với hash cũ. Tìm bằng key đã sửa thì đi nhầm ngăn mới. Tìm bằng một key có nội dung cũ thì đúng ngăn, nhưng `equals` so với key đã bị sửa nên sai. Không còn cách nào chạm tới entry đó, nó thành "mồ côi" và không bao giờ được dọn.

Để chẩn đoán, bạn lấy heap dump bằng `jcmd <pid> GC.heap_dump file.hprof`, mở bằng Eclipse MAT, rồi tìm map có số entry lớn bất thường với nhiều key trùng nội dung. Cách sửa gốc là chỉ dùng key bất biến: `String`, `Integer`, enum, hoặc `record` có các thành phần bất biến. Nếu bắt buộc phải dùng object có thể sửa, hãy `remove` nó khỏi map trước khi sửa và `put` lại sau khi sửa.

**Sự cố 2: một HashMap dùng chung cho nhiều thread.** Tình huống điển hình: một `@Service` của Spring (mặc định là singleton, mọi request dùng chung một instance) giữ field `private final Map<String, Rate> cache = new HashMap<>()`, và nhiều request cùng ghi vào. Triệu chứng tùy phiên bản Java:

- Java 8 trở lên: thỉnh thoảng mất entry, `size()` sai, hiếm hơn là `ClassCastException` (node thường không ép được sang node dạng cây) khi hai thread cùng đổi một ngăn thành cây.
- Java 7: một thread xử lý request bị treo vĩnh viễn với CPU 100% (vòng tròn trong danh sách, đã nói ở mục 1.3).

Để chẩn đoán trường hợp treo, lấy thread dump (danh sách mọi thread và stack của chúng) bằng `jcmd <pid> Thread.print` hoặc `jstack`, vài lần cách nhau vài giây. Nếu một thread lần nào cũng ở trạng thái `RUNNABLE` trong `HashMap.get` hoặc `HashMap.put`, đó là dấu hiệu rõ ràng. Cách sửa là đổi sang `ConcurrentHashMap`. Nhưng chỉ đổi class thì chưa đủ: đoạn `if (!map.containsKey(k)) map.put(k, v)` vẫn sai, vì giữa lúc kiểm tra và lúc ghi, thread khác có thể chen vào (lỗi kiểu **check-then-act**). Hãy dùng các thao tác nguyên tử có sẵn như `computeIfAbsent` hoặc `merge`.

**Sự cố 3: `computeIfAbsent` gọi lồng vào chính map đó.** Lỗi này xảy ra khi hàm tính giá trị bên trong `computeIfAbsent` lại ghi vào cùng map. Ví dụ hay gặp là tính Fibonacci có nhớ kết quả (`fib(n)` gọi `fib(n-1)` qua cùng map), hay cache config mà config này phụ thuộc config khác. Kết quả đã chạy thật trên JDK hiện tại:

- Với `HashMap`: ném `ConcurrentModificationException`.
- Với `ConcurrentHashMap`, khi hai key rơi vào cùng ngăn (ví dụ key 1 và 17 trên map 16 ngăn): ném `IllegalStateException: Recursive update`.
- Riêng Java 8, `ConcurrentHashMap` trong tình huống này có thể **treo vĩnh viễn** (lỗi JDK-8062841, Java 9 sửa bằng cách ném exception như trên).

Cách sửa: không bao giờ sửa map bên trong hàm tính giá trị. Hãy tính giá trị trước, ở ngoài, rồi mới `putIfAbsent`.

**Sự cố 4 (JPA): equals/hashCode của entity.** Annotation `@Data` của Lombok sinh `equals`/`hashCode` từ **mọi** field của class. Đặt nó lên một JPA entity gây hai vấn đề:

- Nó đụng vào các collection lazy (chỉ tải từ DB khi được truy cập), nên chỉ gọi `hashCode` cũng có thể kích hoạt query ngoài ý muốn, hoặc ném `LazyInitializationException` nếu session đã đóng.
- Nó dùng cả `id`. Trước khi persist, `id` là `null`; sau khi persist, `id` có giá trị. Hash đổi, nên entity "biến mất" khỏi `HashSet` đã chứa nó từ trước, đúng như sự cố 1.

Cách an toàn là so sánh theo một business key bất biến (ví dụ `orderNo`), hoặc so theo `id` nhưng cho `hashCode()` trả một hằng số (ví dụ `getClass().hashCode()`) để hash không đổi theo vòng đời entity. Trong `equals`, dùng `instanceof` thay vì `getClass() != o.getClass()`, vì Hibernate hay trả về **proxy**, một class con được sinh lúc runtime, và `getClass()` của proxy khác class entity thật.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Contract của equals và hashCode là gì?** Đáp: Với `equals`, có năm tính chất. Nó phải **reflexive**: x bằng chính nó. Phải **symmetric**: x bằng y thì y cũng bằng x. Phải **transitive**: x bằng y, y bằng z thì x bằng z. Phải **consistent**: gọi nhiều lần cho cùng kết quả nếu không ai sửa object. Và `x.equals(null)` luôn là false. Với `hashCode`, có ba điều. Gọi nhiều lần trên một object không đổi phải trả cùng giá trị. Hai object equals nhau thì hashCode **bắt buộc** bằng nhau. Còn hai object khác nhau thì được phép trùng hashCode; đó chỉ là va chạm, làm map chậm đi chứ không làm sai kết quả.

**Hỏi: Viết `public boolean equals(OrderKey o)` có vấn đề gì?** Đáp: Method đó nhận `OrderKey`, trong khi `Object.equals` nhận `Object`. Hai chữ ký khác nhau nên đây là **overload** (thêm một method mới cùng tên), không phải override. HashMap gọi `key.equals(Object)`, nên luôn rơi vào bản của `Object`, vốn chỉ so reference. Method của bạn không bao giờ chạy. Cách phòng là luôn gắn `@Override`: compiler sẽ báo lỗi ngay vì không có method nào để override.

**Hỏi: Vì sao HashMap phải XOR hashCode với `h >>> 16`?** Đáp: Vì việc chọn ngăn chỉ dùng vài bit thấp của hash, với map 16 ngăn là 4 bit. Nếu không trộn, những key chỉ khác nhau ở bit cao, như 65536 và 131072, sẽ dồn vào cùng một ngăn. Một phép dịch và một phép XOR là cách rẻ nhất để bit cao cũng góp phần vào việc chọn ngăn. JDK không trộn kỹ hơn vì đã có cây đỏ đen làm lưới an toàn khi va chạm nhiều.

**Hỏi: `new HashMap<>(1000)` rồi bỏ vào 1000 phần tử thì có resize không?** Đáp: Có. Số 1000 là capacity ban đầu, được làm tròn lên lũy thừa của 2 gần nhất là 1024. Ngưỡng resize là 1024 × 0,75 = 768, nên phần tử thứ 769 sẽ làm map nới lên 2048. Muốn chứa N phần tử mà không resize, capacity phải ít nhất là N / 0,75. Từ Java 19, `HashMap.newHashMap(1000)` tính sẵn việc này cho bạn.

**Hỏi: Chính xác khi nào một ngăn thành cây? Cây sắp xếp theo gì?** Đáp: Khi việc nối node làm danh sách trong ngăn dài hơn 8, **và** map đã có ít nhất 64 ngăn. Nếu map nhỏ hơn thì nó nới rộng thay vì dựng cây. Trong cây, node được sắp theo hash trước. Hash bằng nhau thì dùng `compareTo` nếu key là `Comparable`. Nếu không, lúc chèn cây phân xử bằng tên class và identity hash, nhưng lúc tìm thì không dùng được cách đó nên phải duyệt cả hai nhánh. Vì vậy nếu key có nguy cơ va chạm nhiều, hãy cho nó implement `Comparable`.

**Hỏi: Thứ tự duyệt HashMap có ổn định không?** Đáp: Không có gì đảm bảo. Thứ tự duyệt phụ thuộc phần tử nằm ở ngăn nào, nên có thể đổi sau một lần resize, khi bạn đổi capacity ban đầu, hay khi nâng phiên bản JDK. Code nào ngầm dựa vào thứ tự đó đều là bug tiềm ẩn, ví dụ sinh chữ ký request bằng cách nối các tham số, hay test so sánh JSON dưới dạng chuỗi. Cần giữ thứ tự chèn thì dùng `LinkedHashMap`, cần thứ tự theo key thì dùng `TreeMap`.

**Hỏi: ConcurrentHashMap Java 8 khác Java 7 thế nào? `size()` có chính xác không?** Đáp: Java 7 chia map thành 16 segment, mỗi segment có một `ReentrantLock`, nên số thread ghi song song tối đa bằng số segment. Java 8 bỏ segment và khóa theo từng ngăn: ngăn trống thì dùng CAS, ngăn có node thì `synchronized` trên node đầu. Việc resize cũng được nhiều thread chia nhau làm. Về `size()`: nó cộng các ô đếm phân tán lại mà không khóa cả map, nên khi có thread đang ghi, con số chỉ là ước lượng tại một thời điểm.

**Hỏi: Vì sao `Collections.synchronizedMap` không thay được ConcurrentHashMap?** Đáp: `synchronizedMap` bọc mọi method bằng **một** lock duy nhất. Mọi thread tranh nhau lock đó, kể cả khi chỉ đọc. Hơn nữa, khi duyệt map bạn vẫn phải tự bọc vòng lặp trong `synchronized (map)`, nếu quên thì sẽ gặp ConcurrentModificationException. ConcurrentHashMap thì cho đọc không khóa, ghi chỉ khóa từng ngăn, iterator không ném exception khi map bị sửa, và có sẵn các thao tác nguyên tử như `compute`, `merge`.

### 1.6. Trả lời mẫu

**Bản 30 giây.** *"Bên trong HashMap là một mảng các ngăn, số ngăn luôn là lũy thừa của 2, mặc định 16. Khi put, nó trộn hashCode của key rồi lấy vài bit thấp để chọn ngăn. Trong ngăn, nó so hash trước rồi mới gọi equals: trùng key thì ghi đè, không trùng thì nối vào cuối danh sách. Danh sách dài hơn 8 mà map đã từ 64 ngăn thì đổi thành cây đỏ đen, còn số phần tử vượt 75% số ngăn thì map nới gấp đôi. Chính vì tìm theo hash trước, hai object equals bắt buộc phải cùng hashCode. Quên override hashCode thì `contains` đi nhầm ngăn và trả false, dù equals viết đúng."*

**Bản 2 phút.** *"Tôi sẽ đi theo đường của một lời gọi put. Đầu tiên HashMap trộn 16 bit cao của hashCode xuống 16 bit thấp, vì bước chọn ngăn chỉ dùng vài bit thấp; không trộn thì những key chỉ khác nhau ở bit cao, như 65536 và 131072, sẽ dồn chung một ngăn. Số ngăn luôn là lũy thừa của 2 vì hai lý do: chọn ngăn bằng phép AND thay vì phép chia, và khi resize mỗi node chỉ cần nhìn một bit để biết ở lại hay sang ngăn cộng thêm capacity cũ, không phải tính lại.*

*Trong một ngăn, HashMap so hash trước rồi mới equals. Ví dụ "Aa" và "BB" có cùng hash 2112, rơi chung ngăn, và chỉ equals mới phân biệt được chúng. Từ đó suy ra hai điều: equals bằng nhau thì hashCode phải bằng nhau, và key phải bất biến, vì node ghi lại hash lúc put và không bao giờ cập nhật.*

*Java 8 thêm cây đỏ đen cho ngăn dài hơn 8 khi map từ 64 ngăn. Mục đích chính là chống tấn công hash flooding, chứ không phải tối ưu trường hợp thường, vì với load factor 0,75 xác suất một ngăn có 8 node chỉ khoảng sáu phần trăm triệu.*

*HashMap không thread-safe. Ở Java 7 nó còn có thể tạo vòng lặp vô hạn khi hai thread cùng resize, do chèn node vào đầu danh sách. Khi cần đa luồng, tôi dùng ConcurrentHashMap: ngăn trống thì chèn bằng CAS, ngăn có node thì khóa riêng node đầu, get không khóa, và cấm null để get trả null chỉ có một nghĩa. Tôi cũng dùng computeIfAbsent hay merge thay vì kiểm tra rồi mới put, vì kiểu đó không nguyên tử."*

▶ Chạy thử: [`oop/EqualsHashCodeDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/oop/EqualsHashCodeDemo.java) — thiếu `hashCode` thì HashSet "không tìm thấy"; key mutable bị sửa thì `map.get` trả null. [`collections/HashMapInternalsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/HashMapInternalsDemo.java) — cách tính bucket, collision "Aa"/"BB", treeify cần key Comparable. [`collections/LruCacheDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/LruCacheDemo.java) — LRU cache bằng `LinkedHashMap(accessOrder=true)`.
📖 Bản full: [equals/hashCode contract](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-3-các-method-của-object-equalshashcode-contract), [HashMap internals](../01-java-core/02-collections-framework.md#phần-3-hashmap-internals), [ConcurrentHashMap](../01-java-core/02-collections-framework.md#121-concurrenthashmap)

---

## 2. String: immutable, String pool, intern, StringBuilder

**Interviewer muốn kiểm tra gì.** Các câu mở quen thuộc là *"Vì sao String immutable?"*, *"`new String("abc")` tạo mấy object?"*, *"`==` và `equals` khác nhau thế nào?"*, hay *"Vì sao nối chuỗi trong vòng lặp phải dùng StringBuilder?"*. Cũng như HashMap, có ba tầng:

- **Tầng dùng được**: bạn biết so sánh chuỗi phải dùng `equals`.
- **Tầng cơ chế**: bạn giải thích được compiler biến literal, hằng số và phép nối chuỗi thành bytecode gì, và vì sao điều đó quyết định kết quả của `==`.
- **Tầng production**: bạn từng thấy heap đầy những chuỗi trùng lặp, hoặc CPU tăng vọt vì nối chuỗi trong vòng lặp.

### 2.1. Bài toán cụ thể

Hai đoạn code dưới đây rất hay gặp ở người chuyển từ C# sang, vì trong C# cả hai đều chạy đúng:

```java
// (1) So sánh trạng thái lệnh: đúng trên máy dev, sai trên production
String status = resultSet.getString("status");     // chuỗi tạo lúc runtime từ JDBC
if (status == "FILLED") { notifyCustomer(); }      // C#: == so nội dung. Java: so reference → false

// (2) Xuất file đối soát 50.000 dòng
String csv = "";
for (Trade t : trades) csv += t.toCsvLine() + "\n"; // mỗi vòng copy lại toàn bộ csv cũ
```

Đoạn (1) "chạy đúng" trong unit test. Lý do là test thường gán `status = "FILLED"` bằng một literal (chuỗi viết thẳng trong code), và mọi literal giống nhau trong Java đều trỏ tới **cùng một object** trong String pool, nên `==` tình cờ đúng. Trên production, chuỗi đọc từ JDBC là một object mới tạo lúc runtime, `==` so reference nên trả false, và khách hàng không được báo.

Đoạn (2) với 50.000 dòng làm job đối soát chạy hàng chục giây và sinh ra hàng GB rác cho GC dọn.

Cả hai lỗi đều xuất phát từ hai đặc điểm của String trong Java: nó là **immutable** (bất biến, tạo xong thì không bao giờ đổi nội dung), và JVM chia sẻ các chuỗi giống nhau. Phần dưới giải thích từng đặc điểm.

### 2.2. Bên trong hoạt động thế nào — đi từng bước

Ta sẽ xem ba thứ theo thứ tự: một object String chứa gì, String pool là gì và compiler dùng nó ra sao, và cuối cùng là chuyện gì thật sự xảy ra khi bạn nối chuỗi.

**Cần nhớ:** immutable, String pool, `intern()`, compile-time constant, compact strings, `StringBuilder` / `StringBuffer`.

**Trước khi vào bên trong, hai danh sách nền tảng cần nói được ngay.** Thứ nhất, **có hai cách tạo một String**, và chúng cho kết quả khác nhau với `==`:

1. **Literal**: `String a = "FILLED";`. JVM lấy object có sẵn trong String pool (tạo mới nếu pool chưa có), nên mọi literal cùng nội dung là **cùng một object**.
2. **Toán tử `new`**: `String b = new String("FILLED");`. Luôn tạo một object **mới** trên heap, nằm ngoài pool, dù nội dung giống hệt.

```java
String a = "FILLED";
String b = new String("FILLED");
a == b;          // false: hai object khác nhau, == so reference
a.equals(b);     // true:  equals so nội dung từng ký tự
a == b.intern(); // true:  intern() trả về object chuẩn trong pool
```

Ba dòng cuối tóm gọn câu hỏi kinh điển "`==` khác `equals` thế nào": `==` hỏi "hai biến có trỏ tới **cùng một object** không", còn `equals` của String hỏi "hai chuỗi có **cùng nội dung** không". Phần còn lại của mục này giải thích vì sao literal lại dùng chung object.

Thứ hai, **Java có ba class để làm việc với chuỗi**, khác nhau ở chỗ có sửa được không và có thread-safe không:

| Class | Sửa được nội dung? | Thread-safe? | Dùng khi nào |
|---|---|---|---|
| `String` | Không (immutable) | Có, vì không ai sửa được | Mặc định cho mọi giá trị chuỗi |
| `StringBuilder` (Java 5) | Có | Không | Xây dựng chuỗi từng phần, ví dụ nối trong vòng lặp |
| `StringBuffer` (Java 1.0) | Có | Có, mọi method `synchronized` | Gần như không còn lý do dùng (giải thích ở cuối mục này) |

```java
StringBuilder sb = new StringBuilder();
for (Trade t : trades) sb.append(t.toCsvLine()).append('\n');  // sửa tại chỗ, không tạo String mới mỗi vòng
String csv = sb.toString();                                     // chỉ tạo String một lần ở cuối
```

`StringBuilder` và `StringBuffer` có API giống hệt nhau (`append`, `insert`, `reverse`, `toString`...), chỉ khác ở việc có khóa hay không. Vì sao `StringBuilder` nhanh hơn `+=` trong vòng lặp được phân tích ở phần "Chuyện gì xảy ra khi bạn nối chuỗi?" bên dưới.

**Một String bên trong chứa gì?** Từ Java 9, một object String giữ bốn thứ đáng chú ý:

- **Nội dung chuỗi**, lưu dạng một mảng `byte[]` private, khai báo `final`.
- **Một cờ cho biết cách mã hóa** mảng trên. Nếu mọi ký tự đều thuộc bảng Latin-1 (chữ Latin cơ bản, số, dấu câu) thì mỗi ký tự chiếm 1 byte; nếu có ký tự khác (như tiếng Việt có dấu) thì mỗi ký tự chiếm 2 byte theo UTF-16.
- **Một ô cache hashCode**, cùng một cờ phụ ghi nhớ "đã tính rồi và kết quả là 0", để không phải tính lại.

Việc dùng 1 byte cho mỗi ký tự khi có thể gọi là **compact strings** (JEP 254, Java 9). Vì phần lớn chuỗi trong ứng dụng là ASCII (id, mã, JSON key), thay đổi này giảm gần một nửa bộ nhớ dành cho chuỗi so với Java 8, vốn luôn dùng `char[]` 2 byte mỗi ký tự.

Điều làm String bất biến không phải từ khóa `final` trên field (nó chỉ cấm gán lại mảng khác, không cấm sửa phần tử trong mảng). Điều thật sự quan trọng là mảng nội dung không bao giờ lộ ra ngoài và không có method nào ghi vào nó. Class `String` cũng là `final`, nên không ai viết được class con để phá vỡ cam kết đó.

**Nội dung không đổi thì hashCode cũng không đổi**, nên String chỉ tính hashCode một lần rồi giữ lại. Luồng chạy rất đơn giản. Lần gọi đầu, ô cache đang là 0, nên String tính hash từ mảng byte rồi cất vào ô cache. Những lần sau, ô cache đã khác 0, String trả luôn mà không tính gì. Công thức tính là `s[0]*31^(n-1) + s[1]*31^(n-2) + ... + s[n-1]`, ví dụ `"Aa"` cho `65*31 + 97 = 2112`.

Vậy cờ phụ "kết quả là 0" để làm gì? Có những chuỗi mà hash tính ra đúng bằng 0. Trước Java 13, với những chuỗi này, ô cache bằng 0 mãi mãi và mỗi lần gọi lại phải tính lại từ đầu. Cờ phụ ghi nhớ "đã tính rồi, kết quả là 0" để tránh việc đó.

Bạn có thể thắc mắc: hai thread cùng gọi `hashCode()` lần đầu thì sao, không có khóa nào cả? Comment trong mã nguồn gọi đây là một **data race lành tính**. Hai thread có thể cùng tính và cùng ghi, nhưng vì dữ liệu đầu vào bất biến nên kết quả luôn giống nhau. Ghi đè một giá trị bằng chính giá trị đó thì không hại gì, nên không cần khóa.

**Nếu muốn nhìn luồng này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// java.lang.String.hashCode (nguyên văn, bỏ comment)
public int hashCode() {
    int h = hash;                          // ô cache
    if (h == 0 && !hashIsZero) {           // chưa tính lần nào
        h = isLatin1() ? StringLatin1.hashCode(value)
                       : StringUTF16.hashCode(value);
        if (h == 0) {
            hashIsZero = true;
        } else {
            hash = h;
        }
    }
    return h;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** bốn field của `java.lang.String` là `value` (mảng byte), `coder` (LATIN1 = 0 / UTF16 = 1), `hash`, `hashIsZero`; hàm băm thật nằm ở `StringLatin1.hashCode` / `StringUTF16.hashCode`.

**String pool là gì, và compiler dùng nó thế nào?** **String pool** là một bảng băm giữ *mỗi nội dung chuỗi đúng một object dùng chung*. Mọi literal `"hello"` trong chương trình đều trỏ tới cùng một object trong pool. Từ Java 7, các object này nằm trên heap thường; trước đó chúng nằm trong vùng PermGen có kích thước cố định, nên intern nhiều chuỗi dễ gây `OutOfMemoryError: PermGen space`.

Để biết dòng code nào lấy chuỗi từ pool và dòng nào tạo object mới, cách chắc chắn nhất là xem bytecode mà compiler sinh ra. Đoạn dưới đã chạy `javap -c` thật, comment ở cuối mỗi dòng là bytecode tương ứng:

```java
static String f(String part) {
    String a = "hello";                 // ldc "hello"
    String c = new String("hello");     // new String; dup; ldc "hello"; invokespecial <init>
    final String fp = "hel";
    String d = fp + "lo";               // ldc "hello"  ← compiler đã gộp sẵn
    String e = part + "lo";             // invokedynamic makeConcatWithConstants
    ...
}
```

Có ba lệnh bytecode cần biết để đọc đoạn trên. `ldc` ("load constant") lấy một hằng số từ class, với chuỗi thì nó trả về object chuẩn trong pool. `new` tạo một object mới trên heap. `invokedynamic` ở đây là cách Java 9+ nối chuỗi lúc runtime (sẽ nói ở phần nối chuỗi bên dưới). Bảng sau đối chiếu từng biểu thức với biến `a = "hello"`:

| Biểu thức | Bytecode | Kết quả so với `a` | Vì sao |
|---|---|---|---|
| `"hello"` | `ldc "hello"` | `a == "hello"` → true | `ldc` lấy object chuẩn từ pool (tạo nếu chưa có, lần đầu được resolve). |
| `new String("hello")` | `new` + `ldc` + constructor | `a == c` → false | `ldc` vẫn đảm bảo literal ở pool, rồi `new` tạo thêm một object khác trên heap. Đây là lý do câu trả lời là "tối đa 2 object". |
| `fp + "lo"` với `final String fp` | `ldc "hello"` | true | `fp` là **compile-time constant** (biến `final` khởi tạo bằng hằng), compiler tính luôn, không còn phép nối lúc chạy. |
| `part + "lo"` | `invokedynamic` | false | Nối lúc runtime luôn tạo object mới, ngoài pool. |
| `(part + "lo").intern()` | `invokevirtual intern` | true | `intern()` tra pool, có thì trả object có sẵn, chưa có thì thêm vào và trả về. |

Dòng đáng chú ý nhất là `fp + "lo"`. Chỉ một chữ `final` quyết định kết quả: thử bỏ `final` ở `fp`, dòng `d` sẽ chuyển từ `ldc` sang `invokedynamic`, và `a == d` đổi từ true thành false. Đây chính là thí nghiệm trong `StringPoolDemo`. Bài học rút ra là `==` trên String phụ thuộc vào những chi tiết biên dịch rất mong manh, nên đừng bao giờ dựa vào nó.

**Chuyện gì xảy ra khi bạn nối chuỗi?** Từ Java 9 (JEP 280), một biểu thức như `a + b + c` được biên dịch thành **một** lệnh `invokedynamic` gọi tới một "nhà máy nối chuỗi" trong JDK. Lần đầu chạy, JVM sinh ra một đoạn mã nối tối ưu cho đúng kiểu biểu thức này: tính trước tổng độ dài, cấp mảng kết quả một lần, rồi chép các phần vào. Vì vậy nối chuỗi bằng `+` trên **một dòng** là hoàn toàn ổn, không cần đổi sang StringBuilder.

Vấn đề chỉ xuất hiện trong vòng lặp. Mỗi vòng `csv += line` là một phép nối độc lập: nó tạo một String mới, chép toàn bộ nội dung `csv` cũ sang, rồi thêm dòng mới. `csv` càng dài thì mỗi vòng càng phải chép nhiều. Với mỗi dòng dài L ký tự:

| Vòng | Độ dài `csv` trước | Số ký tự phải copy |
|---|---|---|
| 1 | 0 | ~L |
| 2 | L | ~2L |
| k | (k−1)L | ~kL |
| Tổng n vòng | | ~L·n²/2 → **O(n²)** |

Dòng cuối của bảng là tổng L·(1 + 2 + ... + n). Hệ quả thực tế: gấp đôi số dòng thì lượng dữ liệu phải chép tăng gấp bốn.

`StringBuilder` giải quyết bằng cách giữ một mảng đệm **có thể sửa**. Mỗi lần `append`, nó ghi tiếp vào cuối mảng, không chép lại phần đã có. Khi mảng đầy, nó cấp mảng mới khoảng gấp đôi rồi chép sang. Đây là cùng ý tưởng với ArrayList ở mục 3.2, chỉ khác hệ số tăng (ArrayList tăng 1,5 lần). Capacity mặc định là 16; đo thật, append 17 ký tự thì capacity nhảy lên 34 (tức 16 × 2 + 2). Vì mỗi lần cấp lại thì mảng gấp đôi, số lần cấp lại chỉ là O(log n), và tổng chi phí là **O(n)**.

Số liệu đo trên máy này (JDK 26, không dùng JMH nên chỉ để thấy bậc độ lớn):

- Nối 10.000 lần chuỗi `"x"`: `+=` mất 16 ms, StringBuilder mất 0,6 ms.
- Nối 50.000 lần: `+=` mất 308 ms, StringBuilder mất 0,4 ms.

Để ý cột `+=`: n tăng 5 lần mà thời gian tăng khoảng 19 lần, đúng dáng của một thuật toán bậc hai.

Còn `StringBuffer`? Đó là phiên bản có từ Java 1.0 của StringBuilder, với mọi method đều `synchronized`. Gần như không có lý do dùng nó. Một chuỗi đang được xây dựng hiếm khi có nhiều thread cùng ghi vào, và nếu có thì thứ tự các đoạn append từ các thread khác nhau cũng chẳng có nghĩa gì.

> 📎 **Để tra mã nguồn (không cần thuộc):** bảng pool trong HotSpot tên là `StringTable` (cũng là tên trong `-XX:StringTableSize`, `jcmd <pid> VM.stringtable`); "nhà máy nối chuỗi" là `java.lang.invoke.StringConcatFactory.makeConcatWithConstants`; mảng đệm của StringBuilder nằm ở lớp cha `AbstractStringBuilder` (field `value`, cấp lại trong `newCapacity`).

### 2.3. Vì sao thiết kế như vậy — trade-off

**Vì sao String được thiết kế bất biến?** Đây là câu hỏi gần như chắc chắn gặp, và câu trả lời tốt nên nêu được bốn lý do cùng cái giá phải trả.

1. **Để String pool khả thi.** Hàng nghìn chỗ trong chương trình cùng dùng chung một object `"FILLED"`. Điều đó chỉ an toàn khi không ai sửa được object đó; nếu một chỗ sửa được, mọi chỗ khác bị đổi theo.
2. **Để bảo mật.** Rất nhiều API kiểm tra một chuỗi rồi mới dùng nó: `ClassLoader.loadClass(name)` kiểm tra tên class, `new FileInputStream(path)` kiểm tra quyền trên đường dẫn, driver JDBC kiểm tra URL kết nối. Nếu chuỗi sửa được, kẻ xấu có thể đổi nội dung đúng vào khoảng giữa lúc kiểm tra và lúc dùng. Kiểu lỗi này có tên là **TOCTOU** (time-of-check to time-of-use).
3. **Để thread-safe mà không cần làm gì.** Không ai ghi được thì không cần đồng bộ, nên truyền chuỗi qua lại giữa các thread thoải mái.
4. **Để cache được hashCode.** String là loại key phổ biến nhất của HashMap, nên tính hash một lần rồi dùng mãi là lợi ích rất lớn.

Cái giá là mọi thao tác "sửa" chuỗi đều tạo object mới và sinh rác. StringBuilder tồn tại chính để bù cho điểm này khi bạn cần xây dựng chuỗi từng phần.

**Vì sao từ Java 7u6, `substring` lại chép mảng?** Trước bản cập nhật đó, `substring` không chép gì cả: chuỗi con dùng chung mảng `char[]` với chuỗi gốc, chỉ ghi thêm vị trí bắt đầu và độ dài. Cách đó rất nhanh nhưng gây rò bộ nhớ khó thấy. Ví dụ bạn đọc một file 10 MB vào một chuỗi, cắt lấy 10 ký tự rồi bỏ chuỗi gốc đi. Chuỗi con 10 ký tự vẫn giữ cả mảng 10 MB sống, vì nó đang tham chiếu tới mảng đó. Từ 7u6, `substring` chép riêng phần cần lấy. Mỗi lần gọi tốn thêm thời gian tỉ lệ với độ dài chuỗi con, nhưng không còn giữ mảng lớn ngoài ý muốn. Đây là một ví dụ rõ ràng của việc đánh đổi tốc độ lấy bộ nhớ.

**Vì sao không intern mọi chuỗi cho tiết kiệm?** `intern()` phải tra một bảng băm dùng chung cho cả JVM. Nếu bạn intern hàng triệu chuỗi khác nhau, như id request hay UUID, bảng đó phình to và tốn CPU, mà chẳng tiết kiệm được gì vì các chuỗi đó vốn không trùng nhau. Intern chỉ có ích khi có một tập nhỏ giá trị lặp lại rất nhiều lần, như mã chứng khoán hay mã tiền tệ. Kể cả khi đó, một enum hoặc một `Map<String,String>` tự quản thường rõ ràng hơn.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: so sánh String bằng `==`.** Lỗi này khó thấy vì không có exception nào cả. Triệu chứng chỉ là một nhánh `if` "thỉnh thoảng" không chạy, và bạn chỉ phát hiện qua dữ liệu sai. May là công cụ bắt được nó: cả SonarQube lẫn IntelliJ đều có inspection cảnh báo so sánh String bằng `==`. Cách sửa là dùng `"FILLED".equals(status)`, đặt literal bên trái để không bị `NullPointerException` khi `status` là null, hoặc dùng `Objects.equals(a, b)`. Tốt hơn nữa là đổi trạng thái thành enum. Với enum thì `==` lại đúng, vì mỗi hằng enum chỉ có duy nhất một instance trong JVM.

**Sự cố 2: nối chuỗi trong vòng lặp hoặc trong câu log.** Triệu chứng là một job batch chậm dần khi dữ liệu lớn lên, GC cho vùng nhớ đối tượng mới (young generation) chạy liên tục, thấy được trong GC log (bật bằng `-Xlog:gc`) hoặc metric `jvm.gc.pause` của Micrometer. Khi chạy profiler như async-profiler hay JFR, bạn sẽ thấy phần lớn CPU nằm ở các hàm chép mảng. Cách sửa: dùng StringBuilder với capacity ước lượng trước, hoặc `String.join`, `Collectors.joining`. Nếu kết quả cuối cùng là ghi ra file, hãy ghi thẳng ra `Writer` thay vì gom tất cả vào một chuỗi khổng lồ.

Một biến thể hay gặp nằm trong câu log: `log.debug("Order: " + order)`. Dù mức DEBUG đang tắt và dòng log không bao giờ được in, phép nối vẫn chạy, kéo theo cả việc gọi `order.toString()` có thể khá nặng. Hãy dùng placeholder: `log.debug("Order: {}", order)`. Khi đó thư viện log kiểm tra mức log trước, và chỉ dựng chuỗi khi thật sự cần in.

**Sự cố 3: heap đầy những chuỗi trùng nhau.** Giả sử service nạp 5 triệu bản ghi giao dịch từ DB, mỗi bản ghi có `currency = "VND"` và `status = "FILLED"`. Mỗi lần JDBC đọc một giá trị là một object String mới, nên bạn có 5 triệu object `"VND"` giống hệt nhau. Để thấy điều này, lấy heap dump bằng `jcmd <pid> GC.heap_dump file.hprof` rồi mở bằng Eclipse MAT; tính năng tìm chuỗi trùng lặp của MAT sẽ cho thấy hàng triệu bản sao của vài giá trị. Cách sửa tốt nhất là đổi các field đó sang enum. Nếu không đổi được code, có thể bật `-XX:+UseStringDeduplication`: GC sẽ tự tìm các chuỗi sống lâu có nội dung giống nhau và cho chúng dùng chung một mảng `byte[]`. Tùy chọn này có ở G1 từ 8u20, và từ Java 18 được mở rộng sang các GC khác.

**Sự cố 4: giữ mật khẩu trong String.** Vì String bất biến, bạn không có cách nào xóa nội dung của nó sau khi dùng xong. Mật khẩu nằm nguyên trên heap cho tới khi GC dọn, và có thể bị lộ nếu ai đó lấy được heap dump. Đó là lý do các API nhạy cảm như `JPasswordField.getPassword()` hay `KeyStore` dùng `char[]`: dùng xong bạn có thể ghi đè mảng bằng toàn số 0.

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `new String("abc")` tạo mấy object?** Đáp: Tối đa hai. Object thứ nhất là literal `"abc"`, được đưa vào pool vào lần đầu lệnh `ldc` của nó chạy, nếu pool chưa có sẵn. Object thứ hai do `new` tạo, và `new` thì luôn tạo object mới trên heap. Nếu trước đó pool đã có `"abc"` thì dòng này chỉ tạo đúng một object. Thêm một chi tiết: trong JDK hiện đại, object mới dùng chung mảng `byte[]` với literal, nên nội dung không bị chép lại.

**Hỏi: `String s = "a" + "b" + "c";` tạo mấy object lúc runtime?** Đáp: Phép nối không tạo object nào cả. Cả biểu thức chỉ gồm hằng số, nên nó là compile-time constant: compiler tự gộp thành literal `"abc"` và sinh đúng một lệnh `ldc`. Chỉ khi trong biểu thức có một biến không phải hằng thì mới có lệnh `invokedynamic` nối chuỗi lúc runtime.

**Hỏi: String pool nằm ở đâu? Có bị GC dọn không?** Đáp: Từ Java 7, các object chuỗi trong pool nằm trên heap thường, còn bảng tra cứu là một cấu trúc native bên trong JVM. Chuỗi đã intern mà không còn ai tham chiếu tới thì vẫn được GC dọn như object bình thường. Bạn có thể chỉnh số ô của bảng bằng `-XX:StringTableSize`, và xem thống kê bằng `jcmd <pid> VM.stringtable`.

**Hỏi: Vì sao `switch` trên String hoạt động được, có nhanh không?** Đáp: Compiler biến nó thành hai bước. Bước một là `switch` trên `hashCode()` của chuỗi, để nhảy nhanh tới nhánh có khả năng đúng. Bước hai là gọi `equals` trong nhánh đó, để loại trường hợp hai chuỗi khác nhau nhưng trùng hash, như "Aa" và "BB". Vì hashCode của String đã được cache, cách này khá nhanh.

**Hỏi: StringBuilder có thread-safe không? Dùng chung một StringBuilder cho nhiều thread thì sao?** Đáp: Không thread-safe. Hai thread cùng `append` có thể ghi đè lên nhau, hoặc gây `ArrayIndexOutOfBoundsException` khi một thread đang mở rộng mảng trong lúc thread kia ghi. Nhưng câu trả lời ở mức senior không phải là "vậy dùng StringBuffer". Câu trả lời đúng là thiết kế lại để mỗi thread có builder riêng, thường chỉ cần là một biến local.

**Hỏi: Text block (Java 15) và các method `strip`, `isBlank`, `repeat` có gì đáng nói?** Đáp: Text block `"""..."""` cho phép viết chuỗi nhiều dòng như SQL hay JSON mà không cần `\n` và dấu `+`; compiler tự bỏ phần thụt lề chung của các dòng. `strip()` (Java 11) xóa khoảng trắng theo định nghĩa của Unicode, khác `trim()` chỉ xóa các ký tự có mã nhỏ hơn hoặc bằng dấu cách. `isBlank()`, `lines()`, `repeat()` (cũng Java 11) thay thế nhiều hàm tiện ích mà trước đây ai cũng tự viết.

### 2.6. Trả lời mẫu

**Bản 30 giây.** *"String bất biến vì bốn lý do: để pool chia sẻ chuỗi được an toàn, để bảo mật khi một chuỗi được kiểm tra quyền rồi mới dùng, để thread-safe mà không cần khóa, và để cache được hashCode. Literal và hằng số lúc biên dịch nằm trong String pool, còn `new String` hay nối chuỗi lúc runtime thì tạo object mới, nên so sánh chuỗi lúc nào cũng phải dùng equals. Nối chuỗi trong vòng lặp thì phải dùng StringBuilder, vì mỗi vòng `+=` chép lại toàn bộ chuỗi cũ, tổng cộng thành O(n²)."*

**Bản 2 phút.** *"String là class final, giữ nội dung trong một mảng byte private không bao giờ lộ ra ngoài. Từ Java 9, nếu chuỗi chỉ có ký tự Latin-1 thì mỗi ký tự chỉ tốn một byte, gọi là compact strings.*

*Tính bất biến mang lại bốn lợi ích. Pool chia sẻ được an toàn. Bảo mật tốt hơn, vì đường dẫn file hay tên class không thể bị đổi sau khi đã kiểm tra. Thread-safe mà không cần khóa. Và hashCode được cache, điều rất quan trọng vì String là loại key phổ biến nhất của HashMap.*

*Ở mức bytecode, mỗi literal được nạp bằng một lệnh lấy object chuẩn từ pool (lệnh `ldc`, nói thêm được thì là điểm cộng). `new String("hello")` vẫn nạp literal đó rồi tạo thêm một object nữa, nên tối đa là hai object. Nếu nối với một biến `final` khởi tạo bằng hằng, compiler gộp luôn lúc biên dịch; còn nối với biến thường thì là `invokedynamic`, tạo chuỗi mới lúc chạy. Vì vậy `==` chỉ tình cờ đúng với literal. Tôi luôn so sánh bằng equals, hoặc tốt hơn là đổi các giá trị trạng thái thành enum.*

*Về nối chuỗi, từ Java 9 dấu cộng trên một dòng đã được tối ưu qua `invokedynamic` nên cứ dùng thoải mái. Nhưng trong vòng lặp thì mỗi vòng chép lại toàn bộ chuỗi cũ; tôi từng đo 50 nghìn lần nối mất khoảng 300 ms, so với dưới 1 ms khi dùng StringBuilder. Cái giá của bất biến là sinh nhiều rác, nên với dữ liệu lớn tôi để ý chuỗi trùng lặp trên heap, và xử lý bằng enum hoặc bật string deduplication."*

▶ Chạy thử: [`oop/StringPoolDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/oop/StringPoolDemo.java) — bỏ `final` ở biến `prefix` để thấy `a == d` từ true thành false.
📖 Bản full: [Phần 4 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-4-string-string-pool-immutability-stringbuilder)

---

## 3. ArrayList vs LinkedList

**Interviewer muốn kiểm tra gì.** Câu *"ArrayList khác LinkedList thế nào, khi nào dùng cái nào?"* nghe rất cơ bản, nhưng thực ra là câu dùng để lọc người. Nếu bạn trả lời bằng bảng Big-O kiểu "chèn nhiều thì dùng LinkedList", đó là câu trả lời sách vở. Ở mức senior, bạn cần giải thích được vì sao trong thực tế ArrayList gần như luôn thắng, dựa trên ba điều: cách CPU đọc bộ nhớ, lượng bộ nhớ mỗi phần tử tốn thêm, và chi phí phải *tìm tới* vị trí trước khi chèn. Tốt nhất là kèm theo số liệu đo được.

### 3.1. Bài toán cụ thể

Một màn hình sổ lệnh (order book) giữ danh sách các lệnh đang chờ khớp, sắp xếp theo giá. Một dev chọn `LinkedList<Order>` với lập luận: "lệnh mới liên tục được chèn vào giữa danh sách, mà LinkedList chèn là O(1)". Code trông như sau:

```java
List<Order> book = new LinkedList<>();
void insert(Order o) {
    int pos = findPosition(o);           // tìm vị trí theo giá
    book.add(pos, o);                    // "O(1)"?
}
for (int i = 0; i < book.size(); i++) render(book.get(i)); // vòng lặp hiển thị
```

Kết quả là màn hình chậm hơn so với dùng ArrayList tới hàng chục lần. Lập luận "chèn O(1)" sai ở chỗ nó bỏ qua bước tìm đường: `add(pos, o)` của LinkedList phải đi từ đầu (hoặc từ cuối) qua từng node cho tới vị trí `pos` rồi mới chèn được, nên thực tế là O(n). Vòng lặp hiển thị còn tệ hơn: mỗi lần `get(i)` trên LinkedList là O(n), nên cả vòng thành O(n²). Mục 3.2 giải thích tận gốc vì sao.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

Để so sánh hai cấu trúc này một cách có cơ sở, trước hết cần biết mỗi cái cất dữ liệu ra sao trong bộ nhớ. Mọi khác biệt về tốc độ đều bắt nguồn từ đó.

**Cần nhớ:** capacity, amortized O(1), hệ số tăng 1,5 lần, `System.arraycopy`, cache line, `ArrayDeque`.

**Bảng độ phức tạp mà interviewer chờ bạn nói ra đầu tiên.** Đây là câu trả lời "sách vở" cho từng thao tác. Nó đúng về lý thuyết, và bạn vẫn phải nói được nó trước, rồi mới giải thích vì sao thực tế khác đi. Mọi dòng trong bảng sẽ được giải thích ở phần bên dưới:

| Thao tác | ArrayList | LinkedList | Ghi chú |
|---|---|---|---|
| `get(i)` / `set(i, x)` | **O(1)** | O(n) | LinkedList phải đi bộ qua các node (tối đa n/2 bước) |
| `add(x)` vào cuối | **amortized O(1)** | O(1) | ArrayList thỉnh thoảng phải nới mảng |
| `add(0, x)` / `remove(0)` ở đầu | O(n) | **O(1)** | ArrayList phải dịch cả mảng |
| `add(i, x)` / `remove(i)` ở giữa | O(n) (dịch mảng) | O(n) (đi bộ tới vị trí) | Cả hai O(n), nhưng ArrayList nhanh hơn nhiều trong thực tế |
| `iterator.remove()` / `listIterator.add()` khi đã đứng ở vị trí | O(n) | **O(1)** | Trường hợp duy nhất LinkedList thật sự thắng |
| `contains(x)` / `indexOf(x)` | O(n) | O(n) | Cả hai duyệt tuần tự và gọi `equals` |
| Bộ nhớ thêm cho mỗi phần tử | ~4–6 byte | ~24 byte | Tính ở phần "tốn bộ nhớ" bên dưới |

Đọc bảng theo cột: ArrayList thắng ở truy cập theo index, LinkedList thắng ở thao tác ở hai đầu và khi đã đứng sẵn tại vị trí. Điều bảng **không** cho thấy là hằng số ẩn sau mỗi chữ O, và đó mới là thứ quyết định tốc độ thật.

**ArrayList bên trong là một mảng bình thường.** Nó chỉ giữ hai thứ: một mảng `Object[]` để chứa phần tử, và một biến `size` cho biết đang có bao nhiêu phần tử thật. Hai con số này thường khác nhau. Mảng luôn được cấp **dư** một ít ô trống để lần `add` sau có chỗ đặt vào ngay. Số ô của mảng gọi là **capacity** (sức chứa), còn `size` là số ô đã dùng. Ví dụ một ArrayList có `size = 7` có thể đang nằm trên một mảng 10 ô, trong đó 3 ô cuối còn trống.

Vì là mảng, việc lấy phần tử thứ `i` rất đơn giản: máy tính lấy địa chỉ đầu mảng cộng với `i` nhân kích thước một ô là ra ngay vị trí cần đọc, không phải duyệt gì cả. Đó là lý do `get(i)` của ArrayList là O(1).

**Chuyện gì xảy ra khi mảng đầy?** Mảng trong Java có kích thước cố định, không kéo dài ra được. Nên khi bạn `add` mà mọi ô đã dùng hết, ArrayList phải làm ba việc: cấp một mảng **mới to hơn**, chép toàn bộ phần tử từ mảng cũ sang, rồi bỏ mảng cũ cho GC dọn. Việc "nới mảng" này có hai trường hợp:

- **Lần `add` đầu tiên.** Khi bạn viết `new ArrayList<>()`, JDK chưa cấp mảng nào cả. Nó trỏ tới một mảng rỗng có sẵn, và mọi ArrayList mới tạo đều dùng chung mảng rỗng này. Mục đích là tiết kiệm: trong thực tế có rất nhiều list được tạo ra rồi không bao giờ được thêm gì vào, cấp sẵn 10 ô cho chúng là lãng phí. Chỉ đến lần `add` đầu tiên, JDK mới thấy mảng hiện tại chính là mảng rỗng dùng chung đó và cấp một mảng thật **10 ô**.
- **Những lần đầy sau đó.** Capacity mới được tính bằng `cũ + (cũ >> 1)`. Phép `>> 1` là dịch phải một bit, tức chia đôi. Vậy mảng mới bằng **1,5 lần** mảng cũ. Rồi `Arrays.copyOf` cấp mảng mới và chép dữ liệu sang.

Nếu bạn `add` liên tục từ một list rỗng, capacity sẽ tăng như sau: 10 → 15 → 22 → 33 → 49 → 73 → 109 → 163 → 244. Mỗi lần nhảy là một lần chép cả mảng.

**Nếu muốn nhìn hai trường hợp này trong mã nguồn** (để đối chiếu, không cần nhớ tên biến):

```java
// java.util.ArrayList.grow (mã nguồn JDK, nguyên văn)
private Object[] grow(int minCapacity) {
    int oldCapacity = elementData.length;
    if (oldCapacity > 0 || elementData != DEFAULTCAPACITY_EMPTY_ELEMENTDATA) {   // những lần đầy sau
        int newCapacity = ArraysSupport.newLength(oldCapacity,
                minCapacity - oldCapacity, /* minimum growth */
                oldCapacity >> 1           /* preferred growth */);
        return elementData = Arrays.copyOf(elementData, newCapacity);
    } else {                                                                      // lần add đầu tiên
        return elementData = new Object[Math.max(DEFAULT_CAPACITY, minCapacity)];
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** mảng chứa phần tử là field `elementData`; mảng rỗng dùng chung là `DEFAULTCAPACITY_EMPTY_ELEMENTDATA`; số 10 là `DEFAULT_CAPACITY`; method nới mảng là `grow` (tính độ dài mới qua `ArraysSupport.newLength`).

**Chép cả mảng nghe đắt, sao vẫn nói `add` là O(1)?** Vì những lần chép đó ngày càng thưa. Mảng 10 ô đầy thì chép 10 phần tử, nhưng sau đó có 5 lần `add` "miễn phí". Mảng 1.000 ô đầy thì chép 1.000 phần tử, nhưng sau đó có 500 lần `add` miễn phí. Cộng hết lại, thêm n phần tử thì tổng số lần chép chỉ cỡ 2n đến 3n. Chia đều cho n lần `add`, mỗi lần tốn trung bình một hằng số. Cách tính "chia đều chi phí cho nhiều lần" này gọi là **amortized O(1)** (O(1) khấu hao). Có những lần `add` riêng lẻ chậm hẳn (lần phải chép), nhưng tính trung bình thì nhanh.

**Xóa ở giữa thì sao?** Mảng không được có "lỗ" ở giữa, nên xóa phần tử ở vị trí `i` thì mọi phần tử phía sau phải dịch sang trái một ô để lấp chỗ trống, rồi ô cuối được gán `null`. Đoạn mã nguồn dưới chỉ có ba ý đó, comment tiếng Việt đánh dấu từng ý:

```java
// java.util.ArrayList.fastRemove (mã nguồn JDK, nguyên văn)
private void fastRemove(Object[] es, int i) {
    modCount++;                                       // đánh dấu list vừa bị sửa (dùng cho fail-fast, xem mục 4)
    final int newSize;
    if ((newSize = size - 1) > i)
        System.arraycopy(es, i + 1, es, i, newSize - i); // dịch phần đuôi sang trái 1 ô
    es[size = newSize] = null;                        // xóa tham chiếu ở ô cuối
}
```

Về lý thuyết đây là O(n), vì càng nhiều phần tử phía sau thì càng phải dịch nhiều. Nhưng trên thực tế nó nhanh hơn bạn nghĩ. `System.arraycopy` không chép từng phần tử bằng vòng lặp Java. JVM nhận ra method này và thay nó bằng một đoạn mã máy chuyên dùng để chép một khối bộ nhớ liền nhau, giống `memmove` trong C. Kỹ thuật "JVM thay một method bằng mã máy viết sẵn" này gọi là **intrinsic**. Nhờ vậy dịch vài nghìn phần tử chỉ mất cỡ micro giây.

Dòng cuối gán `null` vào ô vừa bỏ trống cũng có lý do. Nếu không xóa, mảng vẫn giữ tham chiếu tới object cũ, và GC sẽ không bao giờ dọn được object đó dù list không còn dùng nó nữa. Đây là một dạng rò bộ nhớ.

**LinkedList thì hoàn toàn khác: không có mảng nào cả.** Mỗi phần tử được bọc trong một object riêng gọi là **node**. Node chứa ba thứ: giá trị, tham chiếu tới node phía sau (next), và tham chiếu tới node phía trước (prev). Bản thân LinkedList chỉ nhớ node đầu, node cuối và số phần tử. Các node này được tạo ra mỗi lần bạn `add`, nên chúng nằm rải rác ở các chỗ khác nhau trên heap và nối với nhau bằng tham chiếu.

```
first                                                    last
  │                                                        │
  ▼                                                        ▼
┌──────────┐     ┌──────────┐     ┌──────────┐     ┌──────────┐
│ item: A  │◀───▶│ item: B  │◀───▶│ item: C  │◀───▶│ item: D  │
└──────────┘     └──────────┘     └──────────┘     └──────────┘
 (ở địa chỉ       (ở một chỗ        (chỗ khác        (chỗ khác
  0x1000)          0x8F20)           0x3A40)          0xC110)
```

Hệ quả là LinkedList **không có cách nào nhảy thẳng tới phần tử thứ `i`**. Muốn lấy phần tử thứ 3, nó phải bắt đầu từ node đầu, đi theo next ba lần. JDK có tối ưu một chút: nếu `i` nằm ở nửa sau thì đi lùi từ node cuối, nên tối đa chỉ phải đi n/2 bước. Nhưng n/2 vẫn là O(n). Đây chính là lý do vòng lặp `for (i...) list.get(i)` ở mục 3.1 biến thành O(n²): mỗi lần `get` lại đi bộ từ đầu.

Ngược lại, khi bạn **đã đứng sẵn** ở một node (ví dụ đang duyệt bằng iterator), chèn hay xóa ở đó chỉ cần sửa vài tham chiếu next/prev của hai node bên cạnh. Đây là chỗ duy nhất LinkedList thật sự nhanh. Phần lớn người ta nhớ nhầm "LinkedList chèn O(1)" mà quên mất điều kiện "đã đứng sẵn ở đó".

> 📎 **Để tra mã nguồn (không cần thuộc):** xóa ở giữa của ArrayList là `fastRemove`; node của LinkedList là class `LinkedList.Node` (field `item`, `next`, `prev`), list giữ `first`, `last`, `size`; method "đi bộ" tới node thứ i (chọn đi từ đầu hay từ cuối) là `LinkedList.node(int)`.

**Hai cách cất dữ liệu này tốn bộ nhớ khác nhau bao nhiêu?** Hãy tính cho một phần tử, chưa kể bản thân object `Order` (phần đó hai bên như nhau).

- Với ArrayList, mỗi phần tử chỉ chiếm **một ô trong mảng**, tức một tham chiếu. Trên JVM 64-bit với heap dưới 32 GB (trường hợp phổ biến), JVM nén tham chiếu xuống còn 4 byte. Kỹ thuật này gọi là **compressed oops**. Cộng thêm phần ô trống dự phòng (tối đa khoảng một phần ba), trung bình mỗi phần tử tốn khoảng 4 đến 6 byte.
- Với LinkedList, mỗi phần tử cần **một object node riêng**. Mỗi object trong Java có một phần đầu (**object header**) 12 byte để JVM ghi thông tin quản lý như kiểu của object, trạng thái khóa, tuổi cho GC. Cộng thêm ba tham chiếu (giá trị, next, prev), mỗi cái 4 byte, ra 24 byte. Con số này đã là bội số của 8, nên không phải đệm thêm (JVM luôn làm tròn kích thước object lên bội số của 8 byte). Vậy mỗi phần tử tốn **24 byte**.

| | ArrayList | LinkedList |
|---|---|---|
| Tốn thêm cho mỗi phần tử | Một ô mảng 4 byte, cộng phần ô trống dự phòng | Một object node 24 byte |
| Dữ liệu nằm ở đâu | Một khối liền nhau | Mỗi node một chỗ, rải rác trên heap |
| Với 1 triệu phần tử | Khoảng 4–6 MB | Khoảng 24 MB, và thêm 1 triệu object mà GC phải duyệt |

**Nhưng lý do lớn nhất khiến ArrayList nhanh lại không nằm ở Big-O mà ở cách CPU đọc bộ nhớ.** Đọc RAM rất chậm so với tốc độ CPU: mỗi lần phải xuống RAM tốn cỡ 100 nano giây, trong khi đọc từ bộ nhớ đệm L1 nằm ngay trong CPU chỉ mất khoảng 1 nano giây. Để bớt phải xuống RAM, CPU dùng hai mẹo:

1. Mỗi lần xuống RAM, CPU không lấy đúng vài byte cần đọc mà kéo cả một khối 64 byte gọi là **cache line** lên bộ nhớ đệm, vì đoán rằng dữ liệu nằm cạnh nhau sẽ sớm được dùng tới.
2. Khi thấy chương trình đọc các địa chỉ liên tiếp, một bộ phận gọi là **prefetcher** sẽ chủ động kéo trước những cache line tiếp theo, trước cả khi chương trình hỏi tới.

Duyệt ArrayList tận dụng được cả hai mẹo. Các tham chiếu nằm liền nhau trong mảng, nên một cache line 64 byte chứa sẵn 16 tham chiếu, và prefetcher kéo trước những đoạn tiếp theo. CPU gần như không phải chờ RAM.

Duyệt LinkedList thì làm hỏng cả hai. Node tiếp theo nằm ở một địa chỉ bất kỳ, nên cache line vừa kéo lên chỉ dùng được cho đúng một node. Tệ hơn, CPU phải đọc xong node hiện tại thì mới biết địa chỉ của node sau (nằm trong tham chiếu next), nên prefetcher không có gì để đoán trước. Kiểu "đọc một con trỏ mới biết phải đi đâu tiếp" này gọi là **pointer chasing**. Gần như mỗi bước đi đều phải chờ RAM 100 nano giây.

> 💡 **Hình dung đời thường**: ArrayList giống một cuốn sổ, các trang đóng liền nhau, lật trang nào cũng thấy trang kế tiếp ngay bên cạnh. LinkedList giống một trò truy tìm kho báu: mỗi mảnh giấy chỉ ghi "mảnh tiếp theo nằm ở chỗ X", bạn phải chạy tới X mới đọc được mảnh sau. Dù số mảnh giấy như nhau, đọc sổ vẫn nhanh hơn nhiều.

**Số liệu đo thật** bằng `ArrayListVsLinkedListDemo` (50.000 phần tử, 2.000 thao tác, không phải JMH nên chỉ xem bậc độ lớn):

| Thao tác | ArrayList | LinkedList | Giải thích |
|---|---|---|---|
| `get(i)` ngẫu nhiên | 221 µs | 38.002 µs | O(1) so với O(n) đi node. |
| `add(size/2, x)` | 3.926 µs | 67.701 µs | Cả hai O(n), nhưng ArrayList dịch khối liền nhau bằng arraycopy, LinkedList nhảy 25.000 node rải rác. |
| `ListIterator.add` khi đã đứng ở giữa | 3.324 µs | 133 µs | Trường hợp LinkedList thắng rõ: vị trí đã có sẵn, chỉ nối lại vài con trỏ. |
| `add(0, x)` chèn đầu | 7.337 µs | 89 µs | ArrayList phải dịch cả mảng; nhưng cần thêm/bớt ở đầu thì dùng `ArrayDeque`. |

### 3.3. Vì sao thiết kế như vậy — trade-off

**Vì sao ArrayList tăng 1,5 lần mà không gấp đôi?** Hệ số tăng là một sự đánh đổi giữa thời gian và bộ nhớ. Với hệ số 2, số lần phải chép mảng ít hơn, nhưng ngay sau mỗi lần mở rộng, một nửa mảng (50%) là ô trống. Với hệ số 1,5, phần ô trống tối đa chỉ khoảng một phần ba (33%), và `add` vẫn là amortized O(1). Cái giá là phải chép nhiều lần hơn một chút. Không có đáp án tuyệt đối ở đây, mỗi thư viện tự chọn: `List<T>` của .NET và chính `StringBuilder` của Java chọn gấp đôi.

**Đã chậm như vậy, sao LinkedList vẫn tồn tại?** Vì nó có một lợi thế thật, dù hẹp. LinkedList implement cả `List` lẫn `Deque` (hàng đợi hai đầu), và nó thật sự nhanh khi bạn **đã đứng sẵn ở vị trí** cần sửa, thông qua một `ListIterator`, rồi sửa rất nhiều lần tại đó. Trường hợp như vậy hiếm. Còn nếu bạn cần một hàng đợi hay stack, `ArrayDeque` làm tốt hơn: nó dùng một mảng vòng (mảng mà đầu và cuối nối vòng với nhau), nhanh hơn và tốn ít bộ nhớ hơn LinkedList.

**Vậy khi nào chọn cái nào?** Quy tắc thực tế khá đơn giản:

- Dùng ArrayList cho hầu hết mọi trường hợp.
- Dùng `ArrayDeque` khi cần queue hoặc stack.
- Khi biết trước số phần tử, tạo bằng `new ArrayList<>(n)` để tránh các lần chép mảng.
- Chỉ dùng LinkedList khi bạn đã đo và thấy lợi ích thật, thường là những thuật toán vừa duyệt vừa sửa tại chỗ bằng iterator trên một danh sách rất dài.

> 💡 Liên hệ .NET: `List<T>` của C# tương đương ArrayList (chỉ khác là tăng gấp đôi), `LinkedList<T>` tương đương LinkedList. Kết luận thực tế y hệt bên Java.

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: duyệt bằng `get(i)` trên một List mà bạn không biết là loại gì.** Bạn viết một method nhận tham số `List<T>` và duyệt bằng index `for (i...) list.get(i)`. Với ArrayList thì ổn, nhưng một ngày người gọi truyền vào LinkedList. Triệu chứng là API chậm dần theo bậc hai khi dữ liệu lớn lên. Profiler sẽ cho thấy method nội bộ "đi bộ tới node thứ i" của LinkedList chiếm phần lớn CPU (tên method ở dòng 📎 trong 3.2). Có hai cách sửa. Cách đơn giản là duyệt bằng for-each, vì for-each dùng iterator đi tuần tự từng node, tổng chỉ O(n). Cách thứ hai là kiểm tra `list instanceof RandomAccess`. `RandomAccess` là một interface đánh dấu, không có method nào, chỉ để báo "list này truy cập theo index nhanh". ArrayList implement nó, LinkedList thì không. Các thuật toán trong class `Collections` của JDK cũng dựa vào interface này để chọn cách duyệt.

**Sự cố 2: bộ nhớ tăng vọt khi xây một list rất lớn.** Giả sử bạn đổ 10 triệu bản ghi vào một `new ArrayList<>()`. Mỗi lần mảng đầy và phải mở rộng, mảng cũ và mảng mới (to gấp 1,5) cùng tồn tại trong lúc chép, tức tạm thời cần khoảng 2,5 lần kích thước mảng. Cộng với việc chép đi chép lại nhiều lần, bạn có thể gặp `OutOfMemoryError` với stack trace nằm ở `Arrays.copyOf`, dù tính ra dữ liệu "vừa đủ" heap. Cách sửa là cấp trước dung lượng bằng `new ArrayList<>(expected)`. Tốt hơn nữa là xử lý theo lô hoặc theo stream thay vì gom hết vào bộ nhớ.

**Sự cố 3: `remove(int)` và `remove(Object)` với `List<Integer>`.** List có hai method `remove`: một nhận index kiểu `int`, một nhận phần tử kiểu `Object`. Khi bạn viết `ids.remove(1)`, compiler phải chọn một trong hai. Nó ưu tiên method không cần boxing (tự đóng gói `int` thành `Integer`), nên chọn `remove(int)`, tức xóa phần tử ở **index** 1 chứ không phải phần tử có giá trị 1. Ví dụ `[10, 20, 1, 30].remove(1)` cho kết quả `[10, 1, 30]`. Muốn xóa theo giá trị, hãy viết rõ `ids.remove(Integer.valueOf(1))`.

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: "Amortized O(1)" nghĩa là gì?** Đáp: Nghĩa là một thao tác riêng lẻ có thể đắt, nhưng tính trung bình trên một chuỗi dài thao tác thì chi phí mỗi lần là hằng số. Với ArrayList, lần `add` nào gặp mảng đầy phải chép cả mảng, tức O(n). Nhưng hãy cộng tất cả các lần chép lại: khi mảng đạt kích thước n, các lần chép trước đó lần lượt là n/1,5, rồi n/1,5², và cứ thế nhỏ dần. Tổng của dãy này khoảng 2n. Chia cho n lần `add`, mỗi lần chỉ gánh khoảng 2 lần chép, là hằng số.

**Hỏi: ArrayList có tự co lại khi xóa phần tử không?** Đáp: Không. `remove` chỉ giảm `size` và gán null vào ô cuối, còn mảng bên trong giữ nguyên dung lượng. Một list từng chứa 1 triệu phần tử rồi bị xóa còn 10 vẫn giữ một mảng 1 triệu ô. Nếu muốn trả lại bộ nhớ, bạn gọi `trimToSize()`.

**Hỏi: Vì sao khi xóa phần tử, ArrayList phải gán null vào ô cuối?** Đáp: Để tránh **tham chiếu lảng vảng** (obsolete reference). Sau khi dịch, ô cuối nằm ngoài `size` nên logic của list không bao giờ đọc tới nó nữa. Nhưng nếu không xóa, mảng vẫn trỏ tới object cũ, GC thấy object đó còn được tham chiếu và không dọn. Đó là một dạng rò bộ nhớ, được nêu trong Effective Java, Item 7.

**Hỏi: `subList` có gì nguy hiểm?** Đáp: `subList` trả về một **view** (cửa sổ nhìn vào list gốc), không phải bản copy. Từ đó sinh ra hai rủi ro. Thứ nhất, giữ một `subList` nhỏ của một list khổng lồ nghĩa là giữ cả list gốc sống trong bộ nhớ. Thứ hai, nếu bạn thêm hoặc xóa phần tử trên list gốc sau khi tạo subList, mọi thao tác tiếp theo trên subList sẽ ném `ConcurrentModificationException`. Khi cần một list độc lập, hãy copy ra: `new ArrayList<>(list.subList(a, b))`.

**Hỏi: `Arrays.asList` trả về gì?** Đáp: Nó trả về một list có kích thước cố định, bọc trực tiếp lên mảng bạn truyền vào. Class thật là một class nội bộ của `Arrays` (cũng tên là ArrayList), không phải `java.util.ArrayList` dù trùng tên. Bạn gọi `set` được, và thay đổi ghi thẳng xuống mảng gốc. Nhưng `add` và `remove` ném `UnsupportedOperationException`, vì mảng không đổi kích thước được. Một bẫy nữa: với mảng kiểu primitive, `Arrays.asList(new int[]{1,2})` cho ra `List<int[]>` chứa đúng một phần tử là cả mảng, chứ không phải list hai số.

> 📎 **Để tra mã nguồn (không cần thuộc):** class nội bộ đó là `java.util.Arrays$ArrayList` (tên này hiện ra khi bạn in `getClass()` hoặc đọc stack trace).

**Hỏi: ArrayList khác `Vector` thế nào?** Đáp: Cả hai đều là mảng tự giãn và implement `List`, khác nhau ở hai điểm. Thứ nhất, mọi method của `Vector` đều `synchronized`, nên mỗi lời gọi đều tốn chi phí lấy khóa, kể cả khi chỉ có một thread dùng. Thứ hai, khi đầy, `Vector` mặc định **gấp đôi** capacity (trừ khi bạn truyền `capacityIncrement` khi tạo), còn ArrayList tăng 1,5 lần. `Vector` có từ Java 1.0, trước khi có Collections Framework, và ngày nay coi như di sản. Khóa từng method cũng không làm nó an toàn thật sự: đoạn `if (!v.contains(x)) v.add(x)` vẫn là check-then-act không nguyên tử. Khi cần list cho đa luồng, dùng `CopyOnWriteArrayList` (đọc nhiều ghi ít) hoặc `Collections.synchronizedList` kèm khóa ngoài khi duyệt.

**Hỏi: Vậy queue và stack nên dùng gì? Sao không dùng class `Stack`?** Đáp: Nên dùng `ArrayDeque`. Nó là một mảng vòng, thêm và bớt ở cả hai đầu đều amortized O(1), và không tạo node nào. Class `Stack` thì có hai vấn đề. Nó kế thừa `Vector`, nên mọi method đều `synchronized`, tốn chi phí khóa vô ích. Và nó để lộ cả các method của List như `add(index, e)`, cho phép chèn vào giữa, phá vỡ ý nghĩa của một ngăn xếp. Lưu ý nhỏ: `ArrayDeque` không chấp nhận phần tử null.

### 3.6. Trả lời mẫu

**Bản 30 giây.** *"ArrayList là một mảng tự giãn: get theo index là O(1), thêm vào cuối là amortized O(1) vì mảng tăng 1,5 lần mỗi khi đầy, còn chèn hay xóa ở giữa là O(n) vì phải dịch các phần tử phía sau. LinkedList là danh sách liên kết đôi: thêm bớt ở hai đầu là O(1), nhưng get theo index là O(n). Trong thực tế tôi gần như luôn dùng ArrayList, vì mảng nằm liền nhau nên tận dụng được cache của CPU, và mỗi phần tử chỉ tốn một tham chiếu 4 byte so với một node 24 byte. Khi cần queue hay stack thì tôi dùng ArrayDeque."*

**Bản 2 phút.** *"Bên trong ArrayList chỉ là một mảng Object cộng một biến size. Lần add đầu tiên nó mới cấp mảng 10 ô; mỗi khi đầy thì tạo mảng mới lớn gấp 1,5 rồi chép sang, nên capacity đi theo dãy 10, 15, 22, 33, và add là amortized O(1). Xóa ở giữa dùng System.arraycopy, mà JVM thay bằng mã máy chép nguyên khối bộ nhớ, nên dù về lý thuyết là O(n) thì thực tế rất nhanh.*

*LinkedList thì mỗi phần tử là một object node 24 byte, chứa giá trị và hai con trỏ next, prev, nằm rải rác trên heap. Sách nói LinkedList chèn O(1), nhưng điều đó chỉ đúng khi bạn đã có sẵn node. Thực tế bạn phải tìm tới vị trí trước, đi qua tới n/2 node, và mỗi bước có thể là một lần CPU phải chờ RAM cả trăm nano giây.*

*Tôi đã đo với 50 nghìn phần tử: chèn vào giữa thì ArrayList nhanh hơn khoảng 17 lần, get ngẫu nhiên thì nhanh hơn trên trăm lần. LinkedList chỉ thắng khi đã đứng sẵn ở vị trí cần sửa qua ListIterator, hoặc khi chèn vào đầu, mà chèn vào đầu thì ArrayDeque làm tốt hơn. Ngoài ra, tôi cấp trước capacity khi biết kích thước, nhớ rằng ArrayList không tự co lại, và cẩn thận với bẫy `remove(int)` trên `List<Integer>`."*

▶ Chạy thử: [`collections/ArrayListVsLinkedListDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/ArrayListVsLinkedListDemo.java) — so thời gian get ngẫu nhiên, chèn giữa, chèn đầu, và bẫy `remove(int)`.
📖 Bản full: [Phần 2 bản full](../01-java-core/02-collections-framework.md#phần-2-list--arraylist-vs-linkedlist)

---

## 4. Fail-fast iterator và ConcurrentModificationException

**Interviewer muốn kiểm tra gì.** Câu hỏi thường là *"ConcurrentModificationException là gì, vì sao xảy ra?"*. Qua câu này, người hỏi muốn xem bốn điều:

- Bạn có bị cái tên đánh lừa không. Chữ "concurrent" khiến nhiều người nghĩ đây là lỗi đa luồng, trong khi nó xảy ra cả trong một thread.
- Bạn có giải thích được cơ chế bên dưới, dựa trên bộ đếm `modCount`, không.
- Bạn có biết trường hợp **không** ném exception nhưng kết quả vẫn sai không.
- Bạn có biết cách xóa phần tử đúng, và vì sao `removeIf` nhanh hơn `Iterator.remove` trên ArrayList.

(Trong mục này, CME là viết tắt của `ConcurrentModificationException`.)

### 4.1. Bài toán cụ thể

Cuối phiên giao dịch, một job chạy để dọn các lệnh đã hết hạn khỏi danh sách lệnh chờ. Cách viết tự nhiên nhất là duyệt và xóa luôn:

```java
List<Order> pending = new ArrayList<>(loadPending());
for (Order o : pending) {
    if (o.isExpired()) pending.remove(o);    // ConcurrentModificationException
}
```

Chỉ có một thread chạy đoạn này, vậy mà nó vẫn ném CME. Tệ hơn, có những ngày nó **không** ném gì cả nhưng vẫn để sót lệnh hết hạn. Để hiểu cả hai hiện tượng, ta cần xem vòng for-each thật sự làm gì.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** `modCount`, fail-fast (best effort), `Iterator.remove`, `removeIf`, `CopyOnWriteArrayList`, weakly consistent.

**For-each thực chất là một iterator ẩn.** Khi bạn viết for-each trên một collection, compiler dịch nó thành vòng lặp dùng `Iterator` như dưới đây. Để ý dòng xóa: nó gọi `remove` của list, không phải của iterator, nên iterator không hề biết list vừa bị sửa.

```java
for (Iterator<Order> it = pending.iterator(); it.hasNext(); ) {
    Order o = it.next();
    if (o.isExpired()) pending.remove(o);     // sửa list KHÔNG qua iterator
}
```

**Iterator làm sao phát hiện list bị sửa sau lưng nó?** Mỗi ArrayList có một bộ đếm `modCount` (đếm số lần sửa đổi), được tăng mỗi khi list có **thay đổi cấu trúc**, tức là thêm, xóa hay `clear`. Riêng `set` thay giá trị một ô thì không tính, vì số phần tử không đổi. Khi tạo iterator, nó chụp lại giá trị `modCount` lúc đó thành một **bản chụp** của riêng nó. Về sau, nếu hai số này khác nhau, iterator biết list đã bị sửa từ bên ngoài.

Iterator của ArrayList giữ một **vị trí kế tiếp** (index của phần tử sẽ trả về ở lần `next()` sau) cùng bản chụp đó. Có ba điểm cần để ý về cách nó dùng hai thứ này:

- **Chỉ `next()` kiểm tra `modCount`** (so với bản chụp, lệch thì ném CME). Còn `hasNext()` chỉ so vị trí kế tiếp với `size`, không kiểm tra gì thêm. Chi tiết này chính là nguồn gốc của lỗi "không ném exception mà vẫn sai".
- `remove()` của iterator xóa phần tử rồi tự **cập nhật bản chụp** bằng `modCount` mới. Vì vậy xóa qua iterator thì không bị CME.
- Phép kiểm tra chỉ là so hai số `int`, nên gần như không tốn gì.

**Nếu muốn nhìn ba điểm này trong mã nguồn** (rút gọn, để đối chiếu, không cần nhớ tên biến):

```java
// java.util.ArrayList.Itr (rút gọn)
private class Itr implements Iterator<E> {
    int cursor;       // index of next element to return   ← vị trí kế tiếp
    int lastRet = -1; // index of last element returned; -1 if no such
    int expectedModCount = modCount;                    // ← bản chụp modCount

    public boolean hasNext() {
        return cursor != size;        // chỉ so cursor với size, KHÔNG kiểm tra modCount
    }
    public E next() {
        checkForComodification();
        int i = cursor;
        ...
        cursor = i + 1;
        return (E) elementData[lastRet = i];
    }
    public void remove() {
        ...
        ArrayList.this.remove(lastRet);
        cursor = lastRet;
        lastRet = -1;
        expectedModCount = modCount;  // iterator tự đồng bộ lại nên không bị CME
    }
    final void checkForComodification() {
        if (modCount != expectedModCount)
            throw new ConcurrentModificationException();
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** iterator của ArrayList là inner class `ArrayList.Itr`; vị trí kế tiếp là `cursor`, bản chụp là `expectedModCount`, phép kiểm tra là `checkForComodification`. (Nói được tên `expectedModCount` khi phỏng vấn là điểm cộng.)

Giờ hãy chạy thử hai tình huống trên list `[a, b, c, d]`, mỗi lần xóa một phần tử khác nhau bằng `pending.remove(o)`.

**Trường hợp A: xóa "a" (phần tử đầu).**

| Bước | vị trí kế tiếp | size | modCount / bản chụp | Diễn biến |
|---|---|---|---|---|
| Tạo iterator | 0 | 4 | 0 / 0 | |
| `next()` | 1 | 4 | 0 / 0 | Trả "a". |
| `remove("a")` | 1 | 3 | **1** / 0 | List thành `[b, c, d]`. |
| `hasNext()` | 1 | 3 | | `1 != 3` → true. |
| `next()` | | | 1 ≠ 0 | Phép kiểm tra trong `next()` ném **CME**. |

Sau khi xóa, `modCount` đã thành 1 trong khi iterator vẫn nhớ 0. `hasNext()` không kiểm tra nên vẫn cho đi tiếp, và lần `next()` sau phát hiện hai số lệch nhau, ném CME. Đây là trường hợp "may mắn": lỗi lộ ra ngay.

**Trường hợp B: xóa "c" (phần tử kế cuối).** Đã chạy thật: không có exception nào, và kết quả là `[a, b, d]`.

| Bước | vị trí kế tiếp | size | modCount / bản chụp | Diễn biến |
|---|---|---|---|---|
| 3 lần `next()` | 3 | 4 | 0 / 0 | Trả lần lượt a, b, c. |
| `remove("c")` | 3 | 3 | 1 / 0 | List thành `[a, b, d]`. |
| `hasNext()` | 3 | 3 | | `3 != 3` → **false**, vòng lặp kết thúc. |

Chuyện gì đã xảy ra? Sau khi xóa "c", list còn 3 phần tử, và vị trí kế tiếp cũng đúng bằng 3. Do đó `hasNext()` thấy vị trí kế tiếp bằng `size` và kết luận đã duyệt hết. `next()` không bao giờ được gọi lại, nên không có chỗ nào kiểm tra `modCount`. Phần tử "d" (vừa bị dịch từ index 3 lên index 2) bị **bỏ qua âm thầm**. Nếu "d" cũng hết hạn, nó sẽ sót lại trong danh sách, và không ai biết.

Đó là lý do Javadoc nói cơ chế **fail-fast** (hỏng ngay khi phát hiện bất thường) chỉ là **best effort**: cố gắng hết mức, nhưng không đảm bảo. Bạn không bao giờ được viết logic dựa vào việc CME có ném hay không.

**Vậy có những cách nào để xóa phần tử an toàn trong lúc duyệt?** Đây là câu interviewer hỏi ngay sau khi bạn giải thích CME. **Có năm cách**, xếp theo mức độ nên dùng (cách 1 đến 4 dùng cho collection thường trong một thread, cách 5 cho đa luồng):

1. **`removeIf` (Java 8)**: một dòng, nhanh nhất với ArrayList (O(n), giải thích ngay bên dưới).
   ```java
   pending.removeIf(Order::isExpired);
   ```
2. **Gọi `remove()` của chính iterator**: viết vòng lặp iterator tường minh thay vì for-each, vì iterator tự cập nhật bản chụp `modCount`.
   ```java
   for (Iterator<Order> it = pending.iterator(); it.hasNext(); ) {
       if (it.next().isExpired()) it.remove();
   }
   ```
3. **Duyệt theo index từ cuối về đầu**: xóa ở vị trí `i` chỉ làm dịch những phần tử đã duyệt rồi, nên không sót (phân tích ở mục 4.5).
   ```java
   for (int i = pending.size() - 1; i >= 0; i--) if (pending.get(i).isExpired()) pending.remove(i);
   ```
4. **Không sửa list đang duyệt, mà tạo list mới**: lọc ra list kết quả bằng stream, hoặc gom phần tử cần xóa vào một list riêng rồi `removeAll` sau vòng lặp.
   ```java
   List<Order> alive = pending.stream().filter(o -> !o.isExpired()).toList();
   ```
5. **Dùng collection không ném CME** như `CopyOnWriteArrayList` hay `ConcurrentHashMap`, khi collection thật sự được nhiều thread dùng chung (giải thích ở cuối mục này).

Cách duy nhất **sai** là cách ở mục 4.1: gọi `list.remove(...)` bên trong for-each.

**Cách xóa đúng, và vì sao `removeIf` nhanh hơn.** Hãy so cách 2 với cách 1 ở danh sách trên. Gọi `it.remove()` của iterator là hợp lệ, vì nó tự cập nhật bản chụp. Nhưng với ArrayList, mỗi lần xóa vẫn phải dịch toàn bộ phần đuôi sang trái một ô (như phần "xóa ở giữa" ở mục 3.2). Xóa k phần tử trên list n phần tử nghĩa là dịch k lần, tổng O(n·k). Cách tốt hơn là `removeIf`, vì nó làm việc trong hai lượt, mỗi lượt chỉ đi qua mảng một lần:

- **Lượt 1 chỉ đánh dấu, chưa xóa gì.** Nó duyệt từng phần tử, gọi điều kiện lọc của bạn, và phần tử nào cần xóa thì bật một bit tương ứng trong một **bitmap**: mảng `long` dùng mỗi bit để ghi "có/không" cho một phần tử, nên rất nhỏ. Cuối lượt này còn kiểm tra `modCount` một lần, phòng trường hợp chính điều kiện lọc lại sửa list.
- **Lượt 2 dồn các phần tử còn sống lên đầu mảng.** Nó giữ một vị trí ghi. Mỗi phần tử không bị đánh dấu được chép về vị trí ghi rồi vị trí ghi tăng lên. Cuối cùng phần đuôi thừa được gán null.

Mỗi phần tử chỉ được chép tối đa một lần, nên tổng chi phí là O(n). Đo thật trên list 200.000 phần tử, xóa một nửa: `Iterator.remove` mất khoảng 650 ms, còn `removeIf` chỉ khoảng 6 ms. Với map, bạn dùng `map.entrySet().removeIf(e -> ...)` hoặc `map.values().removeIf(...)`.

**Nếu muốn nhìn hai lượt này trong mã nguồn** (rút gọn, để đối chiếu, không cần nhớ):

```java
// java.util.ArrayList.removeIf(Predicate, int, int) (rút gọn)
// Lượt 1: duyệt, đánh dấu phần tử cần xóa vào một bitmap
final long[] deathRow = nBits(end - beg);
...
for (i = beg + 1; i < end; i++)
    if (filter.test(elementAt(es, i)))
        setBit(deathRow, i - beg);
if (modCount != expectedModCount)
    throw new ConcurrentModificationException();
modCount++;
// Lượt 2: dồn các phần tử còn sống lên đầu, một lần duy nhất
int w = beg;
for (i = beg; i < end; i++)
    if (isClear(deathRow, i - beg))
        es[w++] = es[i];
shiftTailOverGap(es, w, end);                     // dọn phần đuôi thừa
```

> 📎 **Để tra mã nguồn (không cần thuộc):** bitmap là biến `deathRow` (tạo bằng `nBits`, bật bit bằng `setBit`); vị trí ghi là `w`; dọn đuôi là `shiftTailOverGap`.

**Collection dành cho đa luồng không ném CME.** Có hai đại diện tiêu biểu, mỗi cái tránh CME theo cách riêng:

- **`CopyOnWriteArrayList`**: mỗi lần ghi, nó chép cả mảng sang mảng mới, sửa trên mảng mới, rồi thay tham chiếu. Iterator giữ tham chiếu tới mảng ở thời điểm nó được tạo, gọi là **snapshot** (ảnh chụp). Mảng đó không bao giờ bị sửa, nên iterator không bao giờ ném CME. Đổi lại, nó không thấy những thay đổi xảy ra sau khi được tạo, và `iterator.remove()` ném `UnsupportedOperationException` vì không có gì để xóa trên ảnh chụp.
- **`ConcurrentHashMap`**: iterator của nó **weakly consistent** (nhất quán yếu). Nó duyệt trực tiếp trên bảng thật, không ném CME, mỗi phần tử được trả về tối đa một lần, còn những thay đổi xảy ra sau khi tạo iterator thì có thể thấy hoặc không.

Trong phỏng vấn, nhóm này hay được gọi là "fail-safe", dù Javadoc không dùng từ đó.

### 4.3. Vì sao thiết kế như vậy — trade-off

**Vì sao chọn ném exception thay vì cho phép sửa trong lúc duyệt?** Hãy nghĩ điều gì xảy ra nếu iterator cứ tiếp tục chạy sau khi mảng bên dưới đã bị dịch: nó sẽ bỏ qua hoặc trả lặp phần tử theo cách không ai đoán được. Một lỗi dữ liệu âm thầm như vậy tệ hơn nhiều so với một exception rõ ràng. Fail-fast chọn triết lý "hỏng sớm, hỏng to" để bug lộ ra ngay khi chạy thử.

**Vậy sao không làm cho chắc chắn luôn, mà chỉ "best effort"?** Muốn đảm bảo bắt được mọi trường hợp, `hasNext()` cũng phải kiểm tra `modCount`. Trong đa luồng còn phải đọc `modCount` qua `volatile` hoặc qua khóa để thấy được ghi của thread khác. Mọi thứ đó làm chậm **mọi** vòng lặp của **mọi** chương trình, chỉ để bắt một lỗi lập trình. JDK chọn chi phí gần bằng 0: đúng một phép so sánh hai số `int` trong `next()`. Vì vậy hãy coi CME là công cụ **phát hiện bug**, không phải cơ chế đồng bộ giữa các thread.

**Vì sao `CopyOnWriteArrayList` không phải lựa chọn mặc định?** Vì mỗi lần ghi nó chép cả mảng, tốn O(n) thời gian và sinh rác. Nó hợp khi đọc rất nhiều mà ghi rất hiếm, ví dụ danh sách listener hay subscriber, vốn chỉ đăng ký một lần lúc khởi động. Nó không hợp cho một danh sách lệnh thay đổi liên tục.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: CME do đa luồng thật.** Tình huống điển hình: một list hoặc HashMap được dùng chung, ví dụ là field trong một singleton bean. Thread A đang duyệt nó (để serialize ra JSON, hoặc ghi log), cùng lúc thread B thêm phần tử. Triệu chứng là CME xuất hiện ngẫu nhiên, với stack trace nằm trong Jackson, trong `toString()` hay `forEach`, và không tái hiện được trên máy dev. Stack trace chỉ cho bạn biết thread nào **đang duyệt**; việc của bạn là tìm chỗ khác **đang ghi** vào cùng collection đó. Cách sửa gốc là không chia sẻ collection có thể sửa. Hãy trả cho bên đọc một bản copy bất biến (`List.copyOf`), hoặc dùng `ConcurrentHashMap` hay `CopyOnWriteArrayList` tùy tỷ lệ đọc/ghi. Lưu ý quan trọng: không thấy CME **không** có nghĩa là an toàn. Đa luồng không đồng bộ có thể chỉ cho ra dữ liệu sai mà không ném gì cả.

**Sự cố 2: sửa collection bên trong `forEach`.** `list.forEach(x -> list.add(...))` hay `map.forEach((k,v) -> map.remove(k))` cũng ném CME, vì `ArrayList.forEach` và `HashMap.forEach` kiểm tra `modCount` sau khi duyệt xong. Với JPA, lỗi này hay gặp khi duyệt `order.getLines()` rồi xóa dòng ngay trong vòng lặp; collection đó thực chất là một collection bọc của Hibernate (stack trace sẽ hiện tên `PersistentBag` hoặc `PersistentSet`) nhưng cũng fail-fast như thường. Cách sửa: dùng `removeIf`, hoặc gom những phần tử cần xóa vào một list riêng rồi xóa sau khi vòng lặp kết thúc.

**Sự cố 3: lỗi "âm thầm" như trường hợp B.** Đây là loại nguy hiểm nhất vì không có exception, chỉ có dữ liệu bị sót. Bạn không thể dựa vào lúc chạy để bắt nó, nên phải chặn từ lúc viết code: đặt quy ước code review cấm gọi `list.remove` bên trong for-each, và bật các inspection tương ứng của IntelliJ hoặc SonarQube.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Gọi `set(i, x)` trong for-each có ném CME không?** Đáp: Không. `set` chỉ thay giá trị một ô, không đổi số phần tử, nên không tính là thay đổi cấu trúc và không tăng `modCount`. Tương tự, `map.put(k, v)` với key **đã có** chỉ ghi đè value và cũng không tăng `modCount`. Bạn thấy điều này ngay ở bước 3 mục 1.2: nhánh ghi đè (h) `return` trước khi tới dòng tăng `modCount`.

**Hỏi: Duyệt theo index từ cuối về đầu để xóa có ổn không?** Đáp: Về đúng đắn thì ổn. Với `for (int i = list.size() - 1; i >= 0; i--) if (...) list.remove(i);`, mỗi lần xóa chỉ làm dịch các phần tử nằm **sau** `i`, mà những phần tử đó đã được duyệt rồi, nên không sót cái nào. Nhưng về hiệu năng thì vẫn O(n·k) như `Iterator.remove`. `removeIf` vẫn là lựa chọn tốt nhất.

**Hỏi: ConcurrentHashMap có ném CME không? Vừa duyệt vừa xóa được không?** Đáp: Không ném. Bạn có thể gọi `map.remove(k)` ngay trong vòng lặp duyệt `keySet()`, iterator weakly consistent chấp nhận điều đó. Cái giá là kết quả duyệt không phải một ảnh chụp nhất quán tại một thời điểm.

**Hỏi: Có phải chỉ ArrayList mới fail-fast?** Đáp: Không. Hầu hết collection không đồng bộ trong `java.util`, như ArrayList, LinkedList, HashMap, HashSet, TreeMap, đều fail-fast qua `modCount`. Kể cả `Collections.synchronizedList` cũng vậy: từng method có khóa, nhưng khi duyệt bạn phải tự bọc cả vòng lặp trong `synchronized (list) { ... }`, nếu không vẫn có thể gặp CME.

**Hỏi: Stream có kiểm tra việc sửa nguồn không?** Đáp: Có. Stream trên ArrayList duyệt bằng một **spliterator** (iterator có thể chia nhỏ để chạy song song). Spliterator cũng giữ một bản chụp `modCount` và kiểm tra sau khi duyệt xong, nên sửa list nguồn trong lúc stream đang chạy có thể ném CME ở cuối. Stream yêu cầu nguồn phải **non-interfering**: không được sửa nguồn trong lúc pipeline chạy.

### 4.6. Trả lời mẫu

**Bản 30 giây.** *"Các collection thường có một bộ đếm modCount, tăng mỗi lần thêm hay xóa phần tử. Iterator chụp lại giá trị đó lúc được tạo, và mỗi lần next() nó so lại; thấy khác thì ném ConcurrentModificationException. Lỗi này hay xảy ra ngay trong một thread, khi gọi list.remove bên trong for-each. Cách xóa đúng là Iterator.remove hoặc removeIf. Các collection cho đa luồng thì không ném: CopyOnWriteArrayList duyệt trên ảnh chụp, còn ConcurrentHashMap có iterator nhất quán yếu."*

**Bản 2 phút.** *"For-each thực chất là một iterator ẩn. Iterator của ArrayList giữ một con trỏ vị trí và một bản sao của modCount lúc tạo. Điểm mấu chốt là chỉ next() kiểm tra modCount, còn hasNext() chỉ so vị trí với size.*

*Vì vậy nếu tôi xóa phần tử đầu trong for-each, lần next() tiếp theo ném CME ngay. Nhưng nếu xóa phần tử kế cuối, size giảm xuống đúng bằng vị trí hiện tại, hasNext() trả false, vòng lặp kết thúc êm ru và phần tử cuối bị bỏ qua, không có exception nào. Đó là lý do fail-fast chỉ là best effort: JDK chỉ bỏ ra một phép so sánh int để bắt bug, chứ không phải cơ chế đồng bộ.*

*Cách xóa đúng là Iterator.remove, vì nó tự cập nhật bản sao modCount. Tốt hơn nữa là removeIf: trên ArrayList nó đánh dấu các phần tử cần xóa vào một bitmap, rồi dồn mảng đúng một lần, tổng O(n). Tôi đo trên 200 nghìn phần tử, xóa một nửa: Iterator.remove mất khoảng 650 ms, removeIf khoảng 6 ms.*

*Trong đa luồng, CME chỉ là triệu chứng của việc chia sẻ collection mà không đồng bộ. Khi đó tôi dùng ConcurrentHashMap, CopyOnWriteArrayList nếu đọc nhiều ghi ít, hoặc trả cho bên đọc một bản copy bất biến."*

▶ Chạy thử: [`collections/FailFastIteratorDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/FailFastIteratorDemo.java) — CME khi remove trong for-each, trường hợp không CME mà vẫn sai, đổi sang `CopyOnWriteArrayList` thì hết CME.
📖 Bản full: [Phần 9 bản full](../01-java-core/02-collections-framework.md#phần-9-iterator-fail-fast-vs-fail-safe-concurrentmodificationexception)

---

## 5. Generics: invariance, type erasure, bridge method, PECS

**Interviewer muốn kiểm tra gì.** Các câu mở hay gặp là *"Type erasure là gì?"*, *"Vì sao `List<Integer>` không phải `List<Number>`?"*, *"Giải thích PECS"*. Đôi khi người hỏi đưa thẳng một signature như `public static <T extends Comparable<? super T>> void sort(List<T> list)` và bảo bạn đọc nó. Ba tầng ở chủ đề này là:

- **Tầng dùng được**: bạn viết được một generic class.
- **Tầng cơ chế**: bạn nói được compiler làm gì với generics: thay `T` bằng kiểu giới hạn của nó, chèn lệnh ép kiểu, sinh thêm "bridge method".
- **Tầng production**: bạn từng gặp `ClassCastException` ở chỗ không ngờ tới, do Jackson hay do raw type, và biết vì sao Spring vẫn đọc được kiểu generic dù nghe nói chúng "đã bị xóa".

### 5.1. Bài toán cụ thể

Service của bạn gọi API đối tác để lấy danh sách lệnh, rồi parse JSON trả về bằng Jackson:

```java
List<OrderDto> orders = objectMapper.readValue(json, List.class); // compile được, chỉ có warning "unchecked"
// ... 3 tầng code sau ...
for (OrderDto o : orders) {               // ClassCastException: LinkedHashMap cannot be cast to OrderDto
    total += o.getAmount();
}
```

Điều lạ là dòng `readValue` chạy không lỗi. Bạn chỉ đưa cho Jackson `List.class`, nên nó biết cần tạo một list, nhưng không biết phần tử bên trong phải là `OrderDto`. Không biết thì nó tạo mỗi phần tử thành một `LinkedHashMap` (cách Jackson biểu diễn một JSON object chung chung). Gán list đó vào biến kiểu `List<OrderDto>` cũng không lỗi, vì lúc runtime JVM chỉ thấy một `List`, không thấy `<OrderDto>`. Exception chỉ nổ ra ở chỗ **đọc** phần tử, cách nơi gây lỗi ba tầng code.

Hiểu type erasure là hiểu chính xác vì sao lỗi nổ ở chỗ đó, và vì sao cách sửa là `objectMapper.readValue(json, new TypeReference<List<OrderDto>>() {})`.

### 5.2. Bên trong hoạt động thế nào — đi từng bước

Ta sẽ đi theo những gì compiler làm với code generic: kiểm tra, xóa kiểu, sinh bridge method. Sau đó xem cái gì còn sót lại lúc runtime, và cuối cùng là chuyện quan hệ cha con giữa các kiểu generic.

**Cần nhớ:** generic class / interface / method, bounded type (`<T extends X>`), type erasure, heap pollution, bridge method, super type token (`TypeReference`), invariance, PECS.

**Trước hết: tham số kiểu được khai báo ở đâu?** Tầng "dùng được" đòi hỏi bạn viết ra được cú pháp. **Có ba nơi khai báo tham số kiểu**, và một cách giới hạn nó:

1. **Generic class**: tham số kiểu đặt sau tên class, dùng được trong mọi field và method của instance.
   ```java
   class Box<T> { private T value; T get() { return value; } void set(T v) { value = v; } }
   Box<String> b = new Box<>();        // "<>" (diamond, Java 7): compiler tự suy ra String
   ```
2. **Generic interface**: giống class, ví dụ `interface Repository<T, ID> { Optional<T> findById(ID id); }`. Class implement thì hoặc chốt kiểu (`implements Repository<Order, Long>`), hoặc giữ nguyên tham số (`class JpaRepo<T, ID> implements Repository<T, ID>`).
3. **Generic method**: tham số kiểu đặt **trước kiểu trả về**, chỉ có hiệu lực trong method đó, kể cả khi class không generic. Đây là cách viết của hầu hết method tiện ích trong JDK.
   ```java
   static <T> T firstOrDefault(List<T> list, T def) { return list.isEmpty() ? def : list.get(0); }
   String s = firstOrDefault(names, "n/a");   // compiler suy ra T = String từ đối số
   ```

**Giới hạn tham số kiểu (bounded type)** dùng `extends` để yêu cầu `T` phải là con của một kiểu nào đó, nhờ vậy bên trong method gọi được các method của kiểu đó. Có thể giới hạn bởi nhiều kiểu bằng dấu `&`, với tối đa một class và class phải đứng đầu:

```java
static <T extends Comparable<T>> T max(T a, T b) { return a.compareTo(b) >= 0 ? a : b; } // gọi được compareTo
static <T extends Number & Comparable<T>> T clampMax(T v, T limit) { ... }                // nhiều giới hạn
```

Quy ước đặt tên: `T` (type), `E` (element, dùng trong collection), `K`/`V` (key/value), `R` (kiểu kết quả, như trong `Function<T, R>`). Phần còn lại của mục này đi theo những gì compiler làm với các khai báo trên.

> 💡 **Liên hệ .NET**: cú pháp gần như giống C#, chỉ khác chỗ đặt: C# viết `T Max<T>(T a, T b) where T : IComparable<T>`, Java viết `<T extends Comparable<T>> T max(T a, T b)`. Java không có ràng buộc `where T : new()`, vì erasure (giải thích ngay dưới đây) không giữ `T` tới lúc chạy nên không có gì để gọi constructor; cũng không có `where T : struct`, vì tham số kiểu của Java chỉ nhận kiểu tham chiếu, không nhận `int`, `long`...

**Bước 1: compiler kiểm tra kiểu.** Mọi thao tác trên một `List<OrderDto>` đều được kiểm tra lúc compile. Ví dụ `orders.add("abc")` là lỗi compile ngay. Đây chính là toàn bộ giá trị của generics: đưa lỗi sai kiểu từ lúc chạy về lúc biên dịch.

**Bước 2: xóa kiểu (erasure).** Kiểm tra xong, compiler xóa thông tin kiểu đi trước khi sinh bytecode. Nó làm hai việc. Thứ nhất, thay mỗi tham số kiểu (như `T`) bằng **giới hạn đầu tiên** của nó: với `<T extends Number>` thì thay bằng `Number`, không có giới hạn thì thay bằng `Object`. Thứ hai, ở mỗi chỗ giá trị generic **đi ra** và được gán vào một kiểu cụ thể, nó chèn lệnh ép kiểu `checkcast`. Bảng dưới cho thấy từng trường hợp:

| Mã nguồn | Sau erasure (tương đương) | Bytecode đáng chú ý |
|---|---|---|
| `class Box<T> { T value; T get() {...} }` | `class Box { Object value; Object get() {...} }` | field có descriptor `Ljava/lang/Object;` |
| `class NumBox<T extends Number> { T value; }` | `class NumBox { Number value; }` | thay bằng bound `Number` |
| `String s = list.get(0);` | `String s = (String) list.get(0);` | `invokeinterface List.get:(I)Ljava/lang/Object;` rồi `checkcast java/lang/String` |
| `list.add(s)` | `list.add((Object) s)` | không có kiểm tra gì |

Hai dòng cuối của bảng là chìa khóa. Lúc **ghi** vào list, không có kiểm tra gì cả. Lúc **đọc** ra, mới có `checkcast`. Vì vậy dữ liệu sai kiểu có thể nằm im trong list rất lâu, và chỉ nổ khi ai đó đọc ra và gán vào một kiểu cụ thể. Tình trạng "biến kiểu `List<OrderDto>` nhưng thật ra chứa thứ khác" có tên là **heap pollution** (ô nhiễm heap). Bài toán Jackson ở trên chính là trường hợp này.

**Bước 3: sinh bridge method.** Erasure gây ra một vấn đề với đa hình, và compiler phải vá nó. Xét class sau:

```java
class PriceComparator implements Comparator<String> {
    public int compare(String a, String b) { return a.compareTo(b); }
}
```

Sau erasure, interface `Comparator` chỉ còn method `int compare(Object, Object)`. Method `compare(String, String)` của bạn có kiểu tham số khác, nên về mặt bytecode nó **không** override method của interface. Nếu để nguyên, code nào gọi qua biến kiểu `Comparator` (như `Collections.sort`) sẽ không tìm thấy method của bạn. Để đa hình vẫn chạy, compiler tự sinh thêm một method "cầu nối" có đúng chữ ký `compare(Object, Object)`. Dùng reflection liệt kê các method của class, ta thấy cả hai, với cờ `bridge` đánh dấu method do compiler sinh:

```
public int PriceComparator.compare(java.lang.String,java.lang.String)  bridge=false
public int PriceComparator.compare(java.lang.Object,java.lang.Object)  bridge=true
```

Thân của bridge method chỉ làm một việc: ép kiểu rồi gọi method thật, tương đương `return compare((String) a, (String) b);`. Từ đó suy ra một hiện tượng bạn có thể gặp khi debug. Nếu ai đó gọi `((Comparator) cmp).compare(1, 2)` qua raw type (kiểu generic dùng không kèm tham số), `ClassCastException` sẽ nổ **bên trong bridge method**, và stack trace có thêm một dòng lạ trùng tên method. Thấy dòng đó là biết có bridge method. Ngoài generics, compiler cũng sinh bridge method cho **covariant return type**, tức khi class con override một method và trả về kiểu hẹp hơn kiểu của class cha.

**Bước 4: cái gì còn lại lúc runtime?** Erasure xóa tham số kiểu khỏi **object**. Một object `ArrayList` lúc runtime không biết nó là `ArrayList<String>` hay `ArrayList<Integer>`; bằng chứng là `new ArrayList<String>().getClass() == new ArrayList<Integer>().getClass()` cho `true`. Nhưng thông tin generic viết trong **khai báo** thì vẫn còn. Đó là kiểu generic của superclass, interface, field, tham số và kiểu trả về của method. Compiler ghi chúng vào một phần siêu dữ liệu riêng trong file `.class`, và bạn đọc được bằng reflection:

```java
class OrderRepository implements JpaRepository<Order, Long> { ... }
OrderRepository.class.getGenericInterfaces()[0]  // ParameterizedType: JpaRepository<Order, Long>
```

Đây là cách Spring Data biết một repository làm việc với entity `Order` và khóa kiểu `Long`.

Đây cũng là bí mật của `TypeReference`. Để ý cặp ngoặc `{}` ở cuối `new TypeReference<List<OrderDto>>() {}`: nó không tạo một object `TypeReference` bình thường, mà tạo một **lớp con ẩn danh** (anonymous subclass) của `TypeReference`. Lớp con đó được khai báo là "kế thừa `TypeReference<List<OrderDto>>`", nên kiểu `List<OrderDto>` được ghi vào khai báo superclass của nó, thứ không bị erasure xóa. Jackson chỉ việc gọi `getGenericSuperclass()` để đọc ra. Kỹ thuật này có tên là **super type token**. Spring có bản tương tự là `ParameterizedTypeReference`, dùng với `RestTemplate`/`WebClient`.

> 📎 **Để tra mã nguồn (không cần thuộc):** phần siêu dữ liệu giữ kiểu generic của khai báo là attribute `Signature` trong file `.class` (xem bằng `javap -v`); API reflection đọc nó: `getGenericSuperclass`, `getGenericInterfaces`, `Field.getGenericType`, trả về `ParameterizedType`; lớp tiện ích Spring dùng nội bộ để đọc kiểu generic là `ResolvableType`.

**Vì sao `List<Integer>` không phải là `List<Number>`?** `Integer` là con của `Number`, nhưng `List<Integer>` **không** phải con của `List<Number>`. Generics trong Java là **invariant** (bất biến): quan hệ cha con của kiểu phần tử không truyền sang kiểu list. Để thấy vì sao bắt buộc phải vậy, giả sử Java cho phép, đoạn sau sẽ compile được:

```java
List<Integer> ints = new ArrayList<>(List.of(1, 2));
List<Number> nums = ints;      // giả sử được phép
nums.add(3.14);                // hợp lệ với List<Number>
Integer x = ints.get(2);       // ClassCastException: Double cannot be cast to Integer
```

Qua biến `nums`, bạn bỏ được một `Double` vào cái list mà biến `ints` vẫn tin là chỉ chứa `Integer`. Lỗi nổ ở dòng cuối, xa nơi gây ra. Compiler chặn từ gốc bằng cách cấm luôn dòng gán thứ hai.

Nhưng invariance làm method trở nên quá cứng. Một method `double sum(List<Number> list)` chỉ **đọc** số ra để cộng, hoàn toàn an toàn với `List<Integer>`, vậy mà bạn không truyền `List<Integer>` vào được. **Wildcard** (dấu `?`) giải quyết chuyện này: nó cho phép nới lỏng kiểu, đổi lại bạn bị giới hạn bớt quyền đọc hoặc ghi. **Có ba dạng wildcard**:

1. **Unbounded** `List<?>`: list của một kiểu bất kỳ, không biết là gì.
2. **Upper-bounded** `List<? extends Number>`: list của `Number` hoặc một kiểu con nào đó của `Number`.
3. **Lower-bounded** `List<? super Integer>`: list của `Integer` hoặc một kiểu cha nào đó của `Integer`.

Bảng sau so ba dạng này với kiểu không có wildcard (`List<Number>`), theo hai câu hỏi: nhận được loại list nào, và được đọc/ghi gì:

| Kiểu tham số | Nhận được | Đọc ra được kiểu | Ghi vào được |
|---|---|---|---|
| `List<Number>` | chỉ `List<Number>` | `Number` | `Number` và con |
| `List<? extends Number>` | `List<Number>`, `List<Integer>`, `List<Double>`... | `Number` | chỉ `null` (biết đâu thật ra là `List<Double>`) |
| `List<? super Integer>` | `List<Integer>`, `List<Number>`, `List<Object>` | chỉ `Object` | `Integer` (list nào trong số đó cũng chứa được Integer) |
| `List<?>` | mọi `List<X>` | `Object` | chỉ `null` |

Đọc hai dòng giữa của bảng. Với `? extends Number`, bạn biết chắc mọi phần tử là một loại `Number` nào đó, nên đọc ra an toàn; nhưng không biết chính xác là loại nào, nên không dám ghi gì vào. Với `? super Integer`, bạn biết chắc list chứa được `Integer`, nên ghi `Integer` an toàn; nhưng đọc ra thì không biết phần tử là gì, chỉ biết là `Object`.

Từ đó có quy tắc **PECS**: **P**roducer **E**xtends, **C**onsumer **S**uper (Effective Java, Item 31). Hãy xét từ góc nhìn của method. Tham số nào **cung cấp** dữ liệu cho method (method đọc từ nó, nó là producer) thì dùng `? extends T`. Tham số nào **nhận** dữ liệu từ method (method ghi vào nó, nó là consumer) thì dùng `? super T`. Hai signature thật trong JDK minh họa quy tắc này:

```java
// java.util.Collections.copy (signature)
public static <T> void copy(List<? super T> dest, List<? extends T> src)
// java.util.List.sort / Collections.sort
public static <T extends Comparable<? super T>> void sort(List<T> list)
```

Signature `copy` đọc rất tự nhiên: method đọc từ `src` (producer, nên `extends`) và ghi vào `dest` (consumer, nên `super`).

Signature `sort` khó hơn. Nó nói: `T` phải so sánh được với **chính `T` hoặc một kiểu cha của `T`**. Vì sao không viết gọn là `Comparable<T>`? Hãy xét một ví dụ. Giả sử `class Stock implements Comparable<Stock>`, và `class Etf extends Stock`. `Etf` thừa hưởng `Comparable<Stock>` từ cha, chứ không implement `Comparable<Etf>`. Nếu signature là `<T extends Comparable<T>>`, thì `sort(List<Etf>)` sẽ lỗi compile, vì `Etf` không phải `Comparable<Etf>`. Với `Comparable<? super T>`, `Comparable<Stock>` thỏa điều kiện vì `Stock` là cha của `Etf`. Comparator cũng theo logic đó: một `Comparator<? super T>` là **consumer** vì nó nhận `T` vào để so sánh, nên bạn sort được `List<Etf>` bằng một `Comparator<Stock>`.

> 💡 Hình dung đời thường: `? extends Fruit` là giỏ "trái cây loại nào đó": lấy ra chắc chắn là trái cây, nhưng không dám bỏ táo vào vì biết đâu là giỏ chỉ dành cho cam. `? super Apple` là thùng "chứa được táo": bỏ táo vào luôn đúng, nhưng lấy ra thì không biết chắc đang cầm cái gì.

### 5.3. Vì sao thiết kế như vậy — trade-off

**Vì sao Java chọn xóa kiểu, trong khi C# giữ kiểu thật lúc runtime?** Lý do nằm ở lịch sử. Generics vào Java 5 năm 2004, khi đã có hàng triệu dòng code dùng `List` thô và vô số thư viện đã biên dịch sẵn. Yêu cầu đặt ra là **tương thích hai chiều**: code mới dùng `List<String>` phải gọi được thư viện cũ nhận `List`, và ngược lại, mà không ai phải biên dịch lại. Erasure đạt được điều đó vì bytecode của `List<String>` giống hệt bytecode của `List` cũ. Tính chất này gọi là **migration compatibility**. .NET 2.0 chọn hướng khác: tạo một bộ collection generic hoàn toàn mới (`System.Collections.Generic`) chạy song song với bộ cũ, và để runtime CLR biết kiểu thật (gọi là **reified generics**).

Cái giá Java phải trả là mất thông tin kiểu lúc runtime, kéo theo một loạt hạn chế:

- Không viết được `new T()` hay `new T[]`, vì lúc chạy không biết `T` là gì.
- Không viết được `instanceof List<String>`.
- Không overload được hai method chỉ khác tham số kiểu: `f(List<String>)` và `f(List<Integer>)` sau erasure trùng nhau, compiler báo *name clash: same erasure*.
- Không có `List<int>`; phải dùng `List<Integer>`, mỗi số bị bọc thành một object, tốn bộ nhớ. Project Valhalla đang nhắm giải quyết điểm này.

**Vì sao mảng lại cho phép `String[]` là con của `Object[]`?** Tính chất này gọi là **covariant**. Nó có từ trước khi có generics: muốn viết một hàm `Arrays.sort(Object[])` dùng được cho mọi loại mảng, thì `String[]` phải truyền được vào chỗ `Object[]`. Cái giá là phải kiểm tra lúc runtime. `Object[] arr = new String[1]; arr[0] = 1;` compile được, nhưng dòng gán ném `ArrayStoreException`. Mảng làm được việc kiểm tra này vì nó **biết** kiểu phần tử lúc runtime, còn generics thì không. Hai cơ chế đi ngược nhau nên không trộn được, và đó là lý do `new T[]` hay `new List<String>[10]` bị cấm.

**Vì sao Java khai báo wildcard ở nơi dùng, không phải nơi khai báo interface?** C# khai báo variance một lần ngay trong interface, ví dụ `IEnumerable<out T>` nghĩa là interface này chỉ trả `T` ra. Java thì bắt bạn ghi `? extends` hay `? super` mỗi lần dùng (gọi là **use-site variance**). Cách của Java linh hoạt hơn: cùng một `List` vừa đọc vừa ghi được, nhưng ở chỗ này bạn có thể coi nó là producer, chỗ khác coi là consumer. Đổi lại, signature dài và khó đọc hơn nhiều.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: `ClassCastException` sau khi deserialize.** Triệu chứng giống hệt bài toán: thông báo `class java.util.LinkedHashMap cannot be cast to class OrderDto`, và stack trace nằm ở code nghiệp vụ chứ không nằm trong Jackson. Đừng tìm lỗi ở dòng nổ; hãy lần ngược lên chỗ dữ liệu được **tạo ra**. Các nghi phạm thường gặp là `readValue(json, List.class)`, `RestTemplate.getForObject(url, List.class)`, hay một cache đọc từ Redis mà không lưu thông tin kiểu. Cách sửa là cho thư viện biết kiểu đầy đủ, bằng `TypeReference`, `ParameterizedTypeReference`, hoặc `objectMapper.getTypeFactory().constructCollectionType(List.class, OrderDto.class)`. Để phòng từ sớm, hãy coi mọi cảnh báo `unchecked` của compiler là thứ phải xử lý trong code review.

**Sự cố 2: raw type làm mất an toàn kiểu.** Code cũ hoặc một thư viện trả về `List` thô, không có tham số kiểu. Bạn gán nó vào `List<String>`, mọi thứ "chạy" bình thường, cho tới ngày có một `Integer` lọt vào và nổ ở một chỗ xa. Để phát hiện, bật `-Xlint:unchecked` khi biên dịch và dùng `-Werror` để biến cảnh báo thành lỗi build. Trong code mới, đừng dùng raw type. Ở ranh giới với code cũ, hãy kiểm tra rồi copy sang một collection có kiểu. Nếu cần bắt lỗi thật sớm, bọc list bằng `Collections.checkedList`: nó kiểm tra kiểu ngay lúc ghi thay vì đợi lúc đọc.

**Sự cố 3: varargs kết hợp generics.** Xét method `static <T> T[] toArray(T... args) { return args; }`. Khi gọi trực tiếp với `String`, mọi thứ ổn. Nhưng nếu nó được gọi qua một method generic khác, nơi `T` đã bị xóa, thì compiler chỉ tạo được mảng `Object[]` thay vì `String[]`, và người gọi ở ngoài cùng nhận `ClassCastException`. Đó là lý do compiler cảnh báo "possible heap pollution" với varargs generic. Annotation `@SafeVarargs` dùng để tắt cảnh báo này, nhưng chỉ được đặt khi method không ghi gì vào mảng varargs và không để mảng đó lọt ra ngoài.

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `List<?>`, `List<Object>` và raw `List` khác gì nhau?** Đáp: `List<Object>` là list chứa `Object`. Nó add được mọi thứ, nhưng vì invariant nên chỉ nhận đúng `List<Object>`, không nhận `List<String>`. `List<?>` nghĩa là "list của một kiểu nào đó mà ta không biết": nó nhận mọi `List<X>`, đọc ra được `Object`, nhưng không add được gì ngoài `null`, và compiler vẫn kiểm tra an toàn đầy đủ. Raw `List` thì tắt hẳn kiểm tra generic: add gì cũng được, chỉ sinh cảnh báo. Nó chỉ còn tồn tại để tương thích với code trước Java 5.

**Hỏi: Làm sao tạo instance của `T` khi cần?** Đáp: Vì `T` bị xóa, bạn phải truyền vào một thứ biết kiểu lúc runtime. Có hai cách: truyền một `Supplier<T>`, ví dụ `new Repo<>(Order::new)`, hoặc truyền `Class<T>` rồi gọi `clazz.getDeclaredConstructor().newInstance()`. Supplier tốt hơn vì không cần reflection và được compiler kiểm tra.

**Hỏi: Đọc giúp signature `public static <T extends Object & Comparable<? super T>> T max(Collection<? extends T> coll)`.** Đáp: Tôi đọc từng phần. `coll` là nơi method đọc dữ liệu ra, tức producer, nên dùng `? extends T`. `Comparable<? super T>` nghĩa là `T` so sánh được với chính nó hoặc với kiểu cha, như ví dụ `Etf` và `Stock`. Phần lạ nhất là `Object &`. Đó là mẹo giữ tương thích nhị phân: erasure thay `T` bằng **giới hạn đầu tiên**, ở đây là `Object`, nên sau erasure kiểu trả về là `Object`, khớp hệt signature cũ trước Java 5 là `Object max(Collection)`. Nếu chỉ viết `T extends Comparable<...>`, kiểu trả về sau erasure sẽ thành `Comparable`, và mọi code đã biên dịch với bản cũ sẽ vỡ.

**Hỏi: Vì sao không tạo được `new List<String>[10]`?** Đáp: Mảng tự bảo vệ bằng cách kiểm tra kiểu phần tử mỗi lần ghi, và ném `ArrayStoreException` nếu sai. Nhưng lúc runtime nó chỉ biết phần tử là `List`, không biết là `List<String>`. Nếu được phép tạo, bạn có thể gán mảng đó cho một biến `Object[]`, nhét vào một `List<Integer>`, và mảng không phát hiện được gì. Lỗi sẽ nổ ở một nơi khác, rất khó lần. Java cấm ngay từ đầu để giữ lời hứa: code không có cảnh báo thì không có `ClassCastException` ngầm.

**Hỏi: Erasure xóa hết kiểu thì sao Spring inject được `List<PaymentGateway>` hay biết `Repository<Order, Long>`?** Đáp: Vì Spring không đọc kiểu từ object, mà đọc từ **khai báo**: kiểu của field, tham số constructor, interface mà class implement. Những thông tin đó vẫn được giữ trong siêu dữ liệu của file `.class`, và Spring có một lớp tiện ích chuyên đọc chúng (nói thêm được tên `ResolvableType` thì là điểm cộng). Cũng nhờ vậy mà Spring phân biệt được hai bean `Converter<String, Order>` và `Converter<String, Account>`.

**Hỏi: Wildcard capture là gì?** Đáp: Với một biến `List<?> list`, bạn không gọi được `list.set(0, list.get(0))`, dù về logic là hoàn toàn an toàn. Lý do là compiler coi mỗi `?` là một kiểu chưa biết riêng, và không chứng minh được hai kiểu đó trùng nhau. Cách xử lý là viết một method generic phụ, ví dụ `private static <T> void swapHelper(List<T> l, int i, int j)`, rồi gọi nó với `list`. Khi đó compiler "bắt" (capture) kiểu chưa biết và đặt tên cho nó là `T`, nên trong method phụ mọi thứ đều hợp lệ. `Collections.swap` dùng đúng kỹ thuật này.

### 5.6. Trả lời mẫu

**Bản 30 giây.** *"Generics được kiểm tra lúc compile rồi bị xóa đi: compiler thay T bằng kiểu giới hạn của nó, chèn lệnh ép kiểu ở chỗ đọc giá trị ra, và sinh bridge method để đa hình vẫn chạy. Java chọn cách xóa này để tương thích với code viết trước Java 5. Hệ quả là không viết được new T hay instanceof List<String>, và ClassCastException có thể nổ ở chỗ đọc, cách xa nơi gây lỗi. Generics là invariant, List<Integer> không phải List<Number>; muốn linh hoạt thì dùng wildcard theo PECS: tham số mà method đọc ra thì dùng extends, tham số mà method ghi vào thì dùng super."*

**Bản 2 phút.** *"Generics có hai pha. Lúc compile, mọi thao tác được kiểm tra kiểu. Sau đó compiler xóa tham số kiểu: T thành kiểu giới hạn đầu tiên hoặc Object, lệnh ép kiểu được chèn vào chỗ giá trị đi ra, và bridge method được sinh thêm. Ví dụ một Comparator<String> sẽ có thêm method compare(Object, Object), ép kiểu rồi gọi compare(String, String) thật.*

*Java làm vậy vì tương thích: bytecode của List<String> giống hệt List cũ, nên code Java 5 gọi được thư viện cũ mà không phải biên dịch lại. C# thì chọn tạo bộ collection mới và giữ kiểu thật lúc runtime. Cái giá của Java là mất kiểu lúc chạy: không new T, không tạo mảng generic, không overload chỉ khác tham số kiểu, và lỗi nổ ở chỗ đọc.*

*Tôi từng gặp thật: Jackson readValue với List.class trả về list các LinkedHashMap, và lỗi nổ ở ba tầng code phía sau. Cách sửa là TypeReference, một kỹ thuật gọi là super type token: lớp con ẩn danh ghi kiểu đầy đủ vào khai báo superclass, và thông tin trong khai báo thì không bị xóa. Spring cũng đọc kiểu generic theo đúng cách đó.*

*Về quan hệ kiểu: generics invariant vì nếu List<Integer> là List<Number> thì ta add được Double vào list số nguyên. Wildcard theo PECS cho lại sự linh hoạt, ví dụ Collections.copy nhận dest là List<? super T> và src là List<? extends T>, hay sort yêu cầu Comparable<? super T> để sort được cả lớp con chỉ thừa hưởng Comparable từ lớp cha."*

▶ Chạy thử: [`generics/TypeErasureDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/generics/TypeErasureDemo.java) — cùng class lúc runtime, ClassCastException ở chỗ đọc, bridge method, super type token. [`generics/PecsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/generics/PecsDemo.java) — đổi tham số thành `Collection<Order>` để thấy lời gọi với `List<LimitOrder>` lỗi compile. [`generics/HeapPollutionDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/generics/HeapPollutionDemo.java) — varargs generic và `@SafeVarargs`.
📖 Bản full: [Phần 1](../01-java-core/03-generics-exceptions.md#phần-1-generics-cơ-bản), [Phần 2](../01-java-core/03-generics-exceptions.md#phần-2-type-erasure), [Phần 4 bản full](../01-java-core/03-generics-exceptions.md#phần-4-wildcard-và-pecs)

---

## 6. Exception: checked/unchecked, finally, try-with-resources

**Interviewer muốn kiểm tra gì.** Các câu mở hay gặp là *"Checked và unchecked khác nhau thế nào, bạn chọn loại nào?"*, *"`finally` có luôn chạy không?"*, và *"try-with-resources hoạt động thế nào, suppressed exception là gì?"*. Nếu buổi phỏng vấn có phần Spring, câu này thường được nối sang *"method `@Transactional` ném checked exception thì sao?"*. Ở tầng cơ chế, bạn cần nói được compiler dịch `finally` và try-with-resources thành gì. Ở tầng production, bạn nên từng gặp những chuyện như transaction commit ngoài ý muốn, exception bị nuốt mất, hay NullPointerException không có stack trace.

### 6.1. Bài toán cụ thể

Một service chuyển tiền giữa hai tài khoản, dùng checked exception để báo lỗi không đủ tiền:

```java
public class InsufficientFundsException extends Exception { ... }   // checked

@Transactional
public void transfer(String from, String to, BigDecimal amount) throws InsufficientFundsException {
    accountRepo.debit(from, amount);                 // (1) trừ tiền
    if (accountRepo.balance(from).signum() < 0)
        throw new InsufficientFundsException(from);  // (2) phát hiện âm tiền
    accountRepo.credit(to, amount);
}
```

Bạn mong exception ở (2) sẽ làm rollback bước (1). Thực tế transaction lại **commit**: tài khoản nguồn bị trừ tiền, còn người nhận không được cộng. Nguyên nhân là quy tắc mặc định của Spring: chỉ rollback khi gặp `RuntimeException` hoặc `Error`, còn checked exception thì vẫn commit. Để hiểu vì sao Spring chọn như vậy và thiết kế exception cho đúng, bạn cần nắm hai thứ: exception được phân loại ra sao, và `finally` thật sự chạy thế nào.

### 6.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** checked / unchecked (`RuntimeException`, `Error`), `throw` / `throws`, `finally` cất giá trị return vào biến tạm, try-with-resources (`AutoCloseable`), suppressed exception, `rollbackFor`.

**Exception được phân loại thế nào?** Mọi thứ có thể `throw` đều kế thừa `Throwable`, và cây này chia làm hai nhánh:

- **`Error`**: lỗi của JVM hoặc môi trường, như `OutOfMemoryError` hay `StackOverflowError`. Ứng dụng không nên bắt chúng.
- **`Exception`**: lỗi mà ứng dụng có thể xử lý. Bên trong nhánh này, các class con của `RuntimeException` là **unchecked**: compiler không ép bạn xử lý. Phần còn lại là **checked**: compiler bắt buộc bạn phải `catch` hoặc khai báo `throws`.

Tóm lại một câu: *unchecked gồm `RuntimeException` và `Error`, mọi thứ khác là checked*. Một điều ít người để ý: "checked" là khái niệm **chỉ tồn tại ở compiler**. JVM không phân biệt hai loại, và bytecode không kiểm tra `throws`. Kotlin không có checked exception, và annotation `@SneakyThrows` của Lombok ném checked exception mà không cần khai báo, đều dựa vào điều này.

**Mỗi nhánh có những exception nào hay gặp?** Interviewer thường hỏi "kể vài checked và vài unchecked exception". Cây dưới đây là những cái nên nói được ngay:

```
Throwable
├── Error                                  (unchecked, không nên bắt)
│   ├── OutOfMemoryError
│   ├── StackOverflowError
│   └── NoClassDefFoundError
└── Exception
    ├── IOException                        (checked)
    │   └── FileNotFoundException
    ├── SQLException                       (checked)
    ├── InterruptedException               (checked)
    ├── ClassNotFoundException             (checked)
    └── RuntimeException                   (unchecked)
        ├── NullPointerException
        ├── IllegalArgumentException
        │   └── NumberFormatException
        ├── IllegalStateException
        ├── ArithmeticException            (ví dụ chia cho 0)
        ├── IndexOutOfBoundsException
        ├── ClassCastException
        ├── UnsupportedOperationException
        └── ConcurrentModificationException
```

Nhìn vào cây sẽ thấy một quy luật: các checked exception đều mô tả sự cố **từ bên ngoài** chương trình (file, mạng, DB, thread bị ngắt), còn các unchecked đều mô tả **lỗi của chính code** (truyền null, sai index, ép kiểu sai). Đây đúng là ý định thiết kế được phân tích ở mục 6.3.

**Gặp một checked exception thì có những cách xử lý nào, và `throw` khác `throws` ra sao?** Hai từ khóa này hay bị hỏi cùng nhau. `throw` là **câu lệnh** ném một exception cụ thể, đặt trong thân method: `throw new InsufficientFundsException(from);`. `throws` là **phần khai báo** trong signature, báo cho người gọi biết method có thể ném những checked exception nào: `void transfer(...) throws InsufficientFundsException`. Khi code của bạn gọi một method ném checked exception, compiler bắt bạn chọn **một trong ba cách**:

```java
// Cách 1: bắt và xử lý tại chỗ
try { Files.readString(path); } catch (IOException e) { log.warn("fallback", e); return DEFAULT; }

// Cách 2: khai báo throws, đẩy trách nhiệm lên người gọi
String load(Path path) throws IOException { return Files.readString(path); }

// Cách 3: bọc thành unchecked, giữ exception gốc làm cause
try { return Files.readString(path); } catch (IOException e) { throw new UncheckedIOException(e); }
```

Cách 3 là cách phổ biến nhất trong code Spring hiện đại, vì những lý do sẽ nói ở mục 6.3. Điều bắt buộc ở cả cách 1 lẫn cách 3 là **giữ lại exception gốc** (truyền `e` vào logger hoặc làm cause), nếu không bạn mất stack trace (sự cố 3 ở mục 6.4).

**`finally` được biên dịch thế nào?** Không có lệnh bytecode nào tên là "finally". Compiler thực hiện nó bằng hai cách kết hợp:

- **Nhân bản** khối finally và dán vào cuối mỗi đường thoát khỏi try: thoát bình thường, thoát bằng `return`, và cuối mỗi khối `catch`.
- Thêm một mục vào **exception table** (bảng mà JVM tra khi có exception, cho biết đoạn code nào được bảo vệ và nhảy tới đâu) với loại `any`, nghĩa là bắt mọi exception, chạy finally, rồi ném lại exception đó.

Điểm quan trọng nhất là cách xử lý `return x;` trong try. Compiler sinh code theo thứ tự: tính giá trị `x`, **cất giá trị đó vào một biến tạm**, chạy bản sao của finally, rồi mới `return` biến tạm. Từ cơ chế này suy ra ba cái bẫy, cả ba đã chạy thật:

```java
static int tricky()  { try { return 1; } finally { return 2; } }        // trả 2
static int swallow() { try { throw new RuntimeException("boom"); }
                       finally { return 0; } }                           // trả 0, exception BIẾN MẤT
static int value()   { int x = 1; try { return x; } finally { x = 2; } } // trả 1
```

| Hàm | Diễn biến theo bytecode | Kết quả |
|---|---|---|
| `tricky` | Cất 1 vào biến tạm → chạy finally → finally có `return 2` của riêng nó, thoát luôn, biến tạm bị bỏ | 2 |
| `swallow` | Exception đi vào handler `any` → chạy finally → `return 0` thoát bình thường, lệnh ném lại exception không bao giờ chạy | 0, không exception, không log |
| `value` | Cất **giá trị** 1 vào biến tạm → finally gán `x = 2` vào biến `x`, không phải biến tạm → return biến tạm | 1 |

Bẫy thứ hai nguy hiểm nhất: exception biến mất hoàn toàn, không log, không dấu vết. Bẫy thứ ba thì cần nói thêm một ý. Nếu `value` trả về một object có thể sửa (ví dụ `StringBuilder`) thay vì một số `int`, thì finally **vẫn sửa được nội dung** của object đó. Lý do là biến tạm chỉ giữ bản copy của reference, và cả biến tạm lẫn `x` cùng trỏ tới một object. Đây đúng là quy tắc pass-by-value sẽ nói ở mục 11.

**Vậy finally có luôn chạy không?** Gần như luôn, trừ vài trường hợp: gọi `System.exit()` hoặc `Runtime.halt()`, JVM crash hoặc bị `kill -9`, thread daemon (thread chạy nền, không giữ JVM sống) bị bỏ ngang khi JVM thoát, hoặc khối try chạy vô hạn không bao giờ kết thúc.

**try-with-resources dùng thế nào, và resource cần điều kiện gì?** Trước khi xem nó được dịch ra sao, cần biết cách viết. Bạn khai báo resource trong cặp ngoặc ngay sau `try`, và Java tự gọi `close()` khi khối try kết thúc, dù kết thúc bình thường hay do exception. **Điều kiện duy nhất** là kiểu của resource phải implement interface `AutoCloseable` (có đúng một method `close()`). Interface `Closeable` quen thuộc của I/O là con của `AutoCloseable`, nên mọi stream, reader, writer, `Connection`, `PreparedStatement`, `ResultSet` đều dùng được. Class của bạn cũng dùng được nếu implement `AutoCloseable`, ví dụ một lock hay một span tracing cần đóng.

```java
// Java 7: khai báo resource ngay trong ngoặc, nhiều resource cách nhau bằng dấu chấm phẩy
try (Connection c = dataSource.getConnection();
     PreparedStatement ps = c.prepareStatement(sql)) {
    ps.executeUpdate();
}   // tự đóng ps rồi tới c

// Java 9: dùng lại một biến đã có sẵn, miễn là biến đó final hoặc effectively final
Connection conn = dataSource.getConnection();
try (conn) { ... }
```

Đoạn đầu khai báo hai resource; khi khối try kết thúc, Java đóng `ps` trước rồi mới tới `c`, tức ngược thứ tự khai báo. Đoạn sau là cú pháp rút gọn từ Java 9, hữu ích khi resource được tạo ở chỗ khác rồi truyền vào. Vì sao thứ tự đóng là ngược, và chuyện gì xảy ra khi `close()` cũng ném exception, là nội dung của phần dưới.

> 💡 **Liên hệ .NET**: try-with-resources + `AutoCloseable` tương ứng `using` + `IDisposable`. Khác biệt quan trọng: trong C#, exception ném từ `Dispose` **đè mất** exception gốc, còn Java giữ exception gốc và gắn lỗi khi đóng vào làm suppressed.

**try-with-resources (Java 7) thực chất là gì?** Đặc tả ngôn ngữ Java (JLS §14.20.3.1) định nghĩa nó bằng cách cho một đoạn code tương đương. Với một resource, `try (R r = expr) { body }` được dịch thành một khối try có ghi nhớ "exception gốc" (nếu thân try ném), và một khối `finally` đóng resource theo hai nhánh:

- **Thân try chạy bình thường** (chưa có exception gốc): chỉ đơn giản gọi `r.close()`. Nếu `close()` ném, exception đó bay ra ngoài như thường.
- **Thân try đã ném exception**: vẫn gọi `close()`, nhưng bọc trong try/catch. Nếu `close()` cũng ném, exception mới **không** thay thế exception gốc, mà được gắn vào exception gốc qua `addSuppressed`. Exception gốc vẫn là thứ bay ra ngoài.

**Nếu muốn nhìn đoạn code tương đương trong đặc tả** (để đối chiếu, không cần nhớ):

```java
// try (R r = expr) { body }   được dịch thành:
final R r = expr;
Throwable primary = null;                 // exception gốc
try {
    body
} catch (Throwable t) {
    primary = t;
    throw t;
} finally {
    if (r != null) {
        if (primary != null) {
            try { r.close(); }
            catch (Throwable suppressed) { primary.addSuppressed(suppressed); }
        } else {
            r.close();
        }
    }
}
```

Khi có nhiều resource, chúng được lồng vào nhau theo đúng khuôn trên, nên được **đóng theo thứ tự ngược** với thứ tự khai báo. Các khối `catch` và `finally` do bạn tự viết sẽ chạy **sau** khi mọi resource đã đóng xong. Dưới đây là kết quả chạy thật với hai resource A và B, trong đó cả hai `close()` đều ném exception, còn thân try ném `RuntimeException("body")`:

```
open A
open B
close B
close A
caught body suppressed=[IllegalStateException: close-B, IllegalStateException: close-A]
```

B mở sau nên đóng trước. Exception bắt được là lỗi gốc "body", còn hai lỗi khi đóng nằm trong danh sách **suppressed** của nó (lấy ra bằng `e.getSuppressed()`). Khi in stack trace, chúng hiện dưới dòng `Suppressed:`.

Hãy so với cách viết trước Java 7, khi người ta tự đóng resource trong `finally`. Nếu `close()` ném, exception đó **thay thế** lỗi gốc. Log chỉ còn ghi "lỗi khi đóng file", còn nguyên nhân thật đã biến mất. try-with-resources sửa đúng vấn đề này.

### 6.3. Vì sao thiết kế như vậy — trade-off

**Checked exception được nghĩ ra để làm gì, và vì sao bị chê?** Ý định ban đầu khá hợp lý. Checked exception dành cho những lỗi **nằm ngoài tầm kiểm soát của code nhưng phục hồi được**, như file không tồn tại hay mạng chập chờn; compiler ép người gọi phải nghĩ tới chúng. Unchecked dành cho **lỗi lập trình**, như truyền null hay index sai, và cách xử lý đúng là sửa code chứ không phải bắt exception.

Trong thực tế, checked exception bị chê vì ba lý do:

1. **Bị ép thì người ta làm cho có.** Kết quả là những khối `catch (Exception e) {}` rỗng, hoặc `throws Exception` lan khắp mọi method.
2. **Không hợp với lambda.** Interface `Function` có method `apply` không khai báo `throws`. Vì vậy muốn gọi một method ném `IOException` bên trong `stream.map(...)`, bạn phải tự bọc nó lại, thường bằng `UncheckedIOException`.
3. **Làm lộ chi tiết của tầng dưới.** Nếu repository khai báo `throws SQLException`, service và controller cũng phải khai báo theo. Đổi DB sang MongoDB là phải đổi signature của cả hệ thống.

Chính vì vậy Spring dịch `SQLException` sang cây exception unchecked `DataAccessException` (với các class con như `DuplicateKeyException`, `DataIntegrityViolationException`). Các ngôn ngữ JVM ra đời sau như Kotlin và Scala bỏ hẳn checked exception, còn C# thì chưa bao giờ có.

**Vì sao Spring mặc định không rollback khi gặp checked exception?** Đây là quy ước kế thừa từ EJB. Checked exception được coi là một **kết quả nghiệp vụ đã lường trước** (gọi là application exception): người gọi có thể xử lý nó, và phần việc đã làm có thể vẫn hợp lệ để commit. Còn unchecked exception là sự cố bất ngờ, nên rollback. Cái giá của quy ước này chính là cái bẫy ở bài toán chuyển tiền. Có hai cách sửa: khai báo `@Transactional(rollbackFor = Exception.class)`, hoặc cách phổ biến hơn là cho exception nghiệp vụ kế thừa `RuntimeException`.

**Vì sao lỗi khi đóng resource được gắn làm suppressed thay vì thay thế lỗi gốc?** Vì lỗi gốc gần như luôn quan trọng hơn lỗi xảy ra lúc dọn dẹp. Giữ cả hai, với lỗi gốc là chính và lỗi dọn dẹp là phụ, thì không mất thông tin nào. Cái giá nhỏ là nếu tự format log, bạn phải nhớ in cả `getSuppressed()`; các logger chuẩn như Logback đã làm sẵn việc này.

**Tạo exception tốn kém đến mức nào?** Phần đắt nhất là `fillInStackTrace()`, method chạy khi exception được tạo để ghi lại toàn bộ call stack. Chi phí tỷ lệ với độ sâu của stack, mà stack trong một ứng dụng Spring thường sâu hơn 100 frame. Vì vậy đừng dùng exception cho luồng điều khiển thông thường, ví dụ kiểm tra "có tồn tại không" bằng cách bắt exception trong một vòng lặp chạy liên tục. Nếu bạn thật sự cần dùng exception như một tín hiệu, có thể tắt việc ghi stack trace bằng constructor `Throwable(message, cause, enableSuppression, writableStackTrace)` với `writableStackTrace = false`.

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: transaction vẫn commit dù có exception.** Triệu chứng là dữ liệu "nửa vời" như bài toán chuyển tiền: log có ghi exception, nhưng DB vẫn bị thay đổi một phần. Để xác nhận, bật `logging.level.org.springframework.transaction=DEBUG` và `org.springframework.orm.jpa=DEBUG`; log sẽ cho thấy dòng "Committing JPA transaction" ngay sau exception. Cách sửa là dùng `rollbackFor` hoặc đổi exception nghiệp vụ thành unchecked. Nên viết thêm một integration test kiểm tra rằng dữ liệu thật sự được rollback.

**Sự cố 2: NullPointerException không có stack trace.** Triệu chứng là log production đầy những dòng `java.lang.NullPointerException` trơ trọi, không message, không stack trace, trong khi lúc ứng dụng mới khởi động thì vẫn có đủ. Nguyên nhân là một tối ưu của HotSpot tên **OmitStackTraceInFastThrow**, bật mặc định. Khi một đoạn code đã được JIT biên dịch ra mã máy mà cứ ném cùng một loại exception do JVM tự sinh (NPE, `ArithmeticException`, `ArrayIndexOutOfBoundsException`, `ClassCastException`) nhiều lần, JVM thay nó bằng một exception dựng sẵn không có stack trace để chạy nhanh hơn. Đo thật trên máy này: sau khoảng 5.000 lần NPE ở cùng một dòng, exception bắt đầu có stack trace rỗng và message `null`.

Cách chẩn đoán là tìm lần xuất hiện **đầu tiên** của lỗi trong log, vì lúc đó stack trace còn đầy đủ. Nếu cần điều tra kỹ, chạy với `-XX:-OmitStackTraceInFastThrow` để tắt tối ưu này. Và nhớ sửa nguyên nhân gốc: một lỗi lặp lại hàng nghìn lần thì chắc chắn là lỗi cần sửa.

**Sự cố 3: exception bị nuốt hoặc mất nguyên nhân.** Lỗi này có ba dạng hay gặp:

- `catch (Exception e) { log.error("failed"); }`: không truyền `e` vào logger, nên mất stack trace.
- `throw new BusinessException("failed")` trong khối catch mà không truyền exception gốc làm cause, nên mất dòng `Caused by:` chỉ ra nguyên nhân thật.
- `return` trong `finally`, làm exception biến mất hoàn toàn (bẫy `swallow` ở mục 6.2).

SonarQube có rule cho cả ba. Khi review log, dấu hiệu là những dòng lỗi không có ngữ cảnh. Cách sửa: luôn viết `log.error("msg", e)`, mọi custom exception đều có constructor nhận `cause`, và không bao giờ `return` hay `throw` bên trong finally.

**Sự cố 4: rò connection DB.** Code tự gọi `getConnection()` nhưng không đóng connection ở mọi nhánh, đặc biệt là nhánh có exception. Triệu chứng là sau vài giờ chạy, request bắt đầu treo rồi báo lỗi `Connection is not available, request timed out after 30000ms` của HikariCP, vì mọi connection trong pool đã bị giữ mà không trả lại. Để tìm chỗ rò, bật `spring.datasource.hikari.leak-detection-threshold=2000`: Hikari sẽ in stack trace của nơi đã lấy connection mà giữ quá 2 giây. Cách sửa là dùng try-with-resources, hoặc để `JdbcTemplate`/JPA tự quản lý connection.

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `ClassNotFoundException` và `NoClassDefFoundError` khác gì nhau?** Đáp: `ClassNotFoundException` là checked exception, ném ra khi bạn nạp class **động theo tên**, như `Class.forName` hay `loadClass`, mà không tìm thấy. `NoClassDefFoundError` là một `Error`, xảy ra khi class **có mặt lúc compile** nhưng lúc runtime lại không tìm thấy, thường do thiếu jar hoặc xung đột phiên bản. Nó còn xảy ra trong một tình huống dễ gây nhầm lẫn: class đã từng chạy khối khởi tạo static và thất bại. Lần đầu bạn nhận `ExceptionInInitializerError`, các lần sau nhận `NoClassDefFoundError: Could not initialize class X`. Gặp dạng sau thì hãy tìm `ExceptionInInitializerError` đầu tiên trong log, vì nguyên nhân thật nằm ở đó.

**Hỏi: Có nên `catch (Throwable)` hay `catch (Error)` không?** Đáp: Gần như không nên, vì sau một `OutOfMemoryError` hay `StackOverflowError`, trạng thái của JVM không còn đáng tin. Có một ngoại lệ hợp lý: ở lớp ngoài cùng của một thread, như handler của executor hay vòng lặp của consumer, bạn bắt để ghi log rồi cho thread hoặc ứng dụng dừng một cách có kiểm soát. Riêng `InterruptedException` thì không bao giờ được nuốt: nếu bắt nó, bạn phải khôi phục cờ ngắt bằng `Thread.currentThread().interrupt()` để code phía trên biết thread đã được yêu cầu dừng.

**Hỏi: Multi-catch và "precise rethrow" là gì?** Đáp: Multi-catch (Java 7) cho phép viết `catch (IOException | SQLException e)` khi hai loại được xử lý giống nhau; biến `e` lúc này ngầm là final. Precise rethrow là một khả năng suy luận của compiler. Trong `catch (Exception e) { log(e); throw e; }`, nếu thân try chỉ có thể ném `IOException`, compiler hiểu `throw e` thật ra chỉ ném `IOException`. Nhờ vậy method chỉ cần khai báo `throws IOException`, không phải `throws Exception`.

**Hỏi: Bạn thiết kế custom exception cho hệ thống thế nào?** Đáp: Tôi cho chúng kế thừa `RuntimeException`. Tôi tạo một exception gốc cho domain, ví dụ `TradingException`, mang theo một **error code** và dữ liệu có cấu trúc như accountId, orderId, để một chỗ duy nhất (`@RestControllerAdvice`) map chúng sang HTTP status và response. Mọi exception đều có constructor nhận `cause`. Message viết cho người vận hành đọc, và không chứa dữ liệu nhạy cảm. Tôi cũng không tạo quá nhiều class con: chỉ tạo class mới khi người gọi thật sự cần xử lý khác nhau.

**Hỏi: Helpful NullPointerException là gì?** Đáp: Đó là JEP 358, có từ Java 14 và bật mặc định từ Java 15. Message của NPE giờ chỉ rõ biểu thức nào bị null, ví dụ `Cannot invoke "String.length()" because "order.customer.name" is null`. Tên biến local chỉ hiện ra nếu class được biên dịch với cờ `-g` (giữ thông tin debug); Maven bật sẵn cờ này.

**Hỏi: Nếu chính việc khởi tạo resource trong try-with-resources ném exception thì sao?** Đáp: Resource chưa được tạo thì không có gì để đóng. Nếu có nhiều resource, những cái đã tạo xong trước đó vẫn được đóng, theo thứ tự ngược. Có một cái bẫy với resource lồng nhau: trong `try (var w = new BufferedWriter(new FileWriter(f)))`, chỉ `BufferedWriter` được try-with-resources quản lý. Nếu constructor của `BufferedWriter` ném, `FileWriter` đã mở bên trong sẽ không ai đóng. An toàn hơn là khai báo hai resource riêng biệt.

### 6.6. Trả lời mẫu

**Bản 30 giây.** *"Checked exception là những class con của Exception mà không thuộc nhánh RuntimeException; compiler ép bạn phải catch hoặc khai báo throws. Unchecked gồm RuntimeException và Error. Tôi dùng unchecked cho lỗi nghiệp vụ, vì checked dễ dẫn tới catch rỗng, không hợp với lambda và làm lộ chi tiết tầng dưới; Spring cũng đi theo hướng đó. Tôi luôn nhớ @Transactional mặc định không rollback với checked exception. finally gần như luôn chạy, và tôi không bao giờ return trong finally vì nó nuốt mất exception. try-with-resources đóng resource theo thứ tự ngược, và lỗi khi đóng được gắn vào làm suppressed nên không làm mất lỗi gốc."*

**Bản 2 phút.** *"Việc phân loại checked và unchecked chỉ tồn tại ở compiler, JVM không quan tâm. Ý tưởng ban đầu là checked cho lỗi phục hồi được như I/O, unchecked cho lỗi lập trình. Nhưng thực tế checked gây ra catch rỗng, throws Exception lan khắp nơi, và không đi qua được Function trong stream. Vì vậy tôi dùng unchecked, với một exception gốc của domain mang error code, và luôn giữ cause.*

*Có một hệ quả quan trọng ở Spring: mặc định chỉ rollback với RuntimeException và Error, theo quy ước từ EJB coi checked exception là một kết quả nghiệp vụ. Nếu hàm chuyển tiền ném checked exception thì phần trừ tiền vẫn được commit. Phải khai báo rollbackFor, hoặc dùng unchecked.*

*Về finally: compiler nhân bản khối finally vào mọi đường thoát, và cất giá trị return vào một biến tạm trước khi chạy finally. Vì vậy gán lại biến trong finally không đổi kết quả trả về, còn return trong finally thì đè kết quả và nuốt luôn exception. try-with-resources, theo đặc tả, được dịch thành một khối finally có gọi addSuppressed: thân try ném A, close ném B, thì A bay ra ngoài và B nằm trong getSuppressed. Code kiểu cũ thì ngược lại, B đè mất A.*

*Ở production tôi còn để ý hai thứ: tối ưu OmitStackTraceInFastThrow làm NPE mất stack trace sau vài nghìn lần lặp, và leak detection của Hikari để bắt những connection không được đóng."*

▶ Chạy thử: [`exceptions/FinallyTrapsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/exceptions/FinallyTrapsDemo.java) — xóa `return 0;` trong finally để thấy exception hiện ra; [`exceptions/TryWithResourcesDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/exceptions/TryWithResourcesDemo.java) — thứ tự đóng ngược và suppressed exception; [`exceptions/CheckedInLambdaDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/exceptions/CheckedInLambdaDemo.java) — checked exception không đi qua được `Function`.
📖 Bản full: [Phần 6](../01-java-core/03-generics-exceptions.md#phần-6-exception-hierarchy), [Phần 7](../01-java-core/03-generics-exceptions.md#phần-7-checked-vs-unchecked), [Phần 8](../01-java-core/03-generics-exceptions.md#phần-8-try-catch-finally-và-các-bẫy-của-finally), [Phần 9 bản full](../01-java-core/03-generics-exceptions.md#phần-9-try-with-resources-và-suppressed-exception); `@Transactional` rollback chi tiết ở [04-spring-core.md](04-spring-core.md).

---

## 7. Stream API: pipeline lazy, short-circuit, Collectors, parallel

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"Intermediate và terminal operation khác nhau thế nào?"* hoặc *"Stream lazy nghĩa là gì?"*. Từ đó người hỏi đào sâu dần: *"Bên trong stream chạy ra sao? `filter` có chạy hết danh sách rồi mới tới `map` không?"*, *"`toMap` có bẫy gì?"*, *"Có nên dùng parallel stream không?"*. Ba tầng ở đây là:

- **Tầng dùng được**: bạn viết được `groupingBy` và các collector thông dụng.
- **Tầng cơ chế**: bạn mô tả được cách các bước của stream được nối thành một chuỗi xử lý, và cách stream biết dừng sớm.
- **Tầng production**: bạn biết parallel stream dùng chung một thread pool cho cả JVM, và từng thấy nó làm nghẽn cả ứng dụng.

### 7.1. Bài toán cụ thể

Một dev .NET mới chuyển sang Java viết ba đoạn code sau, đoạn nào cũng trông rất bình thường:

```java
List<Order> bigOrders = orderRepository.findAll().stream()          // (1)
        .filter(o -> o.getAmount().compareTo(MILLION) > 0)
        .toList();

Map<String, Order> byClientId = orders.stream()                     // (2)
        .collect(Collectors.toMap(Order::getClientOrderId, o -> o));

List<Quote> quotes = symbols.parallelStream()                        // (3)
        .map(s -> priceClient.fetchQuote(s))                         // gọi HTTP 200 ms
        .toList();
```

Cả ba đều có vấn đề, mỗi cái một kiểu:

- **Đoạn (1)** mang thói quen từ LINQ. Trong Entity Framework, `IQueryable` dịch `Where` thành câu SQL nên việc lọc diễn ra ở DB. Nhưng Java Stream **luôn chạy trong bộ nhớ**: `findAll()` kéo cả bảng 5 triệu dòng về ứng dụng rồi mới lọc.
- **Đoạn (2)** chạy tốt nhiều tháng, cho tới ngày dữ liệu có hai lệnh trùng `clientOrderId`, và nó ném `IllegalStateException: Duplicate key`.
- **Đoạn (3)** nhanh hơn trên máy dev, nhưng trên production lại làm chậm cả những phần không liên quan của ứng dụng.

Để hiểu cả ba, cần biết stream thật sự chạy bên trong thế nào.

### 7.2. Bên trong hoạt động thế nào — đi từng bước

Một stream chạy qua ba pha: dựng pipeline, nối các bộ xử lý lại với nhau, rồi đẩy dữ liệu qua. Sau đó ta xem hai trường hợp đặc biệt (thao tác cần thấy hết dữ liệu như `sorted`, và collector), và cuối cùng là parallel stream.

**Cần nhớ:** nguồn → intermediate (lazy) → terminal, xử lý theo chiều dọc, short-circuit, stateful operation (`sorted`), `Collector`, `ForkJoinPool.commonPool()`.

**Trước hết, trả lời thẳng câu mở đầu: một stream gồm ba phần, và mỗi thao tác thuộc loại nào?** Mọi pipeline đều có dạng *một nguồn → không hoặc nhiều intermediate operation → đúng một terminal operation*:

```java
orders.stream()                         // 1. nguồn
      .filter(o -> o.qty() > 100)       // 2. intermediate: trả về Stream mới, chưa chạy gì
      .map(Order::symbol)               // 2. intermediate
      .distinct()                       // 2. intermediate
      .toList();                        // 3. terminal: kích hoạt cả pipeline, trả kết quả
```

**Phần 1, nguồn: có nhiều cách tạo stream**, những cách hay dùng nhất là:

| Cách tạo | Ví dụ |
|---|---|
| Từ collection | `list.stream()`, `set.parallelStream()`, `map.entrySet().stream()` |
| Từ các giá trị cụ thể | `Stream.of("a", "b", "c")` |
| Từ mảng | `Arrays.stream(arr)` |
| Dãy số | `IntStream.range(0, 10)` (0 đến 9), `IntStream.rangeClosed(1, 10)` |
| Vô hạn | `Stream.iterate(1, i -> i * 2)`, `Stream.generate(UUID::randomUUID)` (phải chặn bằng `limit` hoặc thao tác short-circuit) |
| Từ file / chuỗi | `Files.lines(path)` (nhớ đóng bằng try-with-resources), `"a,b".chars()` |

**Phần 2 và 3: cách phân biệt intermediate với terminal** rất đơn giản: nhìn kiểu trả về. Thao tác nào trả về một `Stream` là intermediate; thao tác nào trả về thứ khác (một giá trị, một collection, `Optional`, hoặc `void`) là terminal.

| Loại | Thao tác | Ghi chú |
|---|---|---|
| Intermediate, **stateless** (xử lý từng phần tử độc lập) | `filter`, `map`, `flatMap`, `mapToInt`, `peek` | Không cần nhớ gì về các phần tử khác |
| Intermediate, **stateful** (cần nhớ trạng thái qua nhiều phần tử) | `sorted`, `distinct`, `limit`, `skip` | `sorted` phải thấy hết dữ liệu (phân tích ở dưới) |
| Terminal, trả kết quả gộp | `collect`, `toList()` (Java 16), `reduce`, `count`, `min`, `max`, `sum` (trên `IntStream`...) | Duyệt hết dữ liệu |
| Terminal, short-circuit | `findFirst`, `findAny`, `anyMatch`, `allMatch`, `noneMatch` | Dừng ngay khi có đáp án |
| Terminal, side effect | `forEach`, `forEachOrdered` | Trả `void` |

`limit` vừa là stateful vừa là short-circuit: nó đếm số phần tử đã qua, và báo dừng khi đủ. Hai bảng trên là "bản đồ". Phần còn lại của mục này giải thích **vì sao** intermediate lazy và short-circuit dừng được, bằng cách đi qua ba pha bên trong.

**Pha 1: dựng pipeline, chưa chạy gì cả.** Mỗi lời gọi intermediate như `filter`, `map` chỉ tạo ra một object gọi là **stage** (giai đoạn), trỏ ngược về stage trước nó. Các stage nối với nhau giống một danh sách liên kết: `nguồn ← filter ← map`. `filter` không duyệt phần tử nào cả. Stage nó tạo ra chỉ ghi nhớ một "công thức": *khi được yêu cầu, hãy dựng một **bộ nhận phần tử** (sink) chạy predicate cho mỗi phần tử, đúng thì chuyển phần tử cho bộ nhận kế tiếp, sai thì bỏ qua.*

Mỗi bộ nhận có bốn việc: chuẩn bị nhận, nhận một phần tử, báo đã hết phần tử, và trả lời câu hỏi "có muốn dừng sớm không?". Mỗi bộ nhận giữ một tham chiếu tới bộ nhận đứng sau nó. Stage của `filter` còn đánh dấu "qua filter rồi thì không còn biết trước số phần tử", vì không biết bao nhiêu phần tử sẽ bị loại.

Chính vì vậy intermediate operation được gọi là **lazy**: nếu không có terminal operation, không bộ nhận nào được tạo và không phần tử nào được đọc.

**Pha 2: terminal operation nối các bộ nhận, đi từ cuối lên đầu.** Khi bạn gọi một terminal operation như `findFirst`, nó tạo bộ nhận của riêng nó, rồi đi ngược từ stage cuối về stage đầu, nhờ mỗi stage bọc bộ nhận hiện tại vào trong bộ nhận của stage đó. Với pipeline `filter → map → findFirst`, các bước diễn ra như sau: bắt đầu với bộ nhận của `findFirst`; stage `map` bọc nó thành `map → findFirst`; stage `filter` bọc tiếp thành `filter → map → findFirst`.

Kết quả là một chuỗi bộ nhận lồng nhau. Một phần tử được đẩy vào bộ nhận của filter sẽ chạy predicate; nếu qua, nó được chuyển ngay sang bộ nhận của map, rồi của findFirst. Đây là lý do stream xử lý **theo chiều dọc**: từng phần tử đi hết cả chuỗi rồi mới tới phần tử sau. Không có list trung gian nào được tạo ra giữa các bước.

**Pha 3: đẩy dữ liệu vào chuỗi bộ nhận.** Bước cuối là lấy phần tử từ nguồn và đẩy vào bộ nhận đầu tiên. Cách đẩy phụ thuộc vào việc pipeline có thao tác **short-circuit** (có thể dừng sớm khi đã có đáp án) hay không:

- **Không có short-circuit** (pipeline kết thúc bằng `collect`, `count`...): báo "chuẩn bị", đẩy toàn bộ phần tử một lèo, rồi báo "hết". Không hỏi han gì giữa chừng.
- **Có short-circuit** (`findFirst`, `anyMatch`, `limit`...): trước **mỗi** phần tử, hỏi chuỗi bộ nhận "có muốn dừng không?"; nếu chưa muốn dừng thì đẩy đúng một phần tử vào; lặp lại cho tới khi bộ nhận muốn dừng hoặc hết phần tử.

Bộ nhận của `findFirst` trả lời câu hỏi "có muốn dừng không" rất đơn giản: đã có giá trị thì dừng.

**Nếu muốn nhìn ba pha này trong mã nguồn:** bốn đoạn dưới là nguyên văn hoặc rút gọn từ JDK, theo đúng thứ tự pha 1 → pha 2 → pha 3 → bộ nhận của `findFirst`. Đây là phần để đối chiếu, không cần nhớ tên class hay method:

```java
// Pha 1 — java.util.stream.ReferencePipeline.filter (nguyên văn)
public final Stream<P_OUT> filter(Predicate<? super P_OUT> predicate) {
    Objects.requireNonNull(predicate);
    return new StatelessOp<>(this, StreamShape.REFERENCE,
            StreamOpFlag.NOT_SIZED) {                       // "không còn biết trước số phần tử"
        @Override
        Sink<P_OUT> opWrapSink(int flags, Sink<P_OUT> sink) { // công thức dựng bộ nhận
            return new Sink.ChainedReference<>(sink) {
                @Override
                public void begin(long size) {
                    downstream.begin(-1);
                }

                @Override
                public void accept(P_OUT u) {
                    if (predicate.test(u))
                        downstream.accept(u);               // qua predicate thì chuyển cho bộ nhận kế tiếp
                }
            };
        }
    };
}
```

```java
// Pha 2 — java.util.stream.AbstractPipeline.wrapSink (nguyên văn)
final <P_IN> Sink<P_IN> wrapSink(Sink<E_OUT> sink) {
    Objects.requireNonNull(sink);
    for ( @SuppressWarnings("rawtypes") AbstractPipeline p=AbstractPipeline.this; p.depth > 0; p=p.previousStage) {
        sink = p.opWrapSink(p.previousStage.combinedFlags, sink);   // đi ngược, bọc dần
    }
    return (Sink<P_IN>) sink;
}
```

```java
// Pha 3 — java.util.stream.AbstractPipeline.copyInto (nguyên văn)
final <P_IN> void copyInto(Sink<P_IN> wrappedSink, Spliterator<P_IN> spliterator) {
    Objects.requireNonNull(wrappedSink);

    if (!StreamOpFlag.SHORT_CIRCUIT.isKnown(getStreamAndOpFlags())) {
        wrappedSink.begin(spliterator.getExactSizeIfKnown());   // không short-circuit: đẩy một lèo
        spliterator.forEachRemaining(wrappedSink);
        wrappedSink.end();
    }
    else {
        copyIntoWithCancel(wrappedSink, spliterator);
    }
}

// java.util.stream.ReferencePipeline.forEachWithCancel (nguyên văn)
final boolean forEachWithCancel(Spliterator<P_OUT> spliterator, Sink<P_OUT> sink) {
    boolean cancelled;
    do { } while (!(cancelled = sink.cancellationRequested()) && spliterator.tryAdvance(sink)); // hỏi rồi mới đẩy 1 phần tử
    return cancelled;
}
```

```java
// java.util.stream.FindOps.FindSink (rút gọn)
boolean hasValue;
public void accept(T value) { if (!hasValue) { hasValue = true; this.value = value; } }
public boolean cancellationRequested() { return hasValue; }   // đã có giá trị thì dừng
```

> 📎 **Để tra mã nguồn (không cần thuộc):** stage là `AbstractPipeline` (lớp con `ReferencePipeline`, `StatelessOp`, `StatefulOp`); bộ nhận là interface nội bộ `Sink` với `begin` / `accept` / `end` / `cancellationRequested`, bộ nhận kế tiếp là field `downstream`; cờ "không biết số phần tử" là `StreamOpFlag.NOT_SIZED`; pha 2 là `wrapSink` → `opWrapSink`; pha 3 là `copyInto`, nhánh short-circuit là `copyIntoWithCancel` → `forEachWithCancel` (dùng `Spliterator.tryAdvance`); bộ nhận của `findFirst` là `FindOps.FindSink`.

**Theo dõi một lần chạy thật.** Ta chạy `Stream.of("a","bb","ccc","dddd").filter(len > 1).map(toUpperCase).findFirst()`, trong đó filter và map có in ra mỗi khi được gọi:

| Vòng | "Có muốn dừng không?" | Phần tử | Diễn biến | In ra |
|---|---|---|---|---|
| 1 | không | "a" | filter: độ dài 1, bị loại, dừng ở bộ nhận của filter | `filter a` |
| 2 | không | "bb" | filter qua → map thành "BB" → bộ nhận của findFirst lưu lại, giờ đã "có giá trị" | `filter bb`, `map bb` |
| 3 | **có** | | vòng lặp dừng, "ccc" và "dddd" không bao giờ được đọc | |

Kết quả là `Optional[BB]`. Để ý cột "In ra": "a" chỉ đi tới filter rồi dừng; "bb" đi hết cả chuỗi; còn "ccc" và "dddd" không bao giờ được đọc. Đó là **short-circuit**: dừng ngay khi đã có đáp án. Nhờ vậy stream làm việc được cả với nguồn vô hạn, ví dụ `Stream.iterate(1, i -> i + 1).filter(...).findFirst()` vẫn kết thúc.

**Thao tác stateful phá vỡ cách xử lý theo chiều dọc.** Một số thao tác cần nhớ trạng thái qua nhiều phần tử, gọi là **stateful**. `sorted` là ví dụ rõ nhất: nó phải thấy **mọi** phần tử mới biết cái nào nhỏ nhất. Vì vậy bộ nhận của nó không chuyển phần tử xuống ngay khi nhận, mà chỉ gom vào một mảng. Đến khi được báo "hết dữ liệu", nó mới sort rồi đẩy xuống. Việc đẩy xuống có hai cách: nếu phía sau không có thao tác short-circuit thì đẩy hết không hỏi gì; nếu có, nó hỏi bộ nhận phía sau "có muốn dừng không?" trước mỗi phần tử.

**Nếu muốn nhìn đoạn này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// java.util.stream.SortedOps.SizedRefSortingSink.end (nguyên văn)
public void end() {
    Arrays.sort(array, 0, offset, comparator);              // đã thấy hết: sort
    downstream.begin(offset);
    if (!cancellationRequestedCalled) {
        for (int i = 0; i < offset; i++)                    // phía sau không short-circuit: đẩy hết
            downstream.accept(array[i]);
    }
    else {
        for (int i = 0; i < offset && !downstream.cancellationRequested(); i++)   // có: hỏi trước mỗi phần tử
            downstream.accept(array[i]);
    }
    downstream.end();
    array = null;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** bộ nhận của `sorted` là `SortedOps.SizedRefSortingSink` (biến thể không biết kích thước: `RefSortingSink`), stage là `SortedOps.OfRef` (một `StatefulOp`).

Thử chạy thật `filter → sorted → map → findFirst` trên `"dddd","a","bb","ccc"`: dòng in của filter xuất hiện cho **cả 4** phần tử, nhưng dòng in của map chỉ xuất hiện **1** lần. Từ đó rút ra quy tắc: mọi thứ **trước** `sorted` mất khả năng dừng sớm, phải xử lý hết toàn bộ đầu vào (và `sorted` trên một stream vô hạn sẽ treo mãi). Còn phần **sau** `sorted` vẫn dừng sớm được, nhờ cách đẩy thứ hai có hỏi "có muốn dừng không?" trước mỗi phần tử.

**Collector là gì?** `collect` là terminal operation phổ biến nhất, và nó nhận vào một `Collector`. Một Collector được tạo từ bốn hàm:

- `supplier`: tạo container rỗng, ví dụ một `ArrayList` mới.
- `accumulator`: thêm một phần tử vào container.
- `combiner`: gộp hai container làm một, chỉ dùng khi chạy parallel.
- `finisher`: biến đổi container ở bước cuối, ví dụ bọc list thành list không sửa được.

Bốn collector sau hay bị hỏi nhất:

```java
Map<String, Long> countBySymbol = trades.stream()
        .collect(groupingBy(Trade::symbol, counting()));                    // như GROUP BY symbol, COUNT(*)
Map<String, List<String>> idsBySymbol = trades.stream()
        .collect(groupingBy(Trade::symbol, mapping(Trade::id, toList())));
Map<Boolean, List<Trade>> bigOrSmall = trades.stream()
        .collect(partitioningBy(t -> t.qty() > 1000));                       // luôn có cả key true và false
Map<String, Trade> latestById = trades.stream()
        .collect(toMap(Trade::id, t -> t, (a, b) -> a.time().isAfter(b.time()) ? a : b, LinkedHashMap::new));
```

`toMap` là collector có nhiều bẫy nhất, nên đáng nhớ kỹ:

- **Key trùng thì ném exception** nếu bạn không truyền merge function (hàm quyết định giữ value nào khi trùng). Đã chạy thật: `IllegalStateException: Duplicate key a (attempted merging values 1 and 1)`. Đây chính là lỗi của đoạn (2) ở mục 7.1.
- **Value là `null` thì ném NPE.** Bản không có merge function gọi `Objects.requireNonNull` trên value rồi mới `putIfAbsent`. Bản có merge function thì dùng `Map.merge`, method này cũng cấm value null.
- **Map mặc định là `HashMap`**, nên không giữ thứ tự. Muốn giữ thứ tự thì truyền `LinkedHashMap::new` như ví dụ cuối ở trên.

`groupingBy` cũng có một bẫy tương tự: nếu hàm phân nhóm trả về `null` thì ném NPE với thông báo `element cannot be mapped to a null key`.

**Parallel stream chạy thế nào?** Khi bạn gọi `parallelStream()`, stream dùng **Spliterator** (một iterator có khả năng tự chia đôi) để cắt nguồn dữ liệu thành nhiều mảnh. Mức độ chia tốt hay kém tùy nguồn: ArrayList và mảng chia đôi theo index rất rẻ, còn LinkedList, `Stream.iterate` hay nguồn I/O thì chia rất kém. Các mảnh sau đó được chạy như những task trên **`ForkJoinPool.commonPool()`**, và kết quả của chúng được gộp lại bằng `combiner`.

Điều quan trọng nhất cần nhớ về commonPool là nó được **dùng chung cho cả JVM**. Số thread của nó bằng số CPU trừ một (đo thật trên máy 18 CPU: 17 thread), và thread gọi stream cũng tham gia xử lý cùng. Bạn có thể đổi số này bằng `-Djava.util.concurrent.ForkJoinPool.common.parallelism=N`. Thêm một điểm hay bị quên: `CompletableFuture.supplyAsync` nếu không truyền executor cũng chạy trên chính pool này.

### 7.3. Vì sao thiết kế như vậy — trade-off

**Vì sao stream lazy và xử lý theo chiều dọc?** Để **gộp vòng lặp** (loop fusion). Nhờ cách nối các bộ nhận ở trên, cả pipeline `filter → map → findFirst` chỉ là một vòng lặp duy nhất: không tạo list trung gian sau mỗi bước, và dừng được ngay khi có đáp án. Cái giá phải trả có hai phần. Thứ nhất, một stream chỉ dùng được **một lần**: sau terminal operation, chuỗi bộ nhận đã được nối và nguồn đã bị đọc hết, nên gọi terminal lần hai sẽ ném `IllegalStateException: stream has already been operated upon or closed`. Thứ hai, debug khó hơn vòng `for`: stack trace dài với nhiều lớp nội bộ, và phải đặt breakpoint bên trong lambda.

**Vì sao Java không có thứ tương đương `IQueryable`?** Vì Stream là một thư viện thuần runtime, chạy trên `Iterator`/`Spliterator`. Lambda trong Java được biên dịch thành bytecode bình thường. Trong C#, lambda truyền cho `IQueryable` được biên dịch thành **cây biểu thức** (expression tree), một cấu trúc dữ liệu mô tả biểu thức, và EF đọc cấu trúc đó để sinh SQL. Java không có cơ chế này, nên không có cách nào dịch `filter(o -> ...)` sang SQL. Muốn lọc ở DB, bạn dùng query method của Spring Data, JPQL, Criteria/Specification hoặc QueryDSL.

**Vì sao parallel stream dùng chung commonPool?** Để mỗi stream không phải tự tạo thread riêng. Tạo thread thì đắt, và nếu mỗi stream một bộ thread, số thread trong ứng dụng dễ bùng nổ. Cái giá là một tác vụ bị chặn trong commonPool sẽ ảnh hưởng tới tất cả những ai dùng chung pool. Parallel chỉ có lợi khi hội đủ mọi điều kiện sau:

- Dữ liệu đủ lớn, thường từ hàng chục nghìn phần tử trở lên nếu mỗi tác vụ nhẹ.
- Tác vụ tốn CPU (CPU-bound), không chờ I/O.
- Tác vụ không có trạng thái chung (stateless).
- Nguồn dữ liệu chia đôi được dễ dàng.
- Bước gộp kết quả rẻ.

Và dù đủ điều kiện, vẫn phải đo bằng JMH trước khi kết luận.

**Vì sao `reduce` đòi hỏi giá trị khởi đầu là phần tử trung hòa, và phép toán phải có tính kết hợp?** Khi chạy parallel, mỗi mảnh dữ liệu bắt đầu tính từ giá trị khởi đầu (identity), rồi kết quả các mảnh được gộp lại theo một cây có hình dạng bất kỳ. Ví dụ `reduce(10, Integer::sum)`: chạy tuần tự thì cho tổng cộng 10, nhưng chạy parallel thì mỗi mảnh cộng thêm 10 một lần, nên kết quả phụ thuộc vào số mảnh. Giá trị khởi đầu đúng cho phép cộng phải là 0. Tương tự, phép trừ không có tính kết hợp (`(a - b) - c` khác `a - (b - c)`), nên `reduce(0, (a, b) -> a - b)` cho kết quả khác nhau giữa tuần tự và parallel.

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: dùng parallel stream để gọi I/O.** Đây là đoạn (3) ở mục 7.1. Mỗi lời gọi HTTP mất 200 ms, và trong suốt thời gian đó, cả 17 thread của commonPool đều đứng chờ. Triệu chứng là những phần khác của ứng dụng cũng dùng commonPool, như các `CompletableFuture.supplyAsync` không truyền executor hay các parallel stream khác, đều chậm theo. Latency tăng mà không giải thích được. Để chẩn đoán, lấy thread dump: bạn sẽ thấy nhiều thread tên `ForkJoinPool.commonPool-worker-N` đang chờ đọc socket (stack có `SocketInputStream.read` hoặc `sun.nio.ch...`). Cách sửa là không bao giờ dùng parallel stream cho I/O. Thay vào đó, dùng một `ExecutorService` riêng có giới hạn số thread, hoặc virtual thread ở Java 21 với `Executors.newVirtualThreadPerTaskExecutor()`, kết hợp `CompletableFuture.supplyAsync(task, executor)`.

**Sự cố 2: `Duplicate key` sau nhiều tháng chạy tốt.** Đây là đoạn (2). Dữ liệu thật cuối cùng cũng xuất hiện hai bản ghi trùng khóa. Cách sửa không phải chỉ là thêm một merge function cho hết lỗi, mà là quyết định rõ chính sách khi trùng: giữ bản mới nhất, hay cộng dồn, rồi viết merge function theo chính sách đó. Nếu trùng khóa là chuyện hợp lệ trong nghiệp vụ, hãy dùng `groupingBy` để giữ tất cả. Và thêm một test với dữ liệu trùng.

**Sự cố 3: side effect trong parallel stream.** `orders.parallelStream().forEach(result::add)`, với `result` là một `ArrayList` bình thường, sẽ làm mất phần tử hoặc ném `ArrayIndexOutOfBoundsException`, vì nhiều thread cùng ghi vào một list không thread-safe. Cách sửa là dùng `collect` hoặc `toList()`: collector tự tạo container riêng cho mỗi mảnh rồi gộp lại, không có ai ghi chung.

Một bẫy liên quan là logic đặt trong `peek` có thể **không chạy**. Đã thử thật: `List.of(1,2,3).stream().peek(print).count()` không in gì từ Java 9 trở đi. Lý do là nguồn biết trước kích thước, nên `count()` trả luôn kích thước mà không cần duyệt phần tử nào. `peek` chỉ nên dùng để debug.

**Sự cố 4: kéo cả bảng về để lọc.** Đây là đoạn (1). Triệu chứng là heap tăng vọt, GC chạy lâu, và trong SQL log (bật bằng `spring.jpa.show-sql` hoặc qua datasource-proxy) bạn thấy câu `select ... from orders` không có mệnh đề `where`. Cách sửa là đẩy điều kiện lọc xuống câu query. Nếu thật sự phải xử lý toàn bảng, hãy đọc theo trang, hoặc để repository trả về `Stream<Order>` (Spring Data hỗ trợ, nhưng cần có transaction đang mở và nhớ đóng stream sau khi dùng).

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `map` và `flatMap` khác nhau thế nào?** Đáp: `map` là quan hệ một-một: mỗi phần tử biến thành đúng một phần tử. `flatMap` là một-nhiều rồi làm phẳng: mỗi phần tử biến thành một stream con, và các stream con được nối lại thành một stream. Ví dụ `orders.stream().flatMap(o -> o.lines().stream())` cho ra stream của mọi dòng lệnh trong mọi lệnh. Java 16 có thêm `mapMulti`, làm việc tương tự mà không cần tạo stream con.

**Hỏi: `findFirst` và `findAny` khác gì?** Đáp: Khi chạy tuần tự thì như nhau. Khi chạy parallel, `findFirst` phải tôn trọng thứ tự ban đầu của phần tử (encounter order), nên dù một mảnh phía sau đã tìm thấy kết quả, nó vẫn phải chờ các mảnh phía trước. `findAny` thì lấy phần tử nào tìm được trước, nên nhanh hơn. Cùng ý tưởng đó, gọi `unordered()` để bỏ ràng buộc thứ tự giúp `distinct` và `limit` chạy parallel nhanh hơn.

**Hỏi: `Stream.toList()` khác `collect(Collectors.toList())` thế nào?** Đáp: `toList()` (Java 16) trả về một list **không sửa được**, gọi `add` sẽ ném `UnsupportedOperationException`, nhưng nó cho phép phần tử null. `Collectors.toList()` không cam kết trả loại list nào, trên thực tế trả `ArrayList` sửa được. `Collectors.toUnmodifiableList()` (Java 10) thì vừa không sửa được vừa cấm null.

**Hỏi: Muốn chạy parallel stream trên một pool riêng thì làm sao?** Đáp: Không có API chính thức cho việc này. Mẹo hay gặp là `customPool.submit(() -> list.parallelStream()...collect(...)).get()`: vì stream được khởi động từ bên trong một worker của `customPool`, các task con nó tạo ra cũng chạy trong pool đó. Nhưng đây là hành vi của bản cài đặt hiện tại, không được đặc tả, nên có thể thay đổi. Với I/O thì vẫn nên dùng executor riêng và CompletableFuture như đã nói.

**Hỏi: Stream có nhanh hơn vòng for không?** Đáp: Với tác vụ nhỏ, stream thường chậm hơn một chút, vì phải tạo các object của pipeline, gọi qua lambda, và boxing nếu dùng `Stream<Integer>` thay vì `IntStream`. Lợi thế của stream là dễ đọc khi có nhiều bước biến đổi và gộp dữ liệu. Với vòng lặp chạy rất nhiều lần trên số nguyên thủy, hãy dùng `IntStream`/`mapToInt` để tránh boxing, hoặc dùng vòng for thường.

**Hỏi: Tự viết một Collector thì cần những gì?** Đáp: Dùng `Collector.of(supplier, accumulator, combiner, finisher, characteristics...)` với bốn hàm đã nói ở mục 7.2. `combiner` phải gộp đúng hai container, vì nó được dùng khi chạy parallel. Phần characteristics là các cờ tối ưu: `IDENTITY_FINISH` báo rằng finisher không làm gì nên có thể bỏ qua, `UNORDERED` báo kết quả không phụ thuộc thứ tự, `CONCURRENT` báo dùng chung một container an toàn đa luồng cho mọi mảnh. Ngoài ra, Java 12 có `Collectors.teeing` để gộp kết quả của hai collector, và Java 24 có Stream Gatherers (method `gather`) để tự viết intermediate operation.

### 7.6. Trả lời mẫu

**Bản 30 giây.** *"Stream là một pipeline gồm nguồn dữ liệu, các intermediate operation lazy, và một terminal operation để kích hoạt. Intermediate chỉ dựng các stage; đến terminal mới nối chúng thành một chuỗi bộ nhận (sink) và đẩy dữ liệu qua. Mỗi phần tử đi hết chuỗi rồi mới tới phần tử sau, nên findFirst dừng sớm được, còn sorted thì phải đọc hết đầu vào. Stream chỉ dùng được một lần và chạy trong bộ nhớ, không dịch sang SQL như IQueryable. toMap gặp key trùng thì ném exception, nên tôi luôn truyền merge function. Parallel stream chạy trên commonPool dùng chung cho cả JVM, nên tôi không bao giờ làm I/O chặn trong đó."*

**Bản 2 phút.** *"Bên trong, mỗi intermediate operation như filter chỉ tạo một stage trỏ về stage trước, biết cách dựng một bộ nhận phần tử (sink), chứ không duyệt gì. Khi gọi terminal, stream đi từ stage cuối ngược lên đầu để nối thành chuỗi bộ nhận của filter, map, findFirst, rồi đẩy từng phần tử từ nguồn vào bộ nhận đầu tiên.*

*Nếu pipeline có thao tác short-circuit, trước mỗi phần tử nó hỏi chuỗi bộ nhận có muốn dừng chưa. Bộ nhận của findFirst trả lời có ngay khi đã có giá trị. Vì vậy với a, bb, ccc, dddd, chỉ có filter a, filter bb, map bb được in ra rồi dừng. Thao tác stateful như sorted thì gom hết phần tử vào mảng, đến khi hết dữ liệu mới sort và đẩy xuống; mọi thứ trước sorted phải xử lý hết, phần sau vẫn dừng sớm được. Thiết kế này gộp tất cả thành một vòng lặp và không tạo collection trung gian; cái giá là stream chỉ dùng một lần.*

*Với Collectors, tôi dùng groupingBy kèm các collector con như counting hay mapping. Với toMap tôi luôn truyền merge function, vì key trùng sẽ ném IllegalStateException, và value null thì NPE.*

*Parallel stream chia nguồn bằng Spliterator và chạy trên commonPool, với số thread bằng số CPU trừ một, dùng chung với CompletableFuture mặc định. Vì vậy một parallel stream gọi HTTP có thể làm nghẽn cả ứng dụng. Tôi chỉ dùng parallel cho tác vụ tốn CPU trên dữ liệu lớn, nguồn chia tốt, và có đo đạc; còn I/O thì tôi dùng executor riêng hoặc virtual thread."*

▶ Chạy thử: [`modern/StreamLazinessDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/StreamLazinessDemo.java) — lazy, xử lý từng phần tử, short-circuit; thêm `.sorted(...)` trước `findFirst` để thấy phần trước `sorted` phải chạy hết. [`modern/CollectorsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/CollectorsDemo.java) — `groupingBy`, `partitioningBy`, `toMap` ném khi trùng key.
📖 Bản full: [Phần 4](../01-java-core/04-java8-den-21-features.md#phần-4-stream-api-chuyên-sâu), [Phần 5](../01-java-core/04-java8-den-21-features.md#phần-5-collectors), [Phần 6 bản full](../01-java-core/04-java8-den-21-features.md#phần-6-parallel-stream-và-các-bẫy)

---

## 8. Optional: dùng đúng và dùng sai

**Interviewer muốn kiểm tra gì.** Câu hỏi thường là *"Optional dùng để làm gì? `orElse` khác `orElseGet` thế nào?"*. Câu thứ hai là một câu bẫy kinh điển. Người hỏi không muốn nghe câu học thuộc "orElseGet lười hơn", mà muốn bạn giải thích bằng **quy tắc tính đối số của Java**. Ở mức senior, bạn còn phải nói được Optional nên dùng ở đâu, không nên dùng ở đâu (làm field, làm tham số, bọc collection), và vì sao.

### 8.1. Bài toán cụ thể

Method dưới đây tìm user theo email, nếu chưa có thì tạo một user khách. Trông rất gọn:

```java
public User findOrCreate(String email) {
    return userRepository.findByEmail(email)
            .orElse(createGuestUser(email));      // createGuestUser INSERT vào DB
}
```

Nhưng mỗi lần gọi, kể cả khi user đã tồn tại, hệ thống vẫn tạo thêm một user khách trong DB. Sau một tháng, bảng `users` có hàng trăm nghìn bản ghi rác. Nếu bảng có unique constraint trên email thì còn tệ hơn: request báo lỗi `DataIntegrityViolationException` một cách khó hiểu, dù user đã có sẵn.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** eager evaluation (đối số được tính trước khi gọi method), `orElse` / `orElseGet` / `orElseThrow`, `map` / `flatMap`, Optional chỉ dùng làm kiểu trả về.

**`orElse` có gì sai?** Hãy nhìn mã thật của hai method. Chúng gần như giống hệt nhau:

```java
// java.util.Optional (nguyên văn)
public T orElse(T other) {
    return value != null ? value : other;
}

public T orElseGet(Supplier<? extends T> supplier) {
    return value != null ? value : supplier.get();
}
```

Bản thân `orElse` không gọi hàm nào cả: nó chỉ chọn giữa giá trị Optional đang chứa và đối số bạn truyền vào. Vấn đề không nằm trong `orElse`, mà nằm ở **thứ tự tính toán của Java**: mọi đối số được tính xong **trước** khi method được gọi (gọi là eager evaluation). Để có giá trị `other` truyền vào `orElse`, Java phải chạy `createGuestUser(email)` trước đã. Theo dõi từng bước của `findByEmail(email).orElse(createGuestUser(email))` khi user đã tồn tại:

| Bước | Việc xảy ra | Ghi chú |
|---|---|---|
| 1 | `findByEmail(email)` chạy query, trả `Optional[User#42]` | |
| 2 | Tính đối số: gọi `createGuestUser(email)` → **INSERT** user khách | Xảy ra trước khi `orElse` được gọi |
| 3 | Gọi `orElse(guest)`: Optional có giá trị nên trả `User#42` | `guest` bị bỏ đi, nhưng đã ghi vào DB |

Với `orElseGet(() -> createGuestUser(email))`, đối số vẫn được tính trước, nhưng đối số giờ là một **lambda**: một object đóng gói đoạn code cần chạy, chứ không phải kết quả của đoạn code đó. Tạo lambda thì không chạy thân của nó. Thân lambda chỉ chạy khi ai đó gọi `supplier.get()`, và `orElseGet` chỉ gọi nó trong nhánh Optional rỗng.

**Optional bên trong là gì?** Rất đơn giản: một class `final` chỉ có một field `private final` giữ giá trị (hoặc `null` nếu rỗng). `Optional.empty()` trả về một object rỗng duy nhất dùng chung (singleton). Optional thuộc loại **value-based class**, nghĩa là bạn chỉ nên quan tâm tới giá trị nó chứa, không nên dựa vào danh tính object: đừng so sánh bằng `==`, đừng `synchronized` trên nó, đừng dùng identity hash của nó.

**Có ba cách tạo một Optional**, chọn theo việc bạn biết gì về giá trị:

1. **`Optional.of(value)`**: khi chắc chắn giá trị khác null. Nếu lỡ là null, nó ném NPE **ngay tại chỗ**, giúp phát hiện sớm giả định sai.
2. **`Optional.ofNullable(value)`**: khi giá trị có thể null, ví dụ kết quả của `map.get(k)` hay một API cũ. Null thì cho Optional rỗng.
3. **`Optional.empty()`**: trả rõ ràng một Optional rỗng.

```java
Optional<User> a = Optional.of(currentUser);            // currentUser chắc chắn có
Optional<User> b = Optional.ofNullable(cache.get(id));   // cache có thể trả null
Optional<User> c = Optional.empty();                     // không tìm thấy
```

**Các method của Optional chia thành bốn nhóm**, và gần như mọi câu hỏi về Optional đều xoay quanh việc chọn đúng method trong nhóm:

| Nhóm | Method | Dùng khi |
|---|---|---|
| Kiểm tra | `isPresent()`, `isEmpty()` (Java 11) | Hiếm khi cần; thường có cách viết tốt hơn |
| Biến đổi | `map`, `flatMap`, `filter`, `or` (Java 9) | Xử lý giá trị nếu có, giữ rỗng nếu rỗng |
| Lấy giá trị ra | `orElse(x)`, `orElseGet(supplier)`, `orElseThrow(...)`, `get()` | Kết thúc chuỗi; chọn theo bảng dưới |
| Chạy hành động | `ifPresent(action)`, `ifPresentOrElse(action, emptyAction)` (Java 9) | Có side effect, không cần giá trị trả về |

Nhóm "lấy giá trị ra" là nơi bẫy của mục 8.1 nằm. Quy tắc chọn: `orElse` cho hằng số hoặc giá trị đã có sẵn; `orElseGet` cho giá trị phải tính hoặc có side effect; `orElseThrow` khi rỗng là lỗi nghiệp vụ; còn `get()` thì nên tránh, vì nó ném `NoSuchElementException` với thông điệp vô nghĩa.

Các thao tác chính được dùng như sau:

```java
String name = repo.findById(id)
        .map(User::getName)                   // có → biến đổi; rỗng → vẫn rỗng
        .filter(n -> !n.isBlank())
        .orElse("anonymous");                 // hằng số có sẵn: orElse là đúng
User u = repo.findById(id)
        .orElseThrow(() -> new NotFoundException("User " + id));
repo.findById(id).ifPresentOrElse(this::notify, () -> log.warn("missing {}", id)); // Java 9
```

Đọc chuỗi đầu tiên: nếu có user thì `map` lấy tên; `filter` loại tên trống; cuối cùng `orElse` trả `"anonymous"` nếu ở bước nào đó Optional trở thành rỗng. Ở đây `orElse` là đúng, vì `"anonymous"` là hằng số có sẵn, không tốn gì để "tính".

Một vài chi tiết của các method này hay bị hỏi:

- `map` tự bọc kết quả của hàm bằng `Optional.ofNullable`, nên nếu hàm trả `null` thì kết quả là Optional rỗng, không phải lỗi.
- `flatMap` dùng khi hàm của bạn đã trả về sẵn một `Optional`. Nếu dùng `map` trong trường hợp đó, bạn sẽ nhận `Optional<Optional<T>>`.
- Các bản Java sau bổ sung thêm: Java 9 có `or(() -> otherOptional)` và `stream()`; Java 10 có `orElseThrow()` không tham số, cùng tác dụng với `get()` nhưng tên nói rõ là có thể ném; Java 11 có `isEmpty()`.

### 8.3. Vì sao thiết kế như vậy — trade-off

**Optional được tạo ra để làm gì?** Brian Goetz, kiến trúc sư ngôn ngữ Java, nói rõ Optional được tạo ra **chủ yếu để làm kiểu trả về**, cho những method mà "không có kết quả" là chuyện bình thường. Mục đích là để chính **kiểu trả về nói** cho người gọi biết kết quả có thể vắng mặt, thay vì trả `null` rồi người gọi quên kiểm tra. Optional không phải công cụ để thay thế mọi `null` trong chương trình. Ba quy tắc dưới đây đều suy ra từ mục đích đó.

**Vì sao không dùng Optional làm field?** Có ba lý do. Optional **không implement Serializable**, và đây là quyết định cố ý, chính để ngăn người ta dùng nó làm field. JPA/Hibernate không map được field kiểu Optional. Và mỗi field Optional là thêm một object bọc ngoài, tốn bộ nhớ. Nếu muốn API rõ ràng, hãy để field là kiểu thường, còn getter trả `Optional.ofNullable(field)`.

**Vì sao không dùng Optional làm tham số?** Người gọi phải tự bọc giá trị, kiểu `process(Optional.of(x))`, rất rườm rà. Tệ hơn, họ vẫn có thể truyền `null` vào chính tham số Optional đó, nên chẳng an toàn hơn chút nào. Hãy dùng overload (một bản có tham số, một bản không), hoặc tham số có thể null kèm ghi chú rõ ràng.

**Vì sao không bọc collection trong Optional?** Vì `Optional<List<T>>` có tới hai trạng thái "rỗng": Optional rỗng, và Optional chứa một list rỗng. Người gọi không biết hai trạng thái đó khác nhau thế nào. Trả về list rỗng là đủ.

> 💡 Liên hệ .NET: C# 8 giải quyết cùng bài toán bằng **nullable reference types** (`string?`): compiler kiểm tra null ngay lúc biên dịch, và không tốn thêm object nào. Java chưa có tính năng tương đương ở mức ngôn ngữ. Hướng bổ sung hiện nay là dùng các annotation `@Nullable`/`@NonNull` (từ JSpecify hoặc Spring) kết hợp với công cụ kiểm tra như NullAway.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: `orElse` với giá trị có side effect hoặc tốn kém.** Ngoài bài toán tạo user khách, một ví dụ khác là `orElse(loadDefaultConfigFromRemote())`, gọi HTTP ở mọi request dù hiếm khi cần tới. Triệu chứng là bản ghi rác trong DB, hoặc những query, những lời gọi HTTP thừa trong SQL log hay hệ thống tracing. Cách sửa là đổi sang `orElseGet`. Quy tắc dễ nhớ: dùng `orElse` cho hằng số hoặc giá trị **đã có sẵn**, dùng `orElseGet` cho mọi thứ cần tính toán.

**Sự cố 2: method khai báo trả Optional nhưng lại trả `null`.** Ví dụ một method khai báo `Optional<User>` nhưng thân là `return cache.get(id);`, mà cache trả về `null` khi không có. Người gọi tin vào kiểu trả về, gọi `.map(...)` và nhận NPE. SonarQube và IntelliJ đều có inspection bắt lỗi này, và nó cũng nên bị bắt khi review. Cách sửa: luôn bọc bằng `Optional.ofNullable(...)`.

**Sự cố 3: gọi `get()` mà không kiểm tra.** `repo.findById(id).get()` ném `NoSuchElementException: No value present` khi không có bản ghi. Thông điệp này vô nghĩa với người vận hành đọc log. Hãy dùng `orElseThrow(() -> new OrderNotFoundException(id))` để có một lỗi nghiệp vụ rõ ràng, rồi map nó sang HTTP 404 ở exception handler.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `Optional.of` và `Optional.ofNullable` khác gì?** Đáp: `of(null)` ném NPE ngay lập tức. Dùng nó khi bạn chắc chắn giá trị không null, và muốn phát hiện sớm nếu giả định đó sai. `ofNullable(null)` thì trả về `Optional.empty()`.

**Hỏi: Gọi `isPresent()` rồi `get()` có sai không?** Đáp: Không sai về kết quả. Nhưng đó chỉ là cách viết dài dòng hơn của `if (x != null)`, và bạn mất hết lợi ích của Optional. Nên dùng `map`, `filter`, các method `orElse...` hay `ifPresent`.

**Hỏi: `findById` của Spring Data trả Optional, còn `getReferenceById` thì sao?** Đáp: `getReferenceById` (trước đây tên là `getOne`) trả về một **proxy** lazy: một object giả đứng thay cho entity, chưa truy vấn DB. Nếu bản ghi không tồn tại, bạn chỉ nhận `EntityNotFoundException` khi truy cập vào một field của nó. Dùng method này khi bạn chỉ cần một tham chiếu để gán quan hệ, ví dụ `order.setCustomer(ref)`, mà không cần tải dữ liệu của customer.

**Hỏi: Optional có làm chậm chương trình không?** Đáp: Mỗi Optional có giá trị là một object nhỏ. Trong code nghiệp vụ thông thường thì chi phí này không đáng kể. Hơn nữa, nếu Optional không thoát ra khỏi method tạo ra nó, JIT thường loại bỏ hẳn việc tạo object nhờ **escape analysis** (phân tích để biết object có bị dùng bên ngoài không). Chỉ trong vòng lặp chạy cực nhiều lần thì mới nên tránh. Với số nguyên thủy, có sẵn `OptionalInt`, `OptionalLong`, `OptionalDouble` để tránh boxing.

**Hỏi: Làm sao lấy ra các giá trị có mặt từ một `List<Optional<T>>`?** Đáp: Từ Java 9, viết `list.stream().flatMap(Optional::stream).toList()`. Mẹo nằm ở `Optional.stream()`: nó trả về stream có 1 phần tử nếu có giá trị, 0 phần tử nếu rỗng, nên `flatMap` tự động bỏ các Optional rỗng.

### 8.6. Trả lời mẫu

**Bản 30 giây.** *"Optional dùng làm kiểu trả về, để API nói rõ rằng kết quả có thể không có, như findById, và người gọi xử lý bằng map, filter, orElse hay orElseThrow. orElse luôn tính đối số của nó, vì Java tính mọi đối số trước khi gọi method; còn orElseGet nhận một lambda và chỉ gọi khi Optional rỗng. Vì vậy giá trị mặc định nào tốn kém hay có side effect thì tôi dùng orElseGet. Tôi không dùng Optional làm field hay tham số, không bọc collection, và không bao giờ trả null từ một method khai báo trả Optional."*

**Bản 2 phút.** *"Optional được tạo ra chủ yếu để làm kiểu trả về, thay cho việc trả null rồi người gọi quên kiểm tra. Mã của orElse rất đơn giản: value khác null thì trả value, ngược lại trả other. Nhưng vì Java tính đối số trước khi gọi method, orElse(createGuestUser()) luôn chạy createGuestUser, kể cả khi user đã có. Tôi từng thấy chính lỗi này sinh hàng loạt bản ghi rác trong DB. orElseGet thì nhận một Supplier; tạo lambda không chạy gì cả, và get chỉ được gọi trong nhánh rỗng.*

*Về chỗ nên dùng: Optional không Serializable và JPA không map được, nên tôi không dùng làm field. Làm tham số thì vô ích, vì người gọi vẫn truyền null vào được. Bọc collection thì sinh ra hai kiểu rỗng; trả list rỗng là đủ. Tôi cũng thay get bằng orElseThrow với một exception nghiệp vụ, để exception handler map nó sang 404.*

*So với C#: bên đó nullable reference types giải quyết vấn đề ngay ở compiler, còn bên Java tôi dùng Optional cho kiểu trả về, cộng annotation Nullable cho phần còn lại."*

▶ Chạy thử: [`modern/OptionalDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/OptionalDemo.java) — `orElse` luôn tính đối số còn `orElseGet` thì không.
📖 Bản full: [Phần 7 bản full](../01-java-core/04-java8-den-21-features.md#phần-7-optional-dùng-đúng-cách)

---

## 9. Record, sealed và pattern matching

**Interviewer muốn kiểm tra gì.** Với vị trí dùng Java 17/21, câu hay gặp là *"Record là gì, dùng làm JPA entity được không?"*, *"Sealed class để làm gì?"*, hoặc một đề bài thiết kế như *"mô hình hóa kết quả thanh toán gồm thành công, thất bại, đang chờ"*. Người hỏi muốn thấy bạn biết lối **data-oriented programming** (lập trình hướng dữ liệu): kết hợp record, sealed và switch pattern matching để compiler kiểm tra giúp bạn rằng mọi trường hợp đều đã được xử lý.

### 9.1. Bài toán cụ thể

Trước Java 17, kết quả thanh toán thường được mô hình hóa bằng một class với trường `status` và vài trường "tùy trạng thái":

```java
class PaymentResult {
    String status;        // "SUCCESS" | "FAILED" | "PENDING"
    String txId;          // chỉ có nghĩa khi SUCCESS
    String reason;        // chỉ có nghĩa khi FAILED
}
switch (result.status) {
    case "SUCCESS": ...; break;
    case "FAILED":  ...; break;
    default: throw new IllegalStateException();   // PENDING rơi vào đây
}
```

Thiết kế này có hai điểm yếu. Thứ nhất, field nào có nghĩa lại phụ thuộc vào giá trị của `status`, nên rất dễ đọc nhầm `txId` của một giao dịch thất bại và nhận `null`. Thứ hai, khi thêm trạng thái `REFUNDED`, mọi `switch` trong hệ thống âm thầm rơi vào `default` và chỉ nổ **lúc runtime**. Java 17/21 cho phép biến cả hai vấn đề thành lỗi **compile**.

### 9.2. Bên trong hoạt động thế nào — đi từng bước

Có ba mảnh ghép, mỗi mảnh giải quyết một phần: record để mỗi trạng thái chỉ chứa đúng dữ liệu của nó, sealed để liệt kê đóng các trạng thái có thể có, và switch pattern matching để xử lý từng trạng thái với sự kiểm tra của compiler.

**Cần nhớ:** record (canonical / compact constructor, bất biến nông), `sealed` + `permits`, record pattern, guard `when`, exhaustiveness.

**Record (Java 16): class chở dữ liệu mà compiler viết hộ.** Khi bạn khai báo `record Success(String txId, long amount) {}`, compiler sinh ra:

- Một class `final`, kế thừa `java.lang.Record`.
- Một field `private final` cho mỗi **component** (mỗi thành phần khai báo trong ngoặc).
- Một **canonical constructor**: constructor nhận đủ các component theo đúng thứ tự.
- Các accessor `txId()`, `amount()`. Lưu ý không có tiền tố `get`.
- `equals`, `hashCode`, `toString` dựa trên tất cả component. Chúng được cài qua `invokedynamic`, tức là JVM sinh mã lúc chạy, nên file `.class` không bị phình to.

Record cũng có giới hạn: không có instance field nào khác ngoài các component, và không `extends` được class khác. Nhưng nó vẫn implement được interface, có static field và static method, có method thường, và có thể generic.

**Compact constructor** là một dạng constructor đặc biệt của record, viết không có danh sách tham số, dùng để kiểm tra và chuẩn hóa dữ liệu đầu vào. Điểm cần hiểu là compiler tự gán các field **sau khi** thân constructor chạy xong. Vì vậy nếu trong thân bạn gán lại một tham số, giá trị mới đó sẽ là giá trị được lưu vào field:

```java
record Order(String id, List<String> items) {
    Order {
        Objects.requireNonNull(id, "id");
        items = List.copyOf(items);   // record chỉ bất biến NÔNG: phải copy component mutable
    }
}
var items = new ArrayList<>(List.of("x"));
var o = new Order("O1", items);
items.add("y");
System.out.println(o);              // Order[id=O1, items=[x]]  (đã chạy thật)
```

Dòng `items = List.copyOf(items)` là lý do record in ra `[x]` dù list bên ngoài đã thêm `"y"`. Record chỉ bất biến **nông**: field `items` là `final`, nhưng object list mà nó trỏ tới vẫn có thể bị sửa. Nếu không có `List.copyOf`, record và code bên ngoài cùng trỏ tới một list; sửa list bên ngoài là sửa luôn nội dung record, và `hashCode` của record đổi theo. Điều đó cực kỳ nguy hiểm nếu record đang làm key của HashMap (xem sự cố 1 ở mục 1.4).

**Sealed (Java 17): liệt kê đóng các kiểu con.** Khai báo `sealed interface PaymentResult permits Success, Failed, Pending {}` nói rằng **chỉ đúng** ba kiểu này được implement `PaymentResult`, không ai khác. Mỗi kiểu con phải chọn một trong ba trạng thái:

- `final`: không ai kế thừa tiếp được. Record vốn đã ngầm là final.
- `sealed`: tiếp tục giới hạn danh sách con của chính nó.
- `non-sealed`: mở lại cho kế thừa tự do từ điểm này.

Các kiểu con phải nằm cùng module, hoặc cùng package nếu dự án không dùng module. Nếu tất cả nằm chung một file thì có thể bỏ phần `permits`, compiler tự suy ra. Danh sách này được ghi vào file `.class`, và JVM cũng kiểm tra nó lúc nạp class, nên không ai lách được bằng cách biên dịch riêng một class con.

**Pattern matching cho switch và record pattern (Java 21).** Đây là mảnh ghép cuối: một switch có thể vừa kiểm tra kiểu, vừa "mở" record ra thành các biến, vừa thêm điều kiện phụ. Đoạn sau đã biên dịch và chạy thật:

```java
static String message(PaymentResult r) {
    return switch (r) {
        case Success(String txId, long amount) when amount > 1_000_000 -> "OK lớn " + txId;
        case Success(var txId, var amount)                              -> "OK " + txId;
        case Failed(String reason) when reason.isBlank()                -> "Lỗi không rõ";
        case Failed(String reason)                                      -> "Lỗi: " + reason;
        case Pending p                                                  -> "Đang chờ";
    };   // không cần default
}
```

Mỗi nhánh `case` đọc như sau. `Success(String txId, long amount)` là một **record pattern**: nó kiểm tra `r` có phải `Success` không, nếu đúng thì gọi các accessor và gán kết quả vào hai biến `txId`, `amount`. Phần `when amount > 1_000_000` là một **guard** (điều kiện phụ): nhánh chỉ khớp khi điều kiện này đúng. Các nhánh được thử từ trên xuống, nhánh đầu tiên khớp sẽ chạy. Bảng sau là kết quả của các thử nghiệm thật:

| Thử nghiệm | Kết quả thật |
|---|---|
| `message(new Success("T1", 2_000_000))` | `OK lớn T1` (guard `when` đúng) |
| `message(new Failed(" "))` | `Lỗi không rõ` |
| Xóa dòng `case Pending p` | Lỗi compile: `the switch expression does not cover all possible input values` |
| `message(null)` | `NullPointerException` (switch không có `case null` thì ném NPE như trước) |
| Đặt `case Failed(String reason)` lên trước dòng có guard | Lỗi compile: nhánh sau bị **dominated** (nhánh trước đã bắt hết trường hợp của nó) |

Dòng thứ ba của bảng là điều quan trọng nhất. Vì `PaymentResult` là sealed, compiler biết **chính xác** tập kiểu con là đóng, nên nó kiểm tra được switch đã xử lý đủ mọi trường hợp chưa (gọi là **exhaustiveness**). Thiếu một nhánh là lỗi compile ngay. Đây là thứ giải quyết điểm yếu thứ hai của bài toán: thêm `Refunded` vào `permits` thì mọi switch chưa xử lý nó đều báo lỗi.

Dòng cuối của bảng nói về **dominance** (lấn át): nếu một nhánh phía trên đã bắt hết mọi trường hợp mà nhánh phía dưới có thể bắt, nhánh dưới không bao giờ chạy được, và compiler báo lỗi.

Record pattern còn lồng được nhiều tầng, ví dụ `case Filled(Order(var id, var items), var price)` mở cả record `Order` nằm bên trong record `Filled`. Một chi tiết cuối: phòng trường hợp ai đó thêm kiểu con rồi chỉ biên dịch lại riêng interface mà không biên dịch lại switch, compiler vẫn chèn sẵn một nhánh ẩn ném `MatchException` lúc runtime.

### 9.3. Vì sao thiết kế như vậy — trade-off

**Vì sao record bất biến, và vì sao accessor không có tiền tố `get`?** Record được thiết kế như một **nominal tuple**, tức một bộ dữ liệu có tên. Trạng thái của nó chính là các component, không có gì ẩn giấu thêm. Đó là điều kiện để `equals`/`hashCode` tự sinh có ý nghĩa, và để record pattern "mở" ngược record ra thành các component được. Accessor được đặt trùng tên component để constructor và accessor đối xứng nhau: `new Success(txId, amount)` thì lấy ra bằng `txId()` và `amount()`. Cái giá là record không dùng được ở những chỗ framework đòi hỏi kiểu JavaBean truyền thống, có setter, constructor rỗng, hoặc class không final.

**Vì sao record không làm JPA entity được?** Hibernate cần bốn thứ ở một entity, và record vi phạm cả bốn:

- **Constructor không tham số**: Hibernate tạo object rỗng trước, rồi mới gán từng field từ dữ liệu DB.
- **Field sửa được**: cơ chế **dirty checking** của Hibernate so trạng thái hiện tại với ảnh chụp lúc tải để biết cần UPDATE gì, và nó cần ghi lại giá trị vào field.
- **Class không final**: để lazy loading, Hibernate tạo **proxy** bằng một class con sinh lúc runtime.
- **Danh tính ổn định theo thời gian**: entity là "cùng một bản ghi" dù dữ liệu thay đổi, trong khi record so bằng nhau theo mọi field.

Record lại rất hợp cho các vai trò khác: DTO, projection của Spring Data (ví dụ `List<OrderSummary> findByStatus(...)` với `record OrderSummary(String id, BigDecimal amount)`), value object, key của map, message Kafka hay event, và `@Embeddable` (Hibernate 6.2 trở lên hỗ trợ record làm embeddable).

**So với đa hình truyền thống và Visitor pattern thì sao?** Với đa hình truyền thống, mỗi class con override một method như `handle()`. Cách này dễ **thêm kiểu mới** (viết thêm một class), nhưng khó **thêm thao tác mới** (phải sửa mọi class con). Sealed kết hợp switch thì ngược lại: thêm thao tác mới chỉ là viết thêm một switch; còn thêm kiểu mới thì phải sửa mọi switch, nhưng compiler chỉ ra từng chỗ một. Sự đánh đổi này có tên là **expression problem**, và bạn chọn bên nào tùy vào thứ gì thay đổi thường xuyên hơn trong domain của mình. Với những domain đóng như trạng thái thanh toán, loại lệnh hay loại sự kiện, sealed cộng switch gọn hơn Visitor rất nhiều.

> 💡 Liên hệ .NET: `sealed` của C# nghĩa là "không ai được kế thừa", tương đương `final` của Java. `sealed` của Java mang nghĩa khác: "chỉ những class được liệt kê mới được kế thừa". Record của Java giống `record class` của C# 9, nhưng không có biểu thức `with` để tạo bản sao có sửa đổi, và không thể làm cho mutable.

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: record "bất biến" nhưng bị sửa ngầm.** Đây là trường hợp component là `List` hay mảng mà không được copy trong constructor. Code bên ngoài sửa list, và nội dung record thay đổi theo. Nếu record đang làm key trong một cache, entry sẽ "biến mất" theo đúng cơ chế đã nói ở mục 1.4. Cách sửa là copy phòng thủ (defensive copy): dùng `List.copyOf` trong compact constructor. Với mảng thì phức tạp hơn: phải clone cả trong constructor lẫn trong accessor, và phải override `equals` vì `equals` tự sinh so mảng theo reference chứ không theo nội dung.

**Sự cố 2: Jackson và serialization.** Jackson hỗ trợ record từ bản 2.12 (đi kèm Spring Boot 2.5 trở lên), và dùng canonical constructor để tạo record. Có hai lỗi hay gặp. Một là thư viện cũ, hoặc một `ObjectMapper` cấu hình tay, không nhận ra record và báo lỗi "no Creators". Hai là đổi tên một component làm vỡ hợp đồng JSON với client, vì tên accessor chính là tên field trong JSON. Cách sửa: nâng cấp Jackson, và dùng `@JsonProperty` khi cần giữ tên field cũ.

**Sự cố 3: `default` làm mất lợi ích của việc kiểm tra đủ trường hợp.** Nhiều người có thói quen luôn thêm `default -> throw ...` vào mọi switch. Với sealed type, nhánh `default` đó bắt luôn mọi kiểu con mới, nên compiler **không** còn báo lỗi khi bạn thêm kiểu con. Bạn quay về đúng vấn đề của cách cũ. Quy ước nên đặt: switch trên sealed type thì không viết `default`.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Có override được accessor hay `equals` của record không?** Đáp: Được, miễn là giữ đúng signature: accessor phải `public` và cùng kiểu trả về. Một ví dụ hợp lý là accessor trả bản copy của mảng thay vì chính mảng. Nhưng đừng thay đổi ý nghĩa, ví dụ cho accessor trả một giá trị khác với component. Làm vậy phá vỡ quy ước rằng một record có thể được dựng lại y hệt từ các accessor của nó.

**Hỏi: Record có làm key của HashMap tốt không?** Đáp: Rất tốt, với điều kiện mọi component đều bất biến. `equals` và `hashCode` tự sinh dựa trên mọi component nên luôn đúng contract. Đây chính là cách viết lại `OrderKey` ở mục 1.1 chỉ trong một dòng: `record OrderKey(String accountId, String clientOrderId) {}`.

**Hỏi: Pattern matching cho `instanceof` (Java 16) khác gì cách cũ?** Đáp: `if (obj instanceof String s && s.length() > 5)` gộp ba việc làm một: kiểm tra kiểu, ép kiểu và khai báo biến. Biến `s` chỉ tồn tại ở những chỗ mà compiler chứng minh được phép kiểm tra đã đúng, gọi là **flow scoping**. Ví dụ, sau dòng `if (!(obj instanceof String s)) return;`, bạn dùng được `s` ở phần code phía dưới, vì đến được đó nghĩa là `obj` chắc chắn là String.

**Hỏi: `non-sealed` dùng khi nào?** Đáp: Khi một nhánh trong hệ phân cấp cần mở ra cho bên ngoài mở rộng, trong khi các nhánh khác vẫn đóng. Ví dụ `non-sealed interface CustomPayment extends PaymentResult` để các plugin tự thêm loại thanh toán. Đổi lại, switch phải có một nhánh chung cho `CustomPayment`, vì không thể liệt kê hết các class con của nó.

**Hỏi: Switch trên enum có được kiểm tra đủ trường hợp không?** Đáp: Có, nếu là switch **expression** (switch trả về giá trị) hoặc switch statement dùng pattern. Khi đó liệt kê đủ các hằng enum thì không cần `default`, thiếu một hằng thì lỗi compile. Còn switch statement kiểu cũ (`case A:` không dùng pattern) thì compiler không bắt buộc.

### 9.6. Trả lời mẫu

**Bản 30 giây.** *"Record, có từ Java 16, là class chở dữ liệu bất biến mà compiler viết hộ: field final, canonical constructor, accessor, equals, hashCode, toString. Record là final, nhưng chỉ bất biến nông, nên phải copy các component có thể sửa trong compact constructor, và record không làm JPA entity được. Sealed, có từ Java 17, giới hạn tập kiểu con bằng permits. Kết hợp với switch pattern matching và record pattern của Java 21, compiler kiểm tra switch đã xử lý đủ mọi trường hợp mà không cần default: thêm một kiểu mới thì thành lỗi compile, thay vì lỗi runtime."*

**Bản 2 phút.** *"Tôi sẽ mô hình kết quả thanh toán bằng một sealed interface PaymentResult permits Success, Failed, Pending. Mỗi trường hợp là một record chỉ chứa đúng dữ liệu của nó, nên không còn chuyện đọc txId của một giao dịch thất bại.*

*Phần xử lý dùng switch expression với record pattern và guard when. Vì tập kiểu con là đóng, compiler kiểm tra được switch đã đủ trường hợp chưa; tôi đã thử xóa nhánh Pending và nhận lỗi compile ngay. Cũng vì vậy tôi không viết default cho switch trên sealed type, vì default sẽ tắt mất kiểm tra này.*

*Record là một nominal tuple: field final, accessor không có get, equals và hashCode theo mọi component. Nó rất hợp làm DTO, projection, key của map hay event. Nhưng record chỉ bất biến nông, nên tôi dùng List.copyOf trong compact constructor. Record không làm entity được, vì Hibernate cần constructor rỗng, field sửa được cho dirty checking, và class không final để tạo proxy.*

*So với đa hình truyền thống, sealed cộng switch dễ thêm thao tác mới nhưng khó thêm kiểu mới; bù lại, chính compiler chỉ ra mọi chỗ cần sửa. Đó là sự đánh đổi của expression problem, và nó hợp với những domain đóng."*

▶ Chạy thử: [`modern/SealedPatternMatchingDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/SealedPatternMatchingDemo.java) — thêm một loại lệnh mới vào `permits` để thấy hai switch lỗi compile vì thiếu nhánh.
📖 Bản full: [Record](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-9-record), [Sealed](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-10-sealed-classinterface), [Pattern matching](../01-java-core/04-java8-den-21-features.md#phần-10-pattern-matching-instanceof-switch-record-pattern)

---

## 10. Interface vs abstract class, overloading vs overriding

**Interviewer muốn kiểm tra gì.** Câu *"Interface và abstract class khác nhau thế nào, khi interface đã có default method?"* là một câu hỏi thiết kế. Đi kèm thường là các câu về đa hình: overloading được chọn lúc nào, overriding được chọn lúc nào, static method có override được không, và *"vì sao nên ưu tiên composition hơn inheritance?"*. Ở mức senior, bạn cần giải thích được vì sao default method ra đời, quy tắc xử lý khi hai default method xung đột, và đưa ra một ví dụ cụ thể cho vấn đề "fragile base class".

### 10.1. Bài toán cụ thể

Hệ thống có nhiều cổng thanh toán: VNPay, Momo, thẻ quốc tế. Bạn có ba yêu cầu:

- **(a)** Một hợp đồng chung để service gọi tới, không cần biết đang dùng cổng nào.
- **(b)** Một luồng xử lý chung cho mọi cổng: kiểm tra request, ký request, gọi cổng, rồi ghi audit.
- **(c)** Một năm sau, thêm method `refund()` vào hợp đồng mà không làm vỡ các cổng do đội khác viết.

Bạn chọn interface, abstract class, hay cả hai? Và chọn thế nào để không tự đặt bẫy cho mình bằng kế thừa?

### 10.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** default method, Template Method, overloading chọn lúc compile / overriding chọn lúc runtime, static method chỉ bị che (hiding), composition hơn inheritance (fragile base class), bốn mức truy cập (package-private).

**Interface đã thay đổi thế nào qua các phiên bản?** Trước Java 8, interface chỉ có method abstract và hằng số. Java 8 thêm **default method** (method có thân sẵn, class implement không cần viết lại) và **static method**. Java 9 thêm **private method**, để các default method dùng chung code mà không lộ ra ngoài.

Default method ra đời vì một lý do rất cụ thể. Đội JDK muốn thêm `stream()`, `forEach`, `removeIf` vào `Collection` và `Iterable`. Nhưng nếu thêm dưới dạng method abstract, mọi class trên thế giới đang implement các interface đó sẽ lỗi compile ngay. Default method cho phép **tiến hóa interface** mà không phá code cũ. Đó cũng đúng là thứ yêu cầu (c) cần.

Dù vậy, khác biệt cốt lõi giữa interface và abstract class vẫn còn. Interface **không có instance state**: mọi field trong interface đều ngầm là `public static final`, tức hằng số. Interface cũng **không có constructor**. Và một class implement được nhiều interface nhưng chỉ `extends` được **một** class. Vì default method không có state riêng, nó chỉ làm việc được bằng cách gọi các method khác của interface.

**Bảng so sánh đầy đủ mà câu hỏi này chờ đợi.** Khi được hỏi "interface và abstract class khác nhau thế nào", hãy đi qua từng tiêu chí dưới đây (tính cho Java 9 trở lên):

| Tiêu chí | Interface | Abstract class |
|---|---|---|
| Một class dùng được bao nhiêu cái | Implement **nhiều** interface | Chỉ `extends` **một** class |
| Field | Chỉ hằng số (ngầm `public static final`) | Mọi loại field, kể cả instance field có state |
| Constructor | Không có | Có (gọi qua `super(...)` từ class con) |
| Method có thân | `default`, `static`, `private` | Mọi loại method |
| Method abstract | Ngầm `public abstract` | Phải ghi rõ `abstract`; được `public`, `protected` hoặc package-private, không được `private` |
| Mức truy cập của method | Mặc định `public` (riêng `private` từ Java 9) | Tùy ý: `public`, `protected`, package-private, `private` |
| Ý nghĩa thiết kế | "Có khả năng làm gì" (can-do) | "Là một loại gì" (is-a), chia sẻ code và state |
| Ví dụ trong JDK | `Comparable`, `Runnable`, `List` | `AbstractList`, `InputStream` |

Đọc bảng theo hàng đầu tiên và hàng thứ hai: đó là hai khác biệt mà default method **không** xóa được, và cũng là hai lý do chính để chọn bên này hay bên kia. Phần 10.3 bàn cách chọn.

Đoạn code dưới đây kết hợp cả hai, mỗi thứ đáp ứng một yêu cầu:

```java
public interface PaymentGateway {                       // hợp đồng (a)
    PaymentResult pay(PaymentRequest req);
    default PaymentResult refund(String txId) {         // thêm sau (c), không phá ai
        throw new UnsupportedOperationException("refund not supported by " + name());
    }
    String name();
}

public abstract class AbstractGateway implements PaymentGateway {   // khung chung (b)
    private final AuditLog audit;                                   // state chung: interface không có được
    protected AbstractGateway(AuditLog audit) { this.audit = audit; }

    @Override public final PaymentResult pay(PaymentRequest req) {  // Template Method: final để giữ khung
        validate(req);
        var result = doPay(sign(req));
        audit.record(name(), req, result);
        return result;
    }
    protected abstract PaymentResult doPay(SignedRequest req);      // class con điền bước riêng
    protected void validate(PaymentRequest req) { /* mặc định */ }
    protected abstract SignedRequest sign(PaymentRequest req);
}
```

Đọc theo từng yêu cầu. Interface `PaymentGateway` là hợp đồng (a): service chỉ biết tới nó. Method `refund` được thêm sau dưới dạng default method (c): các cổng cũ không phải sửa gì, và cổng nào chưa hỗ trợ thì ném lỗi rõ ràng. Abstract class `AbstractGateway` là khung chung (b). Nó giữ state `audit`, thứ interface không thể có. Method `pay` của nó là một **Template Method**: định nghĩa sẵn thứ tự các bước, đánh dấu `final` để class con không đổi được thứ tự đó, và chừa lại các bước `doPay`, `sign` cho class con tự điền.

**Overloading và overriding là gì, và mỗi cái có quy tắc nào?** Đây là hai dạng **đa hình** (polymorphism) của Java: overloading là đa hình lúc biên dịch (compile-time, còn gọi là static polymorphism), overriding là đa hình lúc chạy (runtime, hay dynamic polymorphism). Trước khi xem chúng được chọn ra sao, cần nói được định nghĩa và quy tắc của từng cái:

- **Overloading**: nhiều method **cùng tên trong cùng một class** (hoặc kế thừa từ cha), khác nhau ở danh sách tham số. Danh sách tham số được coi là khác nếu khác **số lượng**, khác **kiểu**, hoặc khác **thứ tự kiểu**. Chỉ khác **kiểu trả về**, khác tên tham số, hay khác checked exception thì **không** phải overload hợp lệ, mà là lỗi compile "already defined".
- **Overriding**: class con định nghĩa lại một method **đã có ở class cha hoặc interface**, cùng tên và cùng danh sách tham số, để thay hành vi. Bốn quy tắc hợp lệ (cùng signature, kiểu trả về giống hoặc là kiểu con, không hẹp mức truy cập, không ném checked exception rộng hơn) được liệt kê ở mục 10.5.

```java
class Pricer {
    BigDecimal price(Order o)                 { ... }   // bản gốc
    BigDecimal price(Order o, Discount d)     { ... }   // overload: khác số lượng tham số
    BigDecimal price(List<Order> batch)       { ... }   // overload: khác kiểu tham số
    // int price(Order o) { ... }                       // LỖI compile: chỉ khác kiểu trả về
}
class VipPricer extends Pricer {
    @Override BigDecimal price(Order o)       { ... }   // override: cùng signature, thay hành vi
}
```

**Hai khái niệm này nghe giống nhau nhưng được quyết định vào hai thời điểm hoàn toàn khác nhau.** Ví dụ sau cho thấy rõ:

```java
void print(Object o) { System.out.println("Object"); }
void print(String s) { System.out.println("String"); }
Object o = "hello";
print(o);          // in "Object": overload chọn LÚC COMPILE theo kiểu KHAI BÁO của đối số
```

Dù object thật là một `String`, kết quả vẫn in "Object". Lý do:

- **Overloading** (nhiều method cùng tên, khác tham số) được **compiler** chọn lúc biên dịch, dựa trên kiểu **khai báo** của đối số. Biến `o` khai báo là `Object`, nên compiler chọn `print(Object)` và ghi cứng lựa chọn đó vào bytecode. Lúc chạy, JVM không xét lại.
- **Overriding** (class con định nghĩa lại method của class cha) được chọn **lúc runtime**, dựa trên kiểu **thật** của object. Lúc gọi, JVM tra trong **bảng method ảo** (vtable: bảng mà mỗi class có, cho biết method nào thật sự được gọi) của class thật của object.

Trong Java, mọi instance method không phải `private`, `static` hay `final` đều mặc định là virtual (có thể override). C# thì ngược lại, phải ghi rõ `virtual`. Còn method `static` thì không override được, chỉ bị **che** (hiding): với `Parent p = new Child(); p.who()`, nếu `who` là static thì bản của `Parent` được gọi, vì static method được chọn theo kiểu khai báo, ngay lúc compile.

> 📎 **Để tra mã nguồn (không cần thuộc):** trong bytecode (xem bằng `javap -c`), lời gọi overload được ghi cứng kèm descriptor, ví dụ `invokevirtual print:(Ljava/lang/Object;)V`; instance method gọi qua `invokevirtual` (qua class) hoặc `invokeinterface` (qua interface, tra bảng itable); static method gọi qua `invokestatic`, không tra bảng nào.

**Khi hai interface cùng có một default method thì sao?** Đây là bài toán "kim cương" (diamond): một class implement hai interface, và cả hai đều có default method `hello()`. Java giải quyết theo ba quy tắc, áp dụng theo thứ tự:

| Quy tắc (theo thứ tự) | Ví dụ |
|---|---|
| 1. Method trong class hoặc superclass luôn thắng | `class C extends Base implements A`: `Base.hello()` thắng `A.hello()` |
| 2. Interface cụ thể hơn thắng | `interface B extends A`, cả hai có `hello()`: lấy của `B` |
| 3. Còn mơ hồ thì class **bắt buộc override** | `@Override public void hello() { A.super.hello(); }` để chọn một bản |

### 10.3. Vì sao thiết kế như vậy — trade-off

**Vậy chọn interface hay abstract class?** Interface thể hiện **"có khả năng làm gì"**, như `Comparable` hay `PaymentGateway`. Nó cho phép một class đóng nhiều vai, dễ mock trong test, và là thứ Spring dùng để tạo JDK dynamic proxy. Abstract class thể hiện **"là một loại gì"**, và cho phép chia sẻ cả **state lẫn code**; ví dụ điển hình là Template Method. Trong JDK và Spring, cách kết hợp phổ biến nhất là: interface làm hợp đồng, kèm một abstract class làm **skeletal implementation** (bộ khung cài đặt sẵn) tùy chọn. Ví dụ `List` đi kèm `AbstractList`. Người dùng có thể implement interface trực tiếp, hoặc kế thừa bộ khung nếu tiện.

**Vì sao nên ưu tiên composition hơn inheritance?** Đây là lời khuyên của Effective Java, Item 18. Ví dụ kinh điển cho thấy kế thừa nguy hiểm ra sao:

```java
class CountingSet<E> extends HashSet<E> {
    int addCount = 0;
    @Override public boolean add(E e) { addCount++; return super.add(e); }
    @Override public boolean addAll(Collection<? extends E> c) { addCount += c.size(); return super.addAll(c); }
}
var s = new CountingSet<String>();
s.addAll(List.of("a", "b", "c"));
s.addCount;   // 6, không phải 3
```

Kết quả là 6 chứ không phải 3. Lý do: `HashSet` thừa hưởng `addAll` từ `AbstractCollection`, và cài đặt đó bên trong gọi `add` cho từng phần tử. Mà `add` đã bị bạn override để tăng bộ đếm, nên mỗi phần tử được đếm hai lần: một lần trong `addAll` của bạn, một lần trong `add`.

Vấn đề gốc là class con đã phụ thuộc vào **chi tiết cài đặt nội bộ** của class cha: việc `addAll` có gọi `add` hay không. Chi tiết đó không nằm trong hợp đồng của `Set`, và có thể đổi ở phiên bản sau. Hiện tượng này có tên là **fragile base class** (class cha mong manh). Cách sửa là dùng composition: class của bạn **chứa** một `Set` bên trong và chuyển tiếp lời gọi tới nó (gọi là forwarding, hay mẫu Decorator). Khi đó bạn không còn phụ thuộc vào việc `addAll` của Set bên trong có gọi `add` hay không. Kế thừa chỉ hợp lý khi quan hệ thật sự là "is-a", và class cha được **thiết kế để kế thừa**: có tài liệu rõ ràng về việc method nào gọi method nào, như `AbstractGateway` ở trên với `pay` được khóa bằng `final`.

### 10.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: default method che giấu lỗi.** Giả sử default `refund()` được viết để trả về một kết quả giả, ví dụ `success`, thay vì ném lỗi. Cổng thanh toán nào quên override sẽ báo hoàn tiền "thành công" trong khi tiền không hề về tài khoản khách. Quy tắc là: default method chỉ nên chứa hành vi thật sự đúng với mọi cài đặt. Nếu không có hành vi nào như vậy, hãy ném `UnsupportedOperationException` rõ ràng, và viết test kiểm tra hành vi đó trên mọi cổng.

**Sự cố 2: overload kết hợp với null và boxing.** Với hai method `send(String)` và `send(Object)`, lời gọi `send(null)` chọn bản `String`, vì compiler chọn bản cụ thể nhất. Nhưng nếu ai đó thêm `send(Integer)`, thì `send(null)` bỗng thành lỗi compile *ambiguous*, vì `String` và `Integer` không bản nào cụ thể hơn bản nào. Bẫy `remove(int)` / `remove(Object)` trên `List<Integer>` ở mục 3.4 cũng cùng gốc rễ. Quy tắc: tránh overload các method có cùng số tham số với kiểu dễ nhầm lẫn; hãy đặt tên khác nhau, như `removeAt` hay `sendById`.

**Sự cố 3: Spring proxy và `final`.** Spring thực hiện `@Transactional` hay `@Cacheable` bằng cách tạo một **CGLIB proxy**, tức một class con sinh lúc runtime override các method của bạn để chèn logic vào. Method `final` (như `pay` ở trên) không override được, nên proxy không chặn được nó, và annotation đặt trên method đó bị bỏ qua âm thầm. Đây là chỗ một quyết định thiết kế OOP va chạm với AOP; chi tiết ở [04-spring-core.md](04-spring-core.md).

### 10.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Abstract class có constructor không, để làm gì?** Đáp: Có. Bạn không gọi trực tiếp nó bằng `new` được, nhưng constructor của class con gọi nó qua `super(...)` để khởi tạo state chung, như field `audit` ở trên. Một lưu ý quan trọng: đừng gọi method có thể bị override từ trong constructor của class cha. Lúc đó constructor của class con chưa chạy, nên các field của class con chưa được khởi tạo, và method override sẽ thấy chúng ở trạng thái null hoặc 0.

**Hỏi: Quy tắc để override hợp lệ là gì?** Đáp: Có bốn quy tắc. Method phải cùng tên và cùng danh sách tham số. Kiểu trả về phải giống hệt, hoặc là kiểu con (gọi là **covariant return**). Mức truy cập không được hẹp hơn: cha là `public` thì con không được là `protected`. Và không được ném checked exception mới hoặc rộng hơn bản của cha. Gắn `@Override` để compiler kiểm tra tất cả những điều này.

**Hỏi: Java có mấy mức truy cập, và "hẹp hơn" ở quy tắc trên nghĩa là gì?** Đáp: Có bốn mức, xếp từ rộng tới hẹp:

1. **`public`**: mọi nơi đều thấy.
2. **`protected`**: cùng package, cộng thêm class con ở package khác.
3. **Package-private** (không ghi từ khóa nào, còn gọi là "default access"): chỉ các class **cùng package** thấy.
4. **`private`**: chỉ bên trong chính class đó.

"Hẹp hơn" nghĩa là đi xuống trong danh sách này. Class con override một method `protected` thì được giữ `protected` hoặc nới lên `public`, nhưng không được hạ xuống package-private. Lý do: code đang gọi method qua kiểu cha phải luôn gọi được, bất kể object thật là class con nào.

> 💡 **Liên hệ .NET**: Java không có `internal` (giới hạn theo assembly); mức gần nhất là package-private, giới hạn theo **package**. Thêm một khác biệt dễ vấp: `protected` của Java rộng hơn của C#, vì nó cho cả class cùng package truy cập chứ không chỉ class con. Nếu không ghi gì, member trong C# mặc định là `private`, còn trong Java là package-private.

**Hỏi: Interface có field được không?** Đáp: Chỉ có hằng số, vì mọi field trong interface ngầm là `public static final`. Việc dùng một interface chỉ để chứa hằng số (gọi là "constant interface") là một anti-pattern; hãy dùng một class `final` với constructor private, hoặc dùng enum.

**Hỏi: Functional interface liên quan gì tới chủ đề này?** Đáp: Một interface có đúng một method abstract là **functional interface**, và bạn gán lambda cho nó được. Default method và static method không tính vào con số "một" đó. Vì vậy thêm default method vào một functional interface không phá vỡ nó, còn thêm method abstract thứ hai thì có. Annotation `@FunctionalInterface` giúp compiler giữ ràng buộc này.

**Hỏi: Khi nào bạn vẫn dùng kế thừa?** Đáp: Trong ba trường hợp. Khi framework đã thiết kế sẵn class để kế thừa, như `OncePerRequestFilter` hay `AbstractRoutingDataSource`. Khi có một Template Method thật sự với bộ khung cố định. Hoặc khi có một hệ phân cấp domain "is-a" ổn định. Ngoài những trường hợp đó, tôi ưu tiên interface kết hợp composition.

### 10.6. Trả lời mẫu

**Bản 30 giây.** *"Interface là một hợp đồng: không có instance state, không có constructor, và một class implement được nhiều interface. Abstract class thì chia sẻ được cả state lẫn code, có constructor, nhưng mỗi class chỉ kế thừa được một. Default method có từ Java 8 để tiến hóa API, như thêm stream vào Collection mà không phá code cũ. Tôi mặc định dùng interface, dùng abstract class cho Template Method, và ưu tiên composition hơn kế thừa. Overloading được chọn lúc compile theo kiểu khai báo, còn overriding được chọn lúc runtime theo kiểu thật của object."*

**Bản 2 phút.** *"Với một hệ thống nhiều cổng thanh toán, tôi để PaymentGateway là interface, làm hợp đồng cho service và để Spring tạo proxy. Đi kèm là AbstractGateway làm bộ khung theo Template Method: pay là final, chạy lần lượt validate, sign, doPay, audit; class con chỉ điền doPay và sign. State chung như audit log nằm ở abstract class, vì interface không có state.*

*Khi cần thêm refund, default method cho phép thêm mà không phá các cổng có sẵn. Nhưng default đó phải ném lỗi rõ ràng, không được giả vờ thành công. Nếu hai interface có default method trùng nhau, Java giải theo ba quy tắc: method của class thắng, interface cụ thể hơn thắng, còn lại thì class phải tự override và gọi X.super để chọn.*

*Về đa hình: overload được compiler chọn theo kiểu khai báo và ghi cứng vào bytecode, override được chọn lúc runtime qua vtable theo kiểu thật, còn static method thì chỉ bị che chứ không override.*

*Tôi tránh kế thừa những class không được thiết kế để kế thừa. Ví dụ CountingSet extends HashSet đếm ra 6 thay vì 3, vì addAll bên trong gọi lại add; composition chuyển tiếp lời gọi thì không gặp vấn đề đó. Một lưu ý khi dùng Spring: method final không bị CGLIB proxy chặn, nên Transactional đặt trên đó không có tác dụng."*

📖 Bản full: [Phần 1: 4 tính chất OOP](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-1-4-tính-chất-oop), [Phần 7 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-7-interface-vs-abstract-class)

---

## 11. Pass-by-value

**Interviewer muốn kiểm tra gì.** Câu *"Java là pass-by-value hay pass-by-reference?"* rất ngắn, nhưng nhiều người trả lời sai rằng "object được truyền theo tham chiếu". Người hỏi muốn nghe câu chính xác: *"Java luôn pass-by-value; với object, thứ được copy là giá trị của reference"*, kèm một bằng chứng thuyết phục.

### 11.1. Bài toán cụ thể

Một dev viết method giảm giá cho đơn hàng như sau, và ngạc nhiên vì nó không có tác dụng:

```java
void applyDiscount(Order order) {
    order = order.withPrice(order.price().multiply(new BigDecimal("0.9"))); // tạo Order mới
}
applyDiscount(myOrder);   // myOrder KHÔNG đổi giá
```

Dev nghĩ "object được truyền theo tham chiếu, nên trong method sửa được", vậy mà giá của `myOrder` không đổi. Ở một chỗ khác thì ngược lại: một method tưởng là "chỉ đọc" lại gọi `order.getLines().clear()`, và dữ liệu của người gọi bị hỏng theo. Hai bất ngờ trái chiều này đều đến từ cùng một chỗ: không rõ khi gọi method, thứ gì thật sự được copy.

### 11.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** pass-by-value, reference (biến object chỉ chứa reference), sửa nội dung object khác gán lại tham số, effectively final.

**Hai cách truyền tham số khác nhau thế nào?** Có hai mô hình:

- **Pass-by-value**: khi gọi method, giá trị của đối số được **copy** vào tham số. Tham số là một biến local hoàn toàn mới, nằm trong stack frame của method.
- **Pass-by-reference**: tham số là một tên khác (bí danh) của chính biến gốc. Gán lại tham số thì biến gốc đổi theo. C# có cơ chế này qua từ khóa `ref`.

Java chỉ có mô hình thứ nhất. Điều gây nhầm lẫn là một biến kiểu object trong Java không chứa object, mà chứa một **reference**: một giá trị cho biết object nằm ở đâu trên heap. Khi truyền biến đó vào method, thứ được copy chính là giá trị reference. Bản copy và bản gốc là hai biến riêng, nhưng cùng trỏ tới một object. Ví dụ sau làm rõ điều đó:

```java
static void mutate(StringBuilder sb)   { sb.append(" world"); }
static void reassign(StringBuilder sb) { sb = new StringBuilder("new"); }
var sb = new StringBuilder("hello");
reassign(sb); System.out.println(sb);   // hello
mutate(sb);   System.out.println(sb);   // hello world
```

Bảng dưới theo dõi hai biến `sb` (của người gọi và của method) cùng các object trên heap qua từng bước. Ký hiệu "→ @A" nghĩa là biến đang trỏ tới object ở địa chỉ A:

| Thời điểm | Biến `sb` của caller | Tham số `sb` trong method | Object trên heap |
|---|---|---|---|
| Trước khi gọi | → @A | | @A = "hello" |
| Vào `reassign` | → @A | → @A (bản copy) | @A = "hello" |
| `sb = new ...` | → @A | → @B | @A = "hello", @B = "new" |
| Ra khỏi `reassign` | → @A | (biến bị hủy) | @B thành rác |
| Vào `mutate`, `append` | → @A | → @A | @A = "hello world" (cả hai cùng thấy) |

Đọc bảng theo hai method. Trong `reassign`, dòng `sb = new ...` chỉ làm **tham số** trỏ sang object mới @B; biến của caller vẫn trỏ @A, nên caller không thấy gì. Trong `mutate`, `append` sửa chính object @A mà cả hai biến cùng trỏ tới, nên caller thấy thay đổi. Quay lại bài toán 11.1: `applyDiscount` gán `order` sang một `Order` mới, giống hệt `reassign`, nên `myOrder` của người gọi không đổi. Còn `order.getLines().clear()` thì giống `mutate`: sửa nội dung object dùng chung.

> 💡 Hình dung đời thường: reference giống một tờ giấy ghi địa chỉ nhà. Gọi method là photo tờ giấy đưa cho người khác. Người đó vào nhà sơn lại tường (`mutate`) thì bạn về nhà cũng thấy tường mới. Nhưng nếu người đó gạch địa chỉ trên bản photo và ghi địa chỉ khác (`reassign`), tờ giấy gốc của bạn vẫn y nguyên.

### 11.3. Vì sao thiết kế như vậy — trade-off

Chỉ có pass-by-value làm ngữ nghĩa đơn giản: một method không bao giờ thay được biến của người gọi, nên chỉ cần đọc code ở phía người gọi là biết biến đang trỏ tới đâu. Cái giá là không trả được nhiều giá trị qua tham số, như từ khóa `out` của C#. Cách làm của Java là trả về một `record`, ví dụ `record PriceResult(BigDecimal price, BigDecimal tax)`, hoặc trả về object mới thay vì sửa tham số. Còn nếu muốn ngăn method sửa **nội dung** object, cơ chế truyền tham số không giúp được gì; hãy dùng kiểu bất biến như record hay `List.copyOf`.

### 11.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố: vô tình sửa dữ liệu của người gọi.** Một method nhận `List<OrderLine>` rồi gọi `sort` hay `removeIf` trực tiếp trên list đó. Người gọi, hoặc một cache đang giữ cùng list, thấy dữ liệu bị đổi. Triệu chứng là dữ liệu trong cache "tự" thay đổi, hay thứ tự hiển thị nhảy lung tung giữa các request. Cách sửa gồm hai phía. Method không được sửa tham số: hãy làm việc trên một bản copy và trả về kết quả mới. Còn cache và API nên trả ra collection bất biến, để nếu ai đó cố sửa thì lỗi lộ ra ngay bằng `UnsupportedOperationException`.

### 11.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Làm sao chứng minh Java không pass-by-reference?** Đáp: Bằng cách chỉ ra rằng bạn không viết được một method `swap(a, b)` hoán đổi hai biến của người gọi. Bên trong method, hoán đổi hai tham số chỉ là hoán đổi hai bản copy của reference; hai biến của người gọi vẫn trỏ như cũ.

**Hỏi: Đánh dấu `final` cho tham số có ngăn được việc sửa object không?** Đáp: Không. `final` chỉ cấm gán lại biến tham số. Nội dung object vẫn sửa được thoải mái qua reference.

**Hỏi: Truyền `Integer` hay `String` vào method rồi "sửa" thì sao?** Đáp: Người gọi không thấy thay đổi. Nhưng lý do không phải vì chúng được truyền theo cách khác, mà vì chúng bất biến. Mọi phép "sửa" như `i++` hay `s += "x"` thật ra tạo một object mới rồi gán vào biến tham số, tức là trường hợp `reassign`. Không có method nào sửa được nội dung của chúng.

**Hỏi: Lambda capture biến local thì sao?** Đáp: Lambda cũng **copy giá trị** của biến vào object lambda. Vì vậy Java chỉ cho capture biến **effectively final**, tức biến không bao giờ bị gán lại sau khi khởi tạo. Nếu cho phép gán lại, bản copy trong lambda và biến gốc sẽ lệch nhau mà không ai biết.

### 11.6. Trả lời mẫu

**Bản 30 giây.** *"Java luôn pass-by-value. Với object, giá trị được copy là reference, nên method sửa được nội dung object và người gọi thấy thay đổi; nhưng nếu method gán tham số sang một object khác thì người gọi không bị ảnh hưởng. Bằng chứng là không viết được hàm swap. Khi cần trả về nhiều giá trị, tôi dùng record."*

**Bản 2 phút.** *"Khi gọi method, mỗi tham số là một biến local mới trong stack frame, nhận bản copy giá trị của đối số. Biến kiểu object chứa reference, nên bản copy là một reference khác nhưng cùng trỏ tới một object. Vì vậy append qua nó thì người gọi thấy, vì đó là cùng object; còn gán nó sang object mới thì chỉ biến trong method đổi, biến của người gọi vẫn trỏ object cũ. Đó là lý do không viết được swap, và final ở tham số chỉ cấm gán lại chứ không cấm sửa nội dung.*

*Thiết kế này giúp code phía người gọi dễ suy luận; cái giá là không có out như C#, nên khi cần nhiều giá trị tôi trả về một record. Trong thực tế, lỗi hay gặp không phải chuyện gán lại, mà là method sửa nội dung một list được truyền vào và làm hỏng cache của người gọi. Vì vậy tôi làm việc trên bản copy và trả ra collection bất biến."*

▶ Chạy thử: [`oop/PassByValueDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/oop/PassByValueDemo.java) — swap không chạy, đổi state thì caller thấy, gán lại tham số thì không.
📖 Bản full: [Phần 2 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-2-pass-by-value-trong-java)

---

## Các câu hỏi nhanh

**Q1. Integer cache là gì? Vì sao `Integer a = 128, b = 128; a == b` lại là false?** Khi bạn gán một số `int` vào biến `Integer`, compiler tự chèn lời gọi `Integer.valueOf(x)`; chiều ngược lại nó chèn `intValue()`. Việc tự đóng gói và mở gói này gọi là autoboxing và unboxing. Điểm mấu chốt nằm ở `Integer.valueOf`: với các giá trị từ **-128 đến 127**, nó trả về object dựng sẵn trong một bộ đệm; ngoài khoảng đó, nó tạo object mới mỗi lần. Vì vậy `127 == 127` là true (cùng một object trong bộ đệm), còn `128 == 128` là false (hai object khác nhau), dù `equals` vẫn trả true. Giới hạn trên của bộ đệm chỉnh được bằng `-XX:AutoBoxCacheMax=2000`, nên kết quả của `==` thậm chí có thể khác nhau giữa các môi trường. Một bẫy cùng họ: `Long l = 127L; l.equals(127)` là false, vì `127` bị đóng gói thành `Integer` chứ không phải `Long`, và `Long.equals` trả false với mọi thứ không phải `Long`. Quy tắc: so sánh wrapper bằng `equals`, hoặc `Objects.equals` nếu có thể null.

**Q2. Unboxing gây NullPointerException ở những chỗ nào?** Ở bất kỳ chỗ nào một wrapper đang là `null` bị chuyển về kiểu nguyên thủy. Ba chỗ hay gặp:

- `int qty = map.get("missing");`: `get` trả null, rồi compiler gọi `intValue()` trên null.
- `if (order.getQuantity() > 0)` khi getter trả về `Integer` và giá trị đang là null.
- Toán tử ba ngôi `Integer r = flag ? cachedValue : 0;`. Chỗ này khó thấy nhất. Vì một nhánh là `int`, kiểu của cả biểu thức được tính là `int`, nên `cachedValue` bị mở gói. Nếu nó null thì NPE, dù cuối cùng bạn gán vào một biến `Integer`.

Ngoài chuyện NPE, boxing còn tốn hiệu năng: một biến cộng dồn kiểu `Long sum` trong vòng lặp tạo object mới ở mỗi vòng. Hãy dùng `long`, và trong stream thì dùng `mapToLong`.

**Q3. `Collections.unmodifiableList` khác `List.of`/`List.copyOf` thế nào?** `unmodifiableList(src)` chỉ là một **view** (cửa sổ nhìn vào) chỉ đọc. Ghi qua view ném `UnsupportedOperationException`, nhưng `src` bên dưới vẫn sửa được, và view thấy những thay đổi đó. `List.of` (Java 9) và `List.copyOf` (Java 10) thì tạo list **bất biến thật**, độc lập với nguồn. (`copyOf` trả luôn chính đầu vào nếu đầu vào đã là list bất biến.) Chúng cũng **không chấp nhận null**, đến mức `contains(null)` cũng ném NPE. Tương tự, `Set.of("a", "a")` ném `IllegalArgumentException` vì phần tử trùng. Khi một class trả collection nội bộ ra ngoài, hãy dùng `List.copyOf` để bất biến thật, và trả collection rỗng chứ không bao giờ trả `null`.

**Q4. Lambda capture biến thế nào, `this` trong lambda là gì, lambda có tạo class không?** Lambda chỉ capture được biến local **effectively final** (không bị gán lại), vì nó copy giá trị của biến vào object lambda, và lambda có thể chạy sau đó, ở một thread khác. Nếu cho phép gán lại, bản copy và biến gốc sẽ lệch nhau. C# thì capture chính biến chứ không copy, nên `count++` trong lambda hợp lệ; trong Java đó là lỗi compile, và muốn đếm thì dùng `AtomicInteger` hoặc stream.

Về `this`: trong lambda, `this` là object bao bên ngoài. Trong anonymous class thì khác, `this` là chính object anonymous đó.

Về class: javac không sinh file `.class` riêng cho lambda. Thân lambda trở thành một method private trong class chứa nó, và chỗ tạo lambda là một lệnh `invokedynamic`. Lần đầu lệnh đó chạy, JDK sinh ra một class ẩn trong bộ nhớ. Lambda nào không capture gì thì chỉ có một instance duy nhất, được dùng lại mãi.

> 📎 **Để tra mã nguồn (không cần thuộc):** "nhà máy" sinh class ẩn cho lambda là `java.lang.invoke.LambdaMetafactory.metafactory`; method private chứa thân lambda có tên dạng `lambda$main$0` (thấy được trong stack trace).

**Q5. Bốn loại method reference là gì, và bound reference có bẫy gì?** Bốn loại gồm:

- **Static**: `Integer::parseInt`.
- **Bound**, gắn với một object đã xác định: `System.out::println`, `order::total`.
- **Unbound**, trong đó tham số đầu tiên chính là object nhận lời gọi: `String::toUpperCase` tương đương `s -> s.toUpperCase()`.
- **Constructor**: `ArrayList::new`.

Bẫy nằm ở loại bound: object được **tính ngay lúc tạo** method reference. `Supplier<String> s = user::getName;` với `user == null` ném NPE ngay ở dòng đó, trong khi lambda `() -> user.getName()` chỉ ném NPE khi được gọi. Tương tự, `System.out::println` giữ lại `PrintStream` của thời điểm tạo; gọi `System.setOut` sau đó không ảnh hưởng tới nó.

**Q6. Viết Comparator bằng phép trừ thì sai ở đâu?** `(a, b) -> a.getPrice() - b.getPrice()` với giá kiểu `int` có thể bị **tràn số**. Ví dụ `Integer.MIN_VALUE - 1` tràn thành một số dương rất lớn, nên thứ tự bị đảo. Hậu quả là kết quả sort sai, và thuật toán sort của Java (TimSort) có thể ném `IllegalArgumentException: Comparison method violates its general contract!` khi phát hiện các phép so sánh mâu thuẫn nhau. Hãy dùng `Integer.compare(a, b)` hoặc `Comparator.comparingInt(Order::getPrice).thenComparing(Order::getId)`. Một bẫy đi kèm: `comparing(o -> o.getPrice()).reversed()` báo lỗi compile, vì khi có `.reversed()` phía sau, compiler không suy ra được kiểu của `o` và coi nó là `Object`. Cách sửa là ghi rõ kiểu tham số của lambda, hoặc dùng method reference.

**Q7. Làm một LRU cache trong vài dòng thế nào?** LRU (least recently used) là cache bỏ đi phần tử lâu nhất chưa được dùng. `LinkedHashMap` làm được việc này gần như sẵn: nó là một HashMap có thêm danh sách liên kết đôi nối qua mọi entry. Khi tạo với `accessOrder = true`, mỗi lần `get` hay `put` sẽ chuyển entry đó về cuối danh sách. (HashMap chừa sẵn hai "móc" sau khi truy cập và sau khi chèn, gọi ở cuối method thêm phần tử ở mục 1.2; LinkedHashMap dùng chính hai móc đó.) Phần còn lại là override `removeEldestEntry` để xóa phần tử đầu danh sách khi vượt giới hạn: `new LinkedHashMap<>(16, 0.75f, true) { protected boolean removeEldestEntry(Map.Entry<K,V> e) { return size() > max; } }`. Lưu ý nó không thread-safe; với `accessOrder = true`, kể cả `get` cũng sửa cấu trúc danh sách. Trên production nên dùng thư viện Caffeine.

**Q8. Khi nào dùng TreeMap?** Khi bạn cần tra cứu theo **khoảng**, hoặc tìm giá trị lân cận. TreeMap là một cây đỏ đen sắp xếp theo key, mọi thao tác đều O(log n). Nó implement `NavigableMap` với các method như `floorKey` (key lớn nhất không vượt quá x), `ceilingEntry`, `headMap`, `subMap`. Ví dụ biểu phí theo bậc giá trị giao dịch: `fees.floorEntry(amount)` trả ngay bậc phí áp dụng cho số tiền đó. Một lưu ý quan trọng: TreeMap dùng `compareTo` hoặc Comparator để xác định hai key có trùng không, chứ không dùng `equals`. Vì vậy một comparator "không nhất quán với equals", ví dụ chỉ so `price`, sẽ khiến hai lệnh khác nhau nhưng cùng giá bị coi là trùng, và một lệnh bị mất.

**Q9. Static nested class và inner class khác gì, vì sao inner class gây rò bộ nhớ?** Inner class (class lồng không có `static`) giữ một tham chiếu ẩn tới object bao ngoài. Static nested class thì không. Nếu object của inner class sống lâu, ví dụ được đưa vào cache, đăng ký làm listener, hay gửi vào thread pool, nó giữ luôn cả object bao ngoài sống theo, kể cả khi bạn tưởng đã bỏ object đó. Anonymous class cũng giữ `this` bao ngoài như vậy; lambda thì chỉ giữ khi thật sự dùng tới `this` hoặc field của object bao ngoài. Quy tắc: class lồng nào không cần truy cập object bao ngoài thì khai báo `static`.

> 📎 **Để tra mã nguồn (không cần thuộc):** trong bytecode và trong heap dump, tham chiếu ẩn tới object bao ngoài là field `this$0`; hai móc của LinkedHashMap ở Q7 là `afterNodeAccess` / `afterNodeInsertion`.

**Q10. Thiết kế một class bất biến cần những gì?** Effective Java (Item 17) đưa ra năm quy tắc:

1. Không có setter.
2. Class là `final` (hoặc constructor private kèm factory method), để không ai viết được class con có thể sửa.
3. Mọi field là `private final`.
4. **Copy phòng thủ** (defensive copy) các thành phần có thể sửa, cả lúc nhận vào ở constructor lẫn lúc trả ra ở getter.
5. Không để `this` lọt ra ngoài trong lúc constructor đang chạy.

Đổi lại, bạn được thread-safe mà không cần khóa, dùng làm key HashMap an toàn, và chia sẻ thoải mái. Ngày nay phần lớn trường hợp viết bằng `record` cộng `List.copyOf` trong compact constructor là đủ. Một lưu ý về thứ tự: hãy copy **trước** rồi mới kiểm tra hợp lệ trên bản copy. Nếu kiểm tra trước rồi mới copy, một thread khác có thể sửa đầu vào đúng vào khoảng giữa hai bước đó (lỗi kiểu TOCTOU đã nói ở mục 2.3).

**Q11. Virtual thread (Java 21) là gì, nói ngắn gọn?** Platform thread, loại thread truyền thống, ánh xạ 1-1 với thread của hệ điều hành: mỗi thread có stack cỡ 1 MB và tạo ra khá tốn kém. Vì vậy một server chỉ chạy được vài nghìn thread, trong khi phần lớn thời gian của một request là ngồi chờ DB hay HTTP. Virtual thread thì do JVM quản lý: rất nhiều virtual thread chạy luân phiên trên một số ít **carrier thread** (platform thread thật). Khi một virtual thread gặp I/O chặn, JVM cất stack của nó lên heap (gọi là unmount) để carrier thread rảnh tay làm việc khác. Có ba điều nên nói thêm:

- Virtual thread không làm code tốn CPU chạy nhanh hơn; nó chỉ giúp khi phải chờ I/O nhiều.
- Không gom virtual thread vào pool; mỗi task tạo một cái mới. Muốn giới hạn tải lên tài nguyên phía sau (như DB), dùng `Semaphore`.
- Ở Java 21, nếu chặn I/O bên trong khối `synchronized`, virtual thread bị **pinning** (ghim chặt vào carrier, không unmount được). Java 24 (JEP 491) đã khắc phục.

Spring Boot 3.2 trở lên bật virtual thread bằng `spring.threads.virtual.enabled=true`. Chi tiết ở [03-concurrency.md](03-concurrency.md).

**Q12. Enum trong Java có gì đặc biệt?** Enum trong Java là một class đầy đủ: có field, constructor (ngầm là private), method, có thể implement interface, và mỗi hằng có thể override method riêng (một cách viết strategy rất gọn). JVM đảm bảo mỗi hằng chỉ có đúng một instance, kể cả qua serialization, và reflection cũng không tạo thêm được. Vì vậy so sánh enum bằng `==` là đúng và còn an toàn với null; và enum một phần tử là cách viết singleton mà Effective Java khuyên dùng. `EnumMap` và `EnumSet` lưu dữ liệu bằng mảng hoặc dãy bit đánh theo số thứ tự `ordinal()` của hằng, nên nhanh và gọn hơn HashMap nhiều. Với JPA, luôn dùng `@Enumerated(EnumType.STRING)`. Mặc định là `ORDINAL`, lưu số thứ tự của hằng vào DB, nên chỉ cần chèn một hằng mới vào giữa là toàn bộ dữ liệu cũ đổi nghĩa.

**Q13. `final`, `finally`, `finalize` khác gì nhau?** Ba thứ này chỉ giống nhau ở tên:

- **`final`** là từ khóa: biến không gán lại được, method không override được, class không kế thừa được. Field `final` còn có thêm một đảm bảo của Java Memory Model: sau khi constructor chạy xong, thread khác chắc chắn thấy giá trị đã khởi tạo của field đó, miễn là `this` không bị lọt ra ngoài sớm.
- **`finally`** là khối luôn chạy sau try (mục 6).
- **`finalize()`** là method mà GC gọi trước khi thu hồi object. Nó không đảm bảo thời điểm chạy, có thể làm object "sống lại", và làm chậm GC. Nó bị deprecated từ Java 9 và được đánh dấu để xóa ở Java 18 (JEP 421). Để dọn tài nguyên, hãy dùng try-with-resources hoặc `java.lang.ref.Cleaner`.

**Q14. OOP có 4 tính chất nào? Cho ví dụ trong Java.** Câu này hay được hỏi để mở đầu buổi phỏng vấn. Liệt kê đủ bốn tên thì ai cũng làm được, nên interviewer muốn nghe bạn chỉ ra mỗi tính chất được Java hiện thực bằng cơ chế nào. Bốn tính chất đó là:

1. **Đóng gói (Encapsulation):** giấu trạng thái bên trong object và chỉ cho bên ngoài thay đổi nó qua method có kiểm tra. Trong Java, việc này làm bằng field `private` cộng với method `public`. Mục đích không phải là "có getter/setter", mà là giữ cho object luôn hợp lệ (invariant).
2. **Kế thừa (Inheritance):** class con dùng lại và mở rộng class cha bằng `extends`. Java chỉ cho kế thừa **một** class nhưng được implement **nhiều** interface. Khi kế thừa chỉ để dùng lại code thì nên thay bằng composition (Effective Java Item 18).
3. **Đa hình (Polymorphism):** cùng một lời gọi, hành vi khác nhau tùy object thật. Có hai dạng. Đa hình lúc compile là overloading: compiler chọn method theo kiểu khai báo của tham số. Đa hình lúc chạy là overriding: JVM chọn method theo kiểu thật của object (mục 10).
4. **Trừu tượng (Abstraction):** chỉ để lộ "làm được gì", giấu "làm thế nào". Trong Java, việc này làm bằng `interface` hoặc `abstract class`. Code gọi chỉ phụ thuộc vào hợp đồng đó.

Một ví dụ nhỏ có đủ cả bốn tính chất:

```java
public interface PaymentGateway {                    // (4) trừu tượng: chỉ có hợp đồng
    void charge(BigDecimal amount);
}

public abstract class BaseGateway implements PaymentGateway {
    private BigDecimal totalCharged = BigDecimal.ZERO;   // (1) đóng gói: không ai sửa trực tiếp được

    @Override
    public final void charge(BigDecimal amount) {
        if (amount.signum() <= 0) throw new IllegalArgumentException("amount phải > 0");  // giữ invariant
        doCharge(amount);
        totalCharged = totalCharged.add(amount);
    }
    protected abstract void doCharge(BigDecimal amount);
}

public class VnpayGateway extends BaseGateway {        // (2) kế thừa
    @Override protected void doCharge(BigDecimal amount) { /* gọi API VNPay */ }
}

PaymentGateway g = new VnpayGateway();
g.charge(new BigDecimal("100"));                     // (3) đa hình: JVM chạy doCharge của VnpayGateway
```

Đọc ví dụ theo từng tính chất:

- Code gọi chỉ biết `PaymentGateway`, nên đổi sang MoMo không phải sửa dòng gọi nào. Đó là trừu tượng.
- `totalCharged` là `private`, và chỉ tăng được qua `charge`, nơi đã chặn số tiền âm. Đó là đóng gói.
- `VnpayGateway` dùng lại toàn bộ phần kiểm tra và cộng dồn của `BaseGateway`. Đó là kế thừa.
- Dòng cuối khai báo kiểu `PaymentGateway` nhưng JVM gọi đúng `doCharge` của VNPay. Đó là đa hình lúc chạy.

> 💡 **Liên hệ .NET**: bốn tính chất giống hệt C#. Khác biệt chính là ở đa hình. Method Java mặc định là virtual (muốn cấm override thì ghi `final`). C# thì ngược lại: method mặc định không virtual, phải ghi `virtual` và `override` mới override được.

---

## Tự kiểm tra

Đọc từng câu, tự trả lời thành tiếng trong 1–2 phút, rồi mở link để đối chiếu.

1. Đi qua từng bước khi `put("Aa", 1)` rồi `put("BB", 2)` vào HashMap mới: hash, index, so sánh, kết quả. → [1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
2. Vì sao capacity của HashMap là lũy thừa 2, và resize chia lại node thế nào? → [1.3](#13-vì-sao-thiết-kế-như-vậy--trade-off)
3. Treeify xảy ra chính xác khi nào, và vì sao key nên Comparable? → [1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
4. Key mutable làm entry "biến mất" ra sao, và cách phát hiện trên production? → [1.4](#14-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
5. ConcurrentHashMap Java 8 khóa thế nào, vì sao cấm null? → [1.5](#15-chuỗi-follow-up-interviewer-hay-hỏi-tiếp)
6. `new String("abc")` tạo mấy object; giải thích bằng bytecode. → [2.2](#22-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
7. Vì sao String immutable, và cái giá của thiết kế đó? → [2.3](#23-vì-sao-thiết-kế-như-vậy--trade-off)
8. Vì sao ArrayList thường nhanh hơn LinkedList cả khi chèn giữa? Nêu số liệu. → [3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
9. Vì sao xóa phần tử kế cuối trong for-each không ném CME? → [4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
10. Vì sao `removeIf` nhanh hơn `Iterator.remove` với ArrayList? → [4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
11. Type erasure làm gì với `String s = list.get(0)`, và bridge method là gì? → [5.2](#52-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
12. Erasure xóa kiểu thì `TypeReference` và Spring đọc kiểu generic bằng cách nào? → [5.5](#55-chuỗi-follow-up-interviewer-hay-hỏi-tiếp)
13. Đọc signature `<T extends Comparable<? super T>> void sort(List<T>)`. → [5.2](#52-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
14. Vì sao `@Transactional` không rollback với checked exception, và cách sửa? → [6.3](#63-vì-sao-thiết-kế-như-vậy--trade-off)
15. Ba bẫy của `finally`, giải thích bằng cách compiler dịch finally. → [6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
16. try-with-resources được dịch thành gì, suppressed exception ở đâu ra? → [6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
17. Stream chạy bên trong thế nào: stage, chuỗi bộ nhận nối từ cuối lên đầu, short-circuit; `sorted` ảnh hưởng gì? → [7.2](#72-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
18. Vì sao không làm blocking I/O trong parallel stream? → [7.4](#74-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
19. `orElse` và `orElseGet` khác nhau ở đâu, giải thích bằng quy tắc tính đối số. → [8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
20. Thiết kế `PaymentResult` bằng sealed + record + switch; vì sao không viết `default`? Vì sao record không làm entity? → [9](#9-record-sealed-và-pattern-matching)
