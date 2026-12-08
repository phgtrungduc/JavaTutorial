# 02. Collections Framework

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Hierarchy tổng quan](#phần-1-hierarchy-tổng-quan)
- [Phần 2: List — ArrayList vs LinkedList](#phần-2-list--arraylist-vs-linkedlist)
- [Phần 3: HashMap internals](#phần-3-hashmap-internals)
- [Phần 4: LinkedHashMap và LRU cache](#phần-4-linkedhashmap-và-lru-cache)
- [Phần 5: TreeMap, NavigableMap](#phần-5-treemap-navigablemap)
- [Phần 6: Set — HashSet, LinkedHashSet, TreeSet](#phần-6-set--hashset-linkedhashset-treeset)
- [Phần 7: Comparable vs Comparator](#phần-7-comparable-vs-comparator)
- [Phần 8: Queue, Deque, PriorityQueue, ArrayDeque](#phần-8-queue-deque-priorityqueue-arraydeque)
- [Phần 9: Iterator fail-fast vs fail-safe, ConcurrentModificationException](#phần-9-iterator-fail-fast-vs-fail-safe-concurrentmodificationexception)
- [Phần 10: Immutable/unmodifiable collections](#phần-10-immutableunmodifiable-collections)
- [Phần 11: Map chuyên dụng — IdentityHashMap, WeakHashMap, EnumMap](#phần-11-map-chuyên-dụng--identityhashmap-weakhashmap-enummap)
- [Phần 12: Concurrent collections (tổng quan)](#phần-12-concurrent-collections-tổng-quan)
- [Phần 13: Big-O tổng hợp và chọn collection](#phần-13-big-o-tổng-hợp-và-chọn-collection)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Vẽ được cây kế thừa `Iterable → Collection → List/Set/Queue`, và giải thích được vì sao `Map` nằm tách riêng.
- [ ] Giải thích được ArrayList là mảng động tăng khoảng 1,5 lần, vì sao `add` cuối là amortized O(1), và vì sao `remove(0)` tốn O(n).
- [ ] Giải thích được LinkedList là danh sách liên kết đôi, và vì sao trong thực tế nó gần như luôn chậm hơn ArrayList.
- [ ] Mô tả được hàm `hash()` của HashMap (XOR với 16 bit cao), công thức index `(n-1) & hash`, và vì sao capacity luôn là lũy thừa của 2.
- [ ] Giải thích được load factor 0.75, threshold, và quá trình resize (gấp đôi, chia bucket thành hai nhóm lo/hi).
- [ ] Nói được cơ chế treeify từ Java 8 với các ngưỡng `TREEIFY_THRESHOLD = 8`, `MIN_TREEIFY_CAPACITY = 64`, `UNTREEIFY_THRESHOLD = 6`, và mục đích chống tấn công hash collision.
- [ ] Biết HashMap cho phép một null key, còn Hashtable và ConcurrentHashMap thì không, và giải thích được lý do.
- [ ] Giải thích được vì sao HashMap không thread-safe (mất dữ liệu; vòng lặp vô hạn khi resize ở Java 7).
- [ ] Phân biệt được LinkedHashMap ở chế độ insertion-order và access-order, và dùng `removeEldestEntry` để làm LRU cache.
- [ ] Biết TreeMap là cây đỏ đen với thao tác O(log n), và dùng được các method của `NavigableMap` (`floorKey`, `ceilingKey`, `subMap`...).
- [ ] Biết HashSet thực chất là một HashMap bên trong.
- [ ] Phân biệt được Comparable với Comparator, viết được chuỗi `Comparator.comparing().thenComparing().reversed()`, và hiểu vì sao Comparator cần nhất quán với equals.
- [ ] Phân biệt được iterator fail-fast (dựa trên `modCount`) với iterator snapshot/weakly consistent, và biết các cách xóa phần tử an toàn khi duyệt.
- [ ] Phân biệt được `List.of`, `Collections.unmodifiableList`, `List.copyOf` và `Arrays.asList`.
- [ ] Biết PriorityQueue là binary heap, và ArrayDeque là lựa chọn thay cho Stack và LinkedList.
- [ ] Biết khi nào dùng IdentityHashMap, WeakHashMap, EnumMap.
- [ ] Biết Sequenced Collections của Java 21: `getFirst`, `getLast`, `reversed`.
- [ ] Nhớ được bảng Big-O của các thao tác chính và chọn đúng collection cho từng bài toán.

---

## Phần 1: Hierarchy tổng quan

### 1.1 Bức tranh tổng thể

Collections Framework là bộ interface và class trong package `java.util` để lưu và thao tác với nhóm object. Trước khi đi vào từng class, bạn cần nắm "bản đồ" để biết mỗi class thuộc nhóm nào:

```
                         Iterable<E>
                             │
                       Collection<E>
          ┌──────────────────┼────────────────────┐
        List<E>            Set<E>               Queue<E>
          │                  │                     │
  SequencedCollection (Java 21: List, Deque, LinkedHashSet, SortedSet...)
          │                  │                     │
   ArrayList            HashSet               PriorityQueue
   LinkedList ───────┐  LinkedHashSet          Deque<E>
   Vector (legacy)   │  SortedSet               ├─ ArrayDeque
    └─ Stack (legacy)│   └─ NavigableSet         └─ LinkedList
   CopyOnWriteArrayList  └─ TreeSet
                     └── (LinkedList implement cả List và Deque)

                            Map<K,V>   (KHÔNG kế thừa Collection)
          ┌──────────────────┼──────────────────────┐
       HashMap          SortedMap               Hashtable (legacy)
        └─ LinkedHashMap  └─ NavigableMap         ConcurrentMap
       IdentityHashMap        └─ TreeMap            └─ ConcurrentHashMap
       WeakHashMap                                  ConcurrentNavigableMap
       EnumMap                                        └─ ConcurrentSkipListMap
```

Đọc sơ đồ từ trên xuống:
1. **`Iterable<E>`** ở gốc: bất cứ thứ gì duyệt được bằng vòng `for-each` đều implement interface này. Nó chỉ có một method chính là `iterator()`.
2. **`Collection<E>`**: một nhóm phần tử, có các thao tác chung `add`, `remove`, `contains`, `size`.
3. Từ `Collection` chia ra ba nhánh theo **ý nghĩa**:
   - **`List`**: dãy có thứ tự, truy cập theo chỉ số, cho phép trùng.
   - **`Set`**: tập hợp không có phần tử trùng.
   - **`Queue`**: hàng đợi, lấy phần tử ra theo một quy tắc (FIFO, hoặc theo độ ưu tiên). **`Deque`** (đọc là "deck", double-ended queue) là hàng đợi thêm/lấy được ở cả hai đầu.
4. **`Map<K,V>`** nằm riêng, không kế thừa `Collection`.

#### Vì sao `Map` không kế thừa `Collection`?

Map là tập các **cặp** key-value. Một method như `add(E e)` của `Collection` không có nghĩa rõ ràng với Map: thêm cái gì, key hay value hay cả cặp? Vì vậy Map có API riêng (`put`, `get`). Thay vào đó, Map cung cấp ba **collection view** (góc nhìn dạng collection):
- `keySet()`: tập các key.
- `values()`: các value.
- `entrySet()`: tập các cặp `Map.Entry<K,V>`.

**View** nghĩa là *không phải bản copy*, mà là một "cửa sổ" nhìn thẳng vào map. Xóa một phần tử trên view thì map cũng bị xóa theo:

```java
Map<String, Integer> stock = new HashMap<>(Map.of("A", 0, "B", 5));
stock.values().removeIf(qty -> qty == 0); // xóa trên view values()
System.out.println(stock);                // {B=5}: entry A bị xóa khỏi map gốc
```

#### Hai class tiện ích

- **`Collections`** (có chữ "s"): các static method thao tác trên collection như `sort`, `unmodifiableList`, `synchronizedMap`, `emptyList`.
- **`Arrays`**: các static method cho mảng như `asList`, `sort`, `binarySearch`, `stream`.

### 1.2 Sequenced Collections (Java 21, JEP 431)

**Bài toán:** trước Java 21, mỗi loại collection có thứ tự lại có cách riêng để lấy phần tử đầu/cuối. Lấy phần tử cuối của `List` phải viết `list.get(list.size() - 1)`; với `Deque` thì là `getLast()`; với `LinkedHashSet` thì **không có cách nào** ngoài duyệt hết; với `SortedSet` là `last()`. Không có interface chung nào cho khái niệm "collection có thứ tự gặp".

**Giải pháp:** Java 21 thêm ba interface **`SequencedCollection`**, **`SequencedSet`**, **`SequencedMap`**, dành cho collection có thứ tự xác định. Chúng cung cấp bộ method thống nhất: `addFirst`, `addLast`, `getFirst`, `getLast`, `removeFirst`, `removeLast` và `reversed()`. Với map có thêm `firstEntry`, `lastEntry`, `pollFirstEntry`, `putFirst`, `sequencedKeySet()`...

```java
List<Integer> list = new ArrayList<>(List.of(1, 2, 3));
list.getFirst();      // 1 (Java 21)
list.getLast();       // 3
list.reversed();      // một VIEW đảo ngược [3, 2, 1], không copy

var lhm = new LinkedHashMap<String, Integer>();
lhm.put("a", 1); lhm.put("b", 2);
lhm.lastEntry();      // b=2 (Java 21)
```

> 💡 **Liên hệ .NET**: `Iterable`/`Iterator` của Java tương ứng `IEnumerable<T>`/`IEnumerator<T>`; `Collection` tương ứng `ICollection<T>`; `List` (interface) tương ứng `IList<T>`. Chú ý: **`List` trong Java là interface**, class cụ thể là `ArrayList`, tương đương `List<T>` của .NET. Đừng nhầm với `ArrayList` non-generic cũ của .NET.

**Khi phỏng vấn, trả lời gọn như sau:** *"Collection Framework có gốc là `Iterable`, rồi `Collection` chia ba nhánh `List`, `Set`, `Queue`/`Deque`. `Map` đứng riêng vì nó là tập cặp key-value, `add(E)` không có nghĩa rõ, nhưng nó cung cấp ba view `keySet`, `values`, `entrySet` phản ánh trực tiếp map. Java 21 thêm Sequenced Collections để có API thống nhất `getFirst`, `getLast`, `reversed` cho mọi collection có thứ tự."*

---

## Phần 2: List — ArrayList vs LinkedList

### 2.1 ArrayList bên trong hoạt động thế nào

#### Ý tưởng: mảng tự giãn

Mảng Java (`Object[]`) có kích thước cố định. **ArrayList** là *một mảng được bọc lại để tự động "giãn" khi đầy*. Bên trong nó chỉ có hai thứ quan trọng: mảng `Object[] elementData` và biến `int size` cho biết bao nhiêu ô đang thực sự được dùng. **Capacity** là độ dài của mảng bên trong (sức chứa), còn **size** là số phần tử thật; capacity luôn ≥ size.

#### Cơ chế từng bước

1. `new ArrayList<>()` **chưa cấp mảng thật**. Nó dùng một mảng rỗng dùng chung (`DEFAULTCAPACITY_EMPTY_ELEMENTDATA`). Đây là **lazy allocation** (cấp phát lười), có từ Java 7u40/8, giúp tiết kiệm bộ nhớ cho các list được tạo ra nhưng không bao giờ dùng.
2. Lần `add` đầu tiên mới cấp mảng **10** phần tử.
3. Mỗi `add(e)` ghi vào ô `elementData[size]` rồi tăng `size`. Nếu còn chỗ, thao tác này là O(1).
4. Khi mảng đầy, ArrayList tạo mảng mới lớn hơn **khoảng 1,5 lần** (`newCapacity = old + (old >> 1)`, tức cộng thêm một nửa), rồi copy toàn bộ sang bằng `Arrays.copyOf` (bên dưới dùng `System.arraycopy`, copy khối bộ nhớ rất nhanh).
5. ArrayList **không tự co lại** khi bạn xóa phần tử. Muốn giải phóng chỗ thừa thì gọi `trimToSize()`.

#### Vì sao `add` cuối là "amortized O(1)"?

Lần `add` gây resize thì tốn O(n) để copy. Nhưng vì mỗi lần resize mảng lớn thêm 50%, các lần resize ngày càng thưa. Tính trung bình trên rất nhiều lần `add`, tổng chi phí copy chỉ tỉ lệ với n, nên **chi phí trung bình mỗi lần là O(1)**. Cách tính trung bình như vậy gọi là **amortized** (khấu hao): thỉnh thoảng có một lần đắt, nhưng "chia đều" ra thì mỗi lần vẫn rẻ.

#### Các thao tác khác

- **`get(index)`: O(1).** Chỉ cần tính địa chỉ ô thứ `index` trong mảng. ArrayList implement marker interface **`RandomAccess`** để báo cho các thuật toán (như `Collections.binarySearch`) biết rằng truy cập theo chỉ số là rẻ.
- **`add(index, e)` và `remove(index)`: O(n).** Chèn vào giữa phải dịch tất cả phần tử phía sau sang phải một ô; xóa thì dịch sang trái. `System.arraycopy` dịch rất nhanh vì bộ nhớ liền nhau, nhưng vẫn là tuyến tính. Vì vậy `remove(0)` trên list 1 triệu phần tử là dịch 1 triệu ô.

```java
// Biết trước kích thước thì khởi tạo capacity, tránh resize nhiều lần
List<String> names = new ArrayList<>(expectedSize);
```

### 2.2 LinkedList bên trong hoạt động thế nào

**LinkedList** là *danh sách liên kết đôi* (doubly linked list): mỗi phần tử nằm trong một object `Node` riêng, chứa giá trị (`item`), tham chiếu tới node trước (`prev`) và node sau (`next`). LinkedList giữ tham chiếu tới node đầu (`first`), node cuối (`last`) và `size`. Nó implement cả `List` và `Deque`.

```
first                                         last
  │                                             │
  ▼                                             ▼
[prev|A|next] ⇄ [prev|B|next] ⇄ [prev|C|next]
```

- **`addFirst`, `addLast`, `removeFirst`, `removeLast`: O(1).** Chỉ cần nối lại vài tham chiếu ở đầu hoặc cuối.
- **`get(index)`: O(n).** Không có cách nào nhảy thẳng tới phần tử thứ `index`; phải đi từng node một (LinkedList thông minh ở chỗ đi từ đầu hoặc từ cuối, tùy `index` gần bên nào hơn).
- **`add(index, e)`: O(n)** để đi tới vị trí, rồi O(1) để chèn.
- Chèn/xóa ở giữa chỉ thực sự O(1) **khi bạn đã có một iterator đang đứng đúng vị trí đó** (`ListIterator.add/remove`).

### 2.3 So sánh và thực tế

Nhìn Big-O, nhiều người kết luận "chèn nhiều thì dùng LinkedList". Thực tế gần như ngược lại, vì hai yếu tố mà Big-O không thể hiện:

1. **Cache locality** (tính cục bộ của bộ nhớ đệm). CPU không đọc RAM từng byte, mà đọc từng khối (cache line, thường 64 byte) vào bộ nhớ đệm rất nhanh trong CPU. Mảng của ArrayList nằm liền nhau, nên đọc một phần tử là kéo luôn các phần tử kế bên vào cache. Node của LinkedList nằm rải rác trên heap, mỗi lần nhảy sang node kế tiếp có thể là một lần **cache miss** (phải chờ đọc từ RAM, chậm hơn hàng chục đến hàng trăm lần).
2. **Bộ nhớ.** Mỗi phần tử của ArrayList chỉ tốn một reference (4–8 byte) cộng chỗ trống dư. Mỗi phần tử của LinkedList tốn cả một object `Node`: header object (khoảng 12–16 byte) cộng ba reference, tổng khoảng 24 byte trở lên (tùy cấu hình compressed oops).

Kết quả: ngay cả khi chèn vào giữa, việc LinkedList phải nhảy qua từng node để **tìm** vị trí (cache miss liên tục) thường chậm hơn việc ArrayList dịch một khối bộ nhớ liền nhau bằng `System.arraycopy`.

| Thao tác | ArrayList | LinkedList |
|---|---|---|
| `get(i)` | O(1) | O(n) |
| `add(e)` ở cuối | O(1) amortized | O(1) |
| `add(0, e)` | O(n) | O(1) |
| `remove(i)` ở giữa | O(n) | O(n) (vì phải đi tìm) |
| Xóa qua iterator | O(n) | O(1) |
| Bộ nhớ mỗi phần tử | Khoảng 4–8 byte (một reference) cộng chỗ trống dư | Khoảng 24 byte trở lên (header Node + 3 reference, tùy compressed oops) |
| Cache locality | Tốt, mảng liền nhau | Tệ, node rải rác trên heap |

**Kết luận thực tế: gần như luôn dùng ArrayList.** Joshua Bloch, người viết LinkedList, từng đùa rằng chính ông cũng không dùng nó. Cần hàng đợi hoặc stack thì dùng `ArrayDeque` (Phần 8).

> 💡 **Hình dung đời thường**: ArrayList giống một dãy ghế xếp liền trong rạp, muốn tìm ghế số 50 thì nhìn thẳng tới. LinkedList giống trò chơi truy tìm kho báu: mỗi mảnh giấy chỉ cho bạn biết mảnh tiếp theo nằm ở đâu, muốn tới mảnh thứ 50 phải đi qua 49 chỗ, mà mỗi chỗ lại ở một góc khác nhau trong thành phố.

### 2.4 Bẫy `remove(int)` vs `remove(Object)`

`List` có hai method `remove`: `remove(int index)` xóa theo **vị trí**, và `remove(Object o)` xóa theo **giá trị**. Với `List<Integer>`, rất dễ gọi nhầm:

```java
List<Integer> nums = new ArrayList<>(List.of(10, 20, 30));
nums.remove(1);                    // xóa phần tử tại INDEX 1 → [10, 30]
nums.remove(Integer.valueOf(10));  // xóa phần tử có GIÁ TRỊ 10 → [30]
```

Vì sao `remove(1)` xóa theo index? Nhớ lại quy tắc chọn overload ở file 01: giai đoạn 1 tìm method khớp **không cần boxing**. `1` là `int`, khớp ngay `remove(int)`, nên compiler chọn nó, không xét tới `remove(Object)` (cần boxing).

### 2.5 Vector và Stack

`Vector` (mọi method đều `synchronized`, khi đầy thì tăng gấp đôi) và `Stack extends Vector` là class **legacy** từ Java 1.0, trước khi có Collections Framework. Không dùng trong code mới. Thay bằng `ArrayList`, `ArrayDeque`, hoặc concurrent collection nếu cần đa luồng.

**Khi phỏng vấn, trả lời gọn như sau:** *"ArrayList là mảng động: get O(1), add cuối amortized O(1) vì tăng 1,5 lần mỗi khi đầy, chèn hoặc xóa ở giữa O(n) do phải dịch phần tử. LinkedList là danh sách liên kết đôi: thêm xóa ở hai đầu O(1) nhưng get O(n). Trong thực tế tôi gần như luôn dùng ArrayList vì mảng liền nhau tận dụng tốt CPU cache và tốn ít bộ nhớ hơn nhiều; cần queue hay stack thì dùng ArrayDeque."*

---

## Phần 3: HashMap internals

> Đây là phần **bị hỏi nhiều nhất** trong collections. Interviewer thường bắt đầu bằng "HashMap hoạt động thế nào?" rồi đào sâu dần: vì sao lũy thừa 2, vì sao XOR, vì sao ngưỡng 8, vì sao không thread-safe. Nắm vững phần này là trả lời được cả chuỗi câu hỏi.

### 3.1 Bài toán và ý tưởng

**Bài toán:** bạn có 1 triệu đơn hàng, cần tìm đơn theo mã. Lưu trong `List` thì mỗi lần tìm phải duyệt, O(n). Lưu trong mảng sắp xếp thì tìm nhị phân O(log n), nhưng chèn lại chậm.

**Ý tưởng của bảng băm (hash table):** biến key thành một **số** (hash code), rồi dùng số đó để tính ra **vị trí trong mảng**. Muốn tìm key, chỉ cần tính lại số đó và nhìn thẳng vào đúng ô. Nếu hash phân tán tốt, thời gian tìm là O(1), không phụ thuộc số lượng phần tử.

> 💡 **Hình dung đời thường**: HashMap giống tủ hồ sơ có 16 ngăn đánh số. Quy tắc: "lấy chữ cái đầu của tên, tính ra số ngăn". Muốn tìm hồ sơ của "Đức" thì tính ngay ra ngăn số 4, mở ngăn 4 ra lục, không cần lục cả tủ. Nếu một ngăn có nhiều hồ sơ (nhiều tên cùng chữ đầu), bạn phải lục trong ngăn đó, nhưng vẫn nhanh hơn lục cả tủ.

### 3.2 Cấu trúc dữ liệu

HashMap bên trong là một mảng gọi là **table**, mỗi ô của mảng gọi là một **bucket** (cái xô/ngăn). Mỗi cặp key-value được lưu trong một object `Node`.

```
table (Node<K,V>[]), length = capacity (luôn là lũy thừa của 2)
 index
  0  → null
  1  → [Node h=17,k,v] → [Node h=33,k,v] → null       (linked list khi collision)
  2  → null
  3  → TreeNode (red-black tree) khi bucket dài ≥ 8 và capacity ≥ 64
  ...
 15  → [Node]

Node<K,V> { final int hash; final K key; V value; Node<K,V> next; }
```

Giải thích sơ đồ:
- Mỗi `Node` lưu sẵn `hash` của key (để khỏi tính lại), `key`, `value`, và `next` trỏ tới node tiếp theo trong cùng bucket.
- Khi hai key khác nhau rơi vào cùng một bucket, gọi là **collision** (va chạm). Các node va chạm được xâu thành một **linked list** qua `next` (bucket 1 trong sơ đồ).
- Khi một bucket có quá nhiều node, linked list được chuyển thành **cây đỏ đen** (red-black tree, một loại cây nhị phân tìm kiếm tự cân bằng) để tìm nhanh hơn (bucket 3). Cơ chế này gọi là **treeify**, xem 3.6.

Các hằng số quan trọng (Java 8+):

| Hằng | Giá trị | Ý nghĩa |
|---|---|---|
| `DEFAULT_INITIAL_CAPACITY` | 16 | Số bucket mặc định |
| `DEFAULT_LOAD_FACTOR` | 0.75f | Tỉ lệ đầy tối đa trước khi resize |
| `MAXIMUM_CAPACITY` | 2^30 | Số bucket tối đa |
| `TREEIFY_THRESHOLD` | 8 | Bucket có khoảng 8 node trở lên thì chuyển sang cây (chính xác: khi `binCount >= TREEIFY_THRESHOLD - 1` lúc duyệt list để nối node mới) |
| `UNTREEIFY_THRESHOLD` | 6 | Khi resize tách bucket, cây còn ≤ 6 node thì chuyển về linked list |
| `MIN_TREEIFY_CAPACITY` | 64 | Nếu table nhỏ hơn 64 bucket thì **resize** thay vì treeify |

Table cũng được **khởi tạo lười**: `new HashMap<>()` chưa cấp mảng, lần `put` đầu tiên mới gọi `resize()` để tạo mảng 16 phần tử.

### 3.3 Từ key ra vị trí bucket: hàm hash và phép AND

```java
// Mã nguồn HashMap (Java 8+)
static final int hash(Object key) {
    int h;
    return (key == null) ? 0 : (h = key.hashCode()) ^ (h >>> 16);
}
// Vị trí bucket trong table:
int index = (n - 1) & hash;   // n = table.length (lũy thừa 2), tương đương hash % n nhưng nhanh hơn
```

Có hai bước:
1. **Trộn bit**: lấy `hashCode()` của key, rồi XOR (`^`) với chính nó dịch phải 16 bit (`h >>> 16`). Kết quả là 16 bit cao được "trộn" xuống 16 bit thấp.
2. **Tính index**: `(n - 1) & hash`. Với `n = 16`, `n - 1 = 15 = 0b1111`, phép AND chỉ giữ lại **4 bit thấp nhất** của hash, cho ra số từ 0 đến 15.

#### Vì sao phải XOR với 16 bit cao?

Vì bước 2 chỉ dùng vài bit thấp. Với table 16 bucket, chỉ 4 bit thấp quyết định vị trí, 28 bit còn lại bị bỏ qua hoàn toàn. Nếu hashCode của các key chỉ khác nhau ở bit cao (ví dụ hashCode của các số `Float` liên tiếp chủ yếu khác ở phần bit cao), tất cả sẽ dồn vào cùng một bucket. XOR với 16 bit cao giúp các bit cao cũng "góp mặt" vào kết quả, gọi là **spreading** (phân tán), với chi phí chỉ một phép dịch và một phép XOR.

#### Vì sao capacity luôn là lũy thừa của 2?

1. **Để thay phép chia bằng phép AND.** Khi `n` là lũy thừa của 2, `(n - 1) & hash` cho kết quả giống `hash % n` (với hash không âm), nhưng phép AND bit nhanh hơn phép chia rất nhiều.
2. **Để resize rẻ.** Khi table gấp đôi, mỗi node chỉ có **hai khả năng**: giữ nguyên index cũ, hoặc chuyển sang `index + oldCap`. Việc nào xảy ra được quyết định bởi đúng **một bit** (`hash & oldCap`), không cần tính lại hash (xem 3.5).

Nếu bạn truyền `new HashMap<>(10)`, HashMap làm tròn lên lũy thừa 2 gần nhất bằng `tableSizeFor(10)`, nên capacity thực là 16.

### 3.4 Luồng `put(key, value)` từng bước

```
1. hash = hash(key)
2. Nếu table null/rỗng → resize() (khởi tạo 16)
3. i = (n-1) & hash
4. Bucket trống → tạo Node mới
5. Bucket có node:
   a. Node đầu có cùng hash và (key == k || key.equals(k)) → ghi đè value
   b. Là TreeNode → putTreeVal (O(log n))
   c. Duyệt linked list:
        - tìm thấy key trùng → ghi đè
        - đến cuối → nối Node mới vào ĐUÔI (Java 8; Java 7 chèn vào ĐẦU)
        - nếu số node trong bucket đạt ngưỡng → treeifyBin()
             (treeifyBin: nếu table.length < 64 → resize() thay vì treeify)
6. ++modCount; if (++size > threshold) resize()
```

Diễn giải bằng lời:
1. Tính hash của key (đã trộn bit như 3.3).
2. Nếu table chưa có (lần put đầu), tạo table 16 bucket.
3. Tính index bucket.
4. Nếu bucket trống, tạo node mới đặt vào đó. Xong.
5. Nếu bucket đã có node, cần biết key này **đã tồn tại** hay chưa:
   - So với node đầu: nếu trùng thì ghi đè value cũ.
   - Nếu bucket đang là cây, tìm/chèn theo cây, O(log n).
   - Nếu là linked list, duyệt từng node. Gặp key trùng thì ghi đè. Đi hết mà không thấy thì nối node mới vào **cuối** list. Nếu list đã dài tới ngưỡng thì gọi `treeifyBin` (hàm này lại kiểm tra: nếu table còn nhỏ hơn 64 thì resize chứ không treeify).
6. Tăng `modCount` (bộ đếm thay đổi, dùng cho fail-fast iterator, Phần 9) và `size`. Nếu `size` vượt `threshold` thì resize.

**Cách so sánh key**: HashMap **so `hash` trước** (so sánh hai số int, cực rẻ), chỉ khi hash bằng nhau mới so `==`, rồi mới gọi `equals()` (có thể tốn kém). Đây là lý do một hashCode tốt quan trọng: hash khác nhau thì `equals` không bao giờ phải chạy.

`get(key)` đi đúng các bước 1, 3, 5 nhưng chỉ tìm, không chèn.

### 3.5 Resize

**Khi nào resize?** Khi `size > threshold`, với `threshold = capacity × loadFactor`. Mặc định là 16 × 0,75 = 12: phần tử thứ 13 sẽ kích hoạt resize.

**Resize làm gì?**
1. Tạo table mới gấp đôi (16 thành 32).
2. Duyệt từng bucket cũ. Với mỗi node, xét bit `hash & oldCap` (với oldCap = 16 là bit thứ 5):
   - Bit bằng 0: node ở lại **index cũ `j`** (đưa vào list "lo").
   - Bit bằng 1: node chuyển sang **index `j + oldCap`** (đưa vào list "hi").
3. Hai list lo/hi **giữ nguyên thứ tự tương đối** của các node.

Vì sao chỉ cần xét một bit? Index cũ dùng 4 bit thấp của hash (`hash & 15`), index mới dùng 5 bit thấp (`hash & 31`). Khác biệt duy nhất là bit thứ 5. Bit đó bằng 0 thì index không đổi, bằng 1 thì index cộng thêm 16.

Chi phí một lần resize là O(n), nhưng tính amortized thì mỗi `put` vẫn là O(1) (lập luận giống ArrayList).

#### Vì sao load factor là 0.75?

**Load factor** là *tỉ lệ số phần tử trên số bucket mà HashMap chấp nhận trước khi giãn ra*. Đây là đánh đổi giữa bộ nhớ và tốc độ: load factor cao thì tiết kiệm bộ nhớ nhưng nhiều collision hơn; thấp thì ít collision nhưng tốn bộ nhớ cho bucket trống.

Javadoc của HashMap giải thích một con số thú vị: với load factor 0.75 và hash phân bố ngẫu nhiên, số node trong một bucket tuân theo **phân phối Poisson** với tham số khoảng 0,5. Xác suất một bucket có tới 8 node là khoảng **0,00000006** (6 × 10⁻⁸). Nghĩa là treeify gần như **không bao giờ** xảy ra với hashCode bình thường; nó chỉ xảy ra khi hashCode tệ hoặc khi bị tấn công cố ý (hash flooding).

#### Khởi tạo đúng kích thước để tránh resize

Muốn chứa N phần tử mà không resize, capacity phải ≥ N / 0,75. Lỗi phổ biến là viết `new HashMap<>(1000)` với ý "chứa 1000 phần tử", nhưng tham số là **capacity**, nên map sẽ resize khi vượt 768 phần tử (xem Q26). **Java 19+** có sẵn `HashMap.newHashMap(int numMappings)` tính hộ; trước đó dùng `Maps.newHashMapWithExpectedSize` của Guava.

```java
Map<String, User> byId = HashMap.newHashMap(1000); // Java 19+: đủ chứa 1000 phần tử không resize
```

### 3.6 Treeify (Java 8)

**Bài toán:** nếu nhiều key cùng rơi vào một bucket, bucket đó là một linked list dài, và mỗi lần `get` phải duyệt list, O(n). Trường hợp này không chỉ do hashCode viết tệ, mà còn có thể do **tấn công có chủ đích**: kẻ tấn công gửi một request HTTP chứa hàng nghìn tham số (hoặc JSON key) được chọn sao cho cùng hash. Server nhét chúng vào HashMap, và mỗi thao tác trở thành O(n), tổng cộng O(n²), làm CPU server treo. Loại tấn công này gọi là **hash collision DoS** (hay hash flooding); năm 2011 nó ảnh hưởng nhiều web server, trong đó có Tomcat (CVE-2011-4858).

**Giải pháp:** từ Java 8, khi một bucket quá dài, linked list được chuyển thành **red-black tree**, giúp worst case tra cứu trong bucket từ O(n) xuống **O(log n)**.

Chi tiết:
1. **Khi nào treeify?** Khi bucket đạt khoảng 8 node **và** table có ít nhất 64 bucket. Nếu table còn nhỏ hơn 64, HashMap chọn resize thay vì treeify, vì với table nhỏ, collision nhiều là bình thường và giãn table ra hiệu quả hơn.
2. **Khi nào quay về list?** Khi resize tách bucket làm cây còn ≤ 6 node. Khoảng cách giữa 6 và 8 tạo "vùng đệm" để bucket không chuyển qua chuyển lại liên tục khi số node dao động quanh một ngưỡng.
3. **Cây sắp xếp node theo gì?** Trước tiên theo hash. Nếu trùng hash và key implement `Comparable` (cùng class), dùng `compareTo`. Nếu không, dùng `tieBreakOrder` (so tên class, rồi `System.identityHashCode`). Vì vậy **key implement `Comparable` giúp cây hiệu quả hơn khi trùng hash**.
4. **Chi phí:** `TreeNode` lớn gần gấp đôi `Node`, nên chỉ dùng khi thật cần.

### 3.7 Null key và null value

- **HashMap cho phép một null key** (hash của null được quy ước là 0, nên luôn nằm ở bucket 0) và nhiều null value.
- **`Hashtable` và `ConcurrentHashMap` không cho null key lẫn null value.** Lý do với ConcurrentHashMap: trong môi trường đa luồng, khi `get(k)` trả `null`, bạn không phân biệt được "không có key" với "key có value là null". Với HashMap đơn luồng, bạn có thể gọi thêm `containsKey(k)` để phân biệt, nhưng với map đồng thời, giữa hai lời gọi `get` và `containsKey` có thể có thread khác chen vào sửa map, nên không có cách nào kiểm tra một cách nguyên tử (atomic). Cấm null là cách loại bỏ hoàn toàn sự mơ hồ (xem Q16).
- **`TreeMap`** không cho null key khi dùng natural ordering (vì `compareTo` trên null ném NPE), nhưng cho phép nếu bạn truyền Comparator xử lý được null.

### 3.8 Vì sao HashMap không thread-safe?

Có ba vấn đề khi nhiều thread cùng dùng một HashMap mà không đồng bộ:

1. **Mất dữ liệu.** Hai thread cùng `put` vào một bucket đang trống. Cả hai cùng thấy bucket trống, cùng tạo node và ghi vào, thread ghi sau đè mất node của thread ghi trước. Tương tự, `size++` không phải thao tác nguyên tử, nên `size` có thể sai.
2. **Vòng lặp vô hạn (chỉ Java 7).** Java 7 khi resize chèn node vào **đầu** list mới, làm thứ tự node bị đảo ngược. Nếu hai thread cùng resize một lúc, các thao tác đảo thứ tự xen kẽ nhau có thể tạo ra một **vòng tròn** trong linked list (node A trỏ tới B, B lại trỏ về A). Sau đó mọi `get` rơi vào bucket này sẽ chạy vòng mãi mãi, CPU 100%. Đây là lỗi production nổi tiếng. Java 8 chuyển sang chèn đuôi và giữ nguyên thứ tự khi resize, nên **không còn lỗi vòng lặp này**, nhưng HashMap **vẫn không thread-safe** (vẫn mất dữ liệu, thấy trạng thái không nhất quán, có thể lỗi với TreeNode).
3. **Visibility.** Không có quan hệ **happens-before** (đảm bảo của Java Memory Model rằng thao tác ghi ở thread này được thread kia nhìn thấy) giữa các thread, nên thread khác có thể không bao giờ thấy giá trị mới.

Giải pháp: dùng **`ConcurrentHashMap`** (khuyến nghị); `Collections.synchronizedMap` (một khóa cho toàn bộ map, đơn giản nhưng chậm khi tranh chấp); hoặc dùng map bất biến để chia sẻ.

### 3.9 Key mutable: lỗi production kinh điển

```java
var key = new ArrayList<>(List.of("a"));
Map<List<String>, String> map = new HashMap<>();
map.put(key, "value");     // entry nằm ở bucket tính từ hash của ["a"]
key.add("b");              // hashCode của list đổi theo nội dung
System.out.println(map.get(key));            // null: tính hash mới → tìm ở bucket khác
System.out.println(map.containsKey(key));    // false
System.out.println(map.size());              // 1: entry "mồ côi", không lấy ra được bằng key → rò bộ nhớ
```

Đi từng bước: lúc `put`, entry được đặt vào bucket ứng với hash của `["a"]`. Sau `key.add("b")`, hash của chính object đó đổi. Khi `get(key)`, HashMap tính hash mới và đi tới bucket khác, không thấy gì. Entry cũ vẫn nằm trong map (`size` là 1), nhưng không ai lấy ra được bằng key nữa, chỉ duyệt mới thấy.

Quy tắc: **key phải immutable**, hoặc ít nhất các field tham gia `hashCode`/`equals` không được đổi khi key đang nằm trong map. Key tốt: `String`, `Integer`, `enum`, record có field bất biến.

### 3.10 Các API Java 8+ trên Map nên dùng

```java
Map<String, Integer> wordCount = new HashMap<>();
for (String w : words) {
    wordCount.merge(w, 1, Integer::sum);   // đếm tần suất: chưa có thì đặt 1, có rồi thì cộng 1
}

Map<String, List<String>> groups = new HashMap<>();
groups.computeIfAbsent("dev", k -> new ArrayList<>()).add("Duc"); // multimap: chưa có list thì tạo

wordCount.getOrDefault("x", 0);              // không có key thì trả 0 thay vì null
wordCount.putIfAbsent("y", 0);               // chỉ put khi chưa có
wordCount.compute("z", (k, v) -> v == null ? 1 : v + 1);
wordCount.replaceAll((k, v) -> v * 2);       // sửa mọi value
wordCount.entrySet().removeIf(e -> e.getValue() == 0); // xóa theo điều kiện
```

So với cách viết cũ `if (map.containsKey(w)) map.put(w, map.get(w) + 1); else map.put(w, 1);`, `merge` vừa gọn vừa chỉ tính hash **một lần** thay vì ba lần.

> ⚠️ Hai lưu ý:
> - Với `compute`, `computeIfPresent`, `merge`: nếu function trả về `null` thì **entry bị xóa**.
> - Không được sửa chính map bên trong function của `computeIfAbsent`. HashMap từ Java 9 sẽ ném `ConcurrentModificationException`; ConcurrentHashMap ở Java 8 có thể bị treo (livelock), các bản sau đã sửa thành ném `IllegalStateException`.

### 3.11 Duyệt map hiệu quả

```java
// Tốt: lấy cả key và value trong một lần duyệt
for (Map.Entry<String, Integer> e : map.entrySet()) { use(e.getKey(), e.getValue()); }
map.forEach((k, v) -> use(k, v));

// Kém: duyệt keySet rồi get → thêm một lần tra hash cho MỖI phần tử
for (String k : map.keySet()) { use(k, map.get(k)); }
```

Duyệt HashMap tốn O(capacity + size), vì phải đi qua cả các bucket trống. Hệ quả: một map từng rất lớn rồi bị xóa gần hết vẫn duyệt chậm, vì table không tự co lại.

> 💡 **Liên hệ .NET**: `HashMap` tương ứng `Dictionary<TKey,TValue>`, nhưng có hai khác biệt dễ nhầm. Một: `map.get(missingKey)` trả `null`, còn indexer của C# ném `KeyNotFoundException` (C# dùng `TryGetValue`). Hai: HashMap cho null key, Dictionary thì không. Ngoài ra `Dictionary` nhận `IEqualityComparer<T>` tùy chỉnh, còn HashMap **không** nhận (xem Q27).

**Khi phỏng vấn, trả lời gọn như sau:** *"HashMap là mảng bucket với capacity lũy thừa 2, mặc định 16. Khi put, nó trộn hashCode bằng cách XOR với 16 bit cao, lấy index bằng `(n-1) & hash`; bucket trống thì tạo node, có rồi thì so hash rồi equals để ghi đè hoặc nối vào đuôi list. Bucket từ 8 node và table từ 64 thì chuyển thành cây đỏ đen để worst case là O(log n), chủ yếu chống hash flooding. Khi size vượt capacity nhân 0,75 thì resize gấp đôi, mỗi node ở lại index cũ hoặc chuyển sang index cộng oldCap tùy một bit. HashMap không thread-safe: mất dữ liệu, và ở Java 7 còn có thể vòng lặp vô hạn khi resize đồng thời."*

---

## Phần 4: LinkedHashMap và LRU cache

### 4.1 Bài toán: HashMap không giữ thứ tự

Thứ tự duyệt HashMap phụ thuộc vào vị trí bucket, nên trông như ngẫu nhiên, và có thể đổi sau khi resize. Nhiều tình huống lại cần thứ tự: in cấu hình theo đúng thứ tự khai báo, trả JSON có thứ tự field ổn định, hoặc xây cache "xóa phần tử lâu không dùng nhất".

### 4.2 Ý tưởng: HashMap cộng thêm một chuỗi liên kết

**`LinkedHashMap`** kế thừa `HashMap` và thêm một **danh sách liên kết đôi** chạy xuyên qua tất cả entry. Tra cứu vẫn qua bảng băm (O(1)), còn thứ tự duyệt đi theo danh sách liên kết. Có hai chế độ thứ tự:

1. **Insertion order** (mặc định): thứ tự theo lần `put` đầu tiên. `put` lại một key đã có **không** làm đổi thứ tự của nó.
2. **Access order** (bật bằng tham số `accessOrder = true` trong constructor): mỗi lần `get` hoặc `put` một key, entry đó được chuyển về **cuối** danh sách. Như vậy entry ở **đầu** danh sách luôn là entry **lâu không được dùng nhất**.

### 4.3 Làm LRU cache trong 10 dòng

**LRU** (Least Recently Used) là *chính sách cache: khi đầy, xóa phần tử lâu nhất chưa được dùng tới*. Access order của LinkedHashMap đã sắp sẵn thứ tự đó, ta chỉ cần biết lúc nào thì xóa. LinkedHashMap có một "móc" (hook) tên `removeEldestEntry(Map.Entry eldest)`, được gọi **sau mỗi lần `put`**: nếu method trả `true`, entry đầu danh sách (eldest, cũ nhất) bị xóa. Mặc định nó trả `false`; ta override:

```java
import java.util.LinkedHashMap;
import java.util.Map;

public class LruCache<K, V> extends LinkedHashMap<K, V> {
    private final int maxSize;

    public LruCache(int maxSize) {
        super(16, 0.75f, true); // tham số thứ ba accessOrder = true: get/put đưa entry về cuối
        this.maxSize = maxSize;
    }

    @Override
    protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
        return size() > maxSize; // vượt giới hạn thì xóa entry đầu danh sách (ít dùng nhất)
    }

    public static void main(String[] args) {
        var cache = new LruCache<String, Integer>(2);
        cache.put("a", 1);     // thứ tự: [a]
        cache.put("b", 2);     // thứ tự: [a, b]
        cache.get("a");        // a vừa được dùng → chuyển về cuối: [b, a]
        cache.put("c", 3);     // thêm c: [b, a, c], size 3 > 2 → xóa đầu là b
        System.out.println(cache.keySet()); // [a, c]
    }
}
```

Kết quả in `[a, c]`: `b` bị xóa vì nó là phần tử lâu nhất không được dùng (sau khi `a` được `get` lại).

### 4.4 Lưu ý khi dùng thật

- **Không thread-safe.** Có thể bọc bằng `Collections.synchronizedMap`, nhưng chú ý: ở chế độ access order, **`get()` cũng là thao tác sửa cấu trúc** (nó di chuyển entry trong danh sách), nên mọi thao tác, kể cả đọc, đều phải giữ khóa. Hiệu năng đa luồng sẽ kém.
- **Production nên dùng Caffeine.** Caffeine là thư viện cache dùng thuật toán **W-TinyLFU** (kết hợp tần suất và độ gần đây), hỗ trợ đa luồng, hết hạn theo thời gian, thống kê. Đây là cache provider mà Spring Boot khuyến nghị.
- Câu hỏi phỏng vấn kinh điển "tự cài LRU không dùng LinkedHashMap": dùng `HashMap<K, Node>` kết hợp một danh sách liên kết đôi tự viết (có node giả head/tail). `get` chuyển node về đầu, `put` thêm vào đầu và xóa node cuối khi vượt dung lượng. Cả hai thao tác đều O(1). Xem Q14.

**Khi phỏng vấn, trả lời gọn như sau:** *"LinkedHashMap là HashMap cộng một danh sách liên kết đôi qua các entry, nên giữ được thứ tự chèn, hoặc thứ tự truy cập nếu bật accessOrder. Với accessOrder và override `removeEldestEntry` trả `size() > max`, ta có ngay LRU cache. Nó không thread-safe và ở chế độ access order thì get cũng sửa cấu trúc, nên production tôi dùng Caffeine."*

---

## Phần 5: TreeMap, NavigableMap

### 5.1 Bài toán: tra cứu theo khoảng

Bạn cần xếp loại điểm: từ 90 trở lên là A, từ 80 là B, từ 65 là C, từ 50 là D. Với điểm 72, cần tìm "mốc lớn nhất không vượt quá 72". HashMap không làm được, vì nó chỉ tra **đúng** key, không biết key nào "gần" key nào.

### 5.2 Ý tưởng và cơ chế

**`TreeMap`** lưu entry trong một **cây đỏ đen** (red-black tree): một cây nhị phân tìm kiếm tự cân bằng, nên chiều cao luôn khoảng log n. Hệ quả:
- Key luôn được **sắp xếp**, theo natural ordering (key implement `Comparable`) hoặc theo `Comparator` truyền vào constructor.
- `get`, `put`, `remove`, `containsKey` đều **O(log n)** (chậm hơn HashMap nhưng vẫn rất nhanh: 1 triệu phần tử chỉ khoảng 20 bước).
- Có thể hỏi các câu về **thứ tự** và **lân cận**: key nhỏ nhất, key lớn nhất ≤ x, các key trong khoảng [a, b)... Các method này nằm trong interface **`NavigableMap`**.

> ⚠️ TreeMap **dùng `compareTo`/`compare` thay cho `equals`** để quyết định hai key có trùng không. Nếu Comparator trả 0 cho hai key mà `equals` coi là khác nhau, TreeMap vẫn coi chúng là một key. Vì vậy Comparator cần **nhất quán với equals**, nếu không map sẽ vi phạm hợp đồng chung của interface `Map` (xem bẫy ở Phần 6).

```java
TreeMap<Integer, String> scores = new TreeMap<>(Map.of(50, "D", 65, "C", 80, "B", 90, "A"));

scores.floorKey(72);              // 65: key lớn nhất ≤ 72
scores.ceilingKey(72);            // 80: key nhỏ nhất ≥ 72
scores.floorEntry(85).getValue(); // "B": tra bậc điểm cho 85
scores.headMap(80);               // {50=D, 65=C}: các key < 80 (là view)
scores.tailMap(80, true);         // {80=B, 90=A}: các key ≥ 80
scores.subMap(60, 85);            // {65=C, 80=B}: 60 ≤ key < 85
scores.firstKey();                // 50
scores.descendingMap();           // view đảo ngược thứ tự
scores.pollFirstEntry();          // lấy VÀ xóa entry nhỏ nhất
```

Các method `headMap`, `tailMap`, `subMap`, `descendingMap` trả về **view**: thay đổi trên view phản ánh xuống map gốc và ngược lại.

### 5.3 Ứng dụng thực tế

- **Bảng tra theo khoảng**: bậc thuế thu nhập, biểu phí theo khung giờ, phân loại điểm.
- **Consistent hashing ring**: các node server được đặt trên một vòng số; tìm server cho một key bằng `ceilingEntry(hash(key))` (nếu không có thì quay vòng về `firstEntry()`).
- **Leaderboard**, lịch hẹn sắp xếp theo thời gian.

Phiên bản đa luồng là **`ConcurrentSkipListMap`**: dựa trên **skip list** (danh sách liên kết nhiều tầng, cho phép "nhảy cóc" để tìm nhanh), lock-free, cũng O(log n).

> 💡 **Liên hệ .NET**: `TreeMap` tương ứng `SortedDictionary<TKey,TValue>` (cũng là cây đỏ đen). `SortedList<TKey,TValue>` của .NET thì là mảng sắp xếp, không phải cây.

**Khi phỏng vấn, trả lời gọn như sau:** *"TreeMap là cây đỏ đen, key luôn được sắp xếp, mọi thao tác O(log n). Tôi dùng nó khi cần thứ tự hoặc truy vấn theo khoảng và lân cận như `floorKey`, `ceilingEntry`, `subMap`, ví dụ bảng bậc thuế hay consistent hashing. Nó xác định trùng key bằng compare chứ không phải equals, nên Comparator phải nhất quán với equals. Bản đa luồng là ConcurrentSkipListMap."*

---

## Phần 6: Set — HashSet, LinkedHashSet, TreeSet

### 6.1 Set được xây trên Map

Một sự thật giúp bạn hiểu Set rất nhanh: **mỗi Set chuẩn của Java thực chất là một Map, chỉ dùng phần key**.
- **`HashSet`** bên trong là một `HashMap<E, Object>`. Mỗi phần tử là một key, value là một object hằng dùng chung tên `PRESENT`. `add(e)` chính là `map.put(e, PRESENT) == null` (trả `true` nếu trước đó chưa có).
- **`LinkedHashSet`** dựa trên `LinkedHashMap`, nên giữ thứ tự chèn.
- **`TreeSet`** dựa trên `TreeMap` (đúng hơn là một `NavigableMap`), nên phần tử được sắp xếp và có các method như `floor`, `ceiling`, `headSet`.

Vì vậy mọi kiến thức về HashMap (hashCode + equals, key mutable, load factor) áp dụng y nguyên cho HashSet, và mọi kiến thức về TreeMap (compare thay cho equals) áp dụng cho TreeSet.

| | HashSet | LinkedHashSet | TreeSet |
|---|---|---|---|
| Bên trong | `HashMap<E, Object>` (value là hằng `PRESENT`) | `LinkedHashMap` | `TreeMap` (NavigableMap) |
| Thứ tự duyệt | Không đảm bảo | Theo thứ tự chèn | Theo thứ tự sắp xếp |
| add/contains/remove | O(1) trung bình | O(1) trung bình | O(log n) |
| Phần tử null | Cho một phần tử null | Cho một phần tử null | Không cho (với natural ordering) |
| Xác định trùng bằng | `hashCode` + `equals` | `hashCode` + `equals` | `compareTo`/`compare` |

### 6.2 Bẫy: TreeSet với Comparator không nhất quán với equals

```java
record Person(String name, int age) {}

Set<Person> byAge = new TreeSet<>(Comparator.comparingInt(Person::age));
byAge.add(new Person("An", 30));
byAge.add(new Person("Binh", 30)); // KHÔNG được thêm!
System.out.println(byAge.size());  // 1
```

Vì sao "Binh" biến mất? TreeSet không hỏi `equals`, nó hỏi Comparator. Comparator chỉ so tuổi, cả hai đều 30, nên `compare` trả 0, và TreeSet kết luận "đây là cùng một phần tử, đã có rồi". Lỗi này không có exception nào, dữ liệu chỉ âm thầm mất.

Cách sửa là thêm tiêu chí phụ để hai phần tử khác nhau không bao giờ cho `compare == 0`:

```java
Set<Person> ok = new TreeSet<>(Comparator.comparingInt(Person::age).thenComparing(Person::name));
```

Một ví dụ khác trong JDK: `BigDecimal`. `new BigDecimal("1.0").equals(new BigDecimal("1.00"))` là `false` (vì khác scale, tức khác số chữ số thập phân), nhưng `compareTo` trả 0. Kết quả: cho hai giá trị này vào `HashSet` thì set có 2 phần tử, cho vào `TreeSet` thì chỉ có 1.

**Khi phỏng vấn, trả lời gọn như sau:** *"HashSet bọc một HashMap, phần tử là key và value là hằng PRESENT, nên tính duy nhất dựa trên hashCode và equals. LinkedHashSet giữ thứ tự chèn nhờ LinkedHashMap, TreeSet sắp xếp nhờ TreeMap và xác định trùng bằng compare. Vì vậy Comparator của TreeSet chỉ so một field sẽ âm thầm nuốt phần tử; ví dụ kinh điển khác là BigDecimal 1.0 và 1.00."*

---

## Phần 7: Comparable vs Comparator

### 7.1 Hai cách định nghĩa thứ tự

Muốn sắp xếp hoặc dùng TreeMap/TreeSet, Java cần biết "a lớn hơn hay nhỏ hơn b". Có hai cách cung cấp thông tin này:

1. **`Comparable<T>`** (package `java.lang`): class **tự định nghĩa** thứ tự "tự nhiên" của nó, bằng cách implement `int compareTo(T o)`. Mỗi class chỉ có một thứ tự tự nhiên. Ví dụ `String` (theo bảng chữ cái), `Integer` (theo giá trị), `LocalDate` (theo thời gian).
2. **`Comparator<T>`** (package `java.util`): một **object riêng bên ngoài** class, implement `int compare(T a, T b)`. Bạn có thể tạo bao nhiêu Comparator tùy thích cho cùng một class (theo tên, theo lương, theo ngày vào làm...), và dùng được cả với class bạn không sửa được mã nguồn.

Quy ước kết quả: số âm nghĩa là `a < b`, 0 nghĩa là bằng nhau, số dương nghĩa là `a > b`.

| | `Comparable<T>` | `Comparator<T>` |
|---|---|---|
| Package | `java.lang` | `java.util` |
| Method | `int compareTo(T o)` | `int compare(T a, T b)` |
| Đặt ở đâu | Bên trong class: thứ tự tự nhiên, chỉ một | Bên ngoài class: bao nhiêu cách sắp xếp cũng được |
| Ví dụ | `String`, `Integer`, `LocalDate` | `Comparator.comparing(User::getName)` |

**Contract** cần tuân thủ: `sgn(a.compareTo(b)) == -sgn(b.compareTo(a))` (đảo chiều so sánh thì đảo dấu), tính bắc cầu (a > b và b > c thì a > c), và **khuyến nghị mạnh** `(a.compareTo(b) == 0) == a.equals(b)` (nhất quán với equals, lý do xem Phần 6).

### 7.2 Xây Comparator bằng các factory method (Java 8)

Trước Java 8 bạn phải viết lớp ẩn danh với nhiều `if`. Từ Java 8, `Comparator` có các method tạo và nối:

```java
record Employee(String dept, String name, int salary, java.time.LocalDate joined) {}

Comparator<Employee> cmp = Comparator
        .comparing(Employee::dept)                                   // 1. theo phòng ban A→Z
        .thenComparing(Employee::salary, Comparator.reverseOrder())  // 2. cùng phòng: lương giảm dần
        .thenComparing(Employee::name,
                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)); // 3. cùng lương: tên không phân biệt hoa thường, null xếp cuối

employees.sort(cmp);
employees.sort(Comparator.comparingInt(Employee::salary).reversed()); // comparingInt tránh boxing int → Integer
```

Đọc chuỗi trên như một câu: "so phòng ban trước; nếu bằng thì so lương giảm dần; nếu vẫn bằng thì so tên". `thenComparing` chỉ được dùng khi các tiêu chí trước cho kết quả 0.

### 7.3 Bẫy: so sánh bằng phép trừ

```java
// SAI: tràn số
Comparator<Integer> bad = (a, b) -> a - b;
// Với a = Integer.MIN_VALUE, b = 1: a - b tràn số thành số DƯƠNG rất lớn,
// nghĩa là "MIN_VALUE lớn hơn 1": sai hoàn toàn.

// ĐÚNG
Comparator<Integer> good = Integer::compare;
```

`int` chỉ chứa được từ khoảng -2,1 tỷ đến 2,1 tỷ. Phép trừ hai số ở hai đầu khoảng vượt quá giới hạn và "quay vòng" sang dấu ngược lại. Luôn dùng `Integer.compare`, `Long.compare`, `Double.compare`.

### 7.4 Bẫy: `.reversed()` với lambda

```java
Comparator.comparing(e -> e.name()).reversed(); // có thể LỖI COMPILE
```

Khi viết lambda `e -> e.name()` rồi nối `.reversed()`, compiler không suy ra được kiểu của `e` (nó coi là `Object`), vì việc suy luận kiểu không "nhìn ngược" qua lời gọi nối tiếp. Cách sửa: dùng method reference `Comparator.comparing(Employee::name).reversed()`, hoặc ghi rõ kiểu `(Employee e) -> e.name()`.

Một bẫy liên quan: `.reversed()` đảo ngược **toàn bộ** comparator đã nối trước nó, không chỉ tiêu chí cuối. Muốn chỉ đảo một tiêu chí, hãy bọc riêng tiêu chí đó (xem Q17).

### 7.5 Thuật toán sort bên dưới

`Collections.sort` và `List.sort` dùng **TimSort**: thuật toán kết hợp merge sort và insertion sort, **stable** (hai phần tử bằng nhau giữ nguyên thứ tự ban đầu), O(n log n) trong trường hợp xấu, và gần O(n) với dữ liệu đã gần sắp xếp. `Arrays.sort` cho mảng primitive dùng **Dual-Pivot Quicksort** (với primitive, tính stable không có ý nghĩa vì hai số bằng nhau không phân biệt được).

> ⚠️ Nếu Comparator vi phạm contract (ví dụ không bao giờ trả 0 cho hai phần tử bằng nhau, hoặc dùng giá trị ngẫu nhiên, thời gian hiện tại), TimSort có thể phát hiện và ném `IllegalArgumentException: Comparison method violates its general contract!`. Đây là lỗi production hay gặp với Comparator tự viết, và thường chỉ lộ ra với list đủ lớn (xem Q28).

> 💡 **Liên hệ .NET**: `Comparable`/`Comparator` tương ứng `IComparable<T>`/`IComparer<T>`. Điểm khác dễ nhầm: `List<T>.Sort` của .NET dùng introsort và **không stable**, còn sort của Java là stable (LINQ `OrderBy` của .NET mới stable).

**Khi phỏng vấn, trả lời gọn như sau:** *"Comparable là thứ tự tự nhiên cài trong class qua `compareTo`, mỗi class một cái. Comparator là chiến lược so sánh bên ngoài, có bao nhiêu cũng được; Java 8 có `comparing`, `thenComparing`, `reversed`, `nullsFirst` để nối gọn. Không dùng `a - b` vì tràn số, dùng `Integer.compare`. Comparator nên nhất quán với equals, nếu không TreeSet sẽ nuốt phần tử, và vi phạm contract có thể làm TimSort ném lỗi 'Comparison method violates its general contract'."*

---

## Phần 8: Queue, Deque, PriorityQueue, ArrayDeque

### 8.1 Queue API: hai họ method

Interface `Queue` có mỗi thao tác hai phiên bản, khác nhau ở cách xử lý khi không làm được (hàng đợi đầy hoặc rỗng):

| Thao tác | Ném exception khi thất bại | Trả giá trị đặc biệt khi thất bại |
|---|---|---|
| Thêm vào cuối | `add(e)` | `offer(e)` trả `false` |
| Lấy và xóa phần tử đầu | `remove()` | `poll()` trả `null` |
| Xem phần tử đầu (không xóa) | `element()` | `peek()` trả `null` |

Trong code thường dùng họ bên phải (`offer`, `poll`, `peek`) vì xử lý "rỗng" bằng kiểm tra `null` gọn hơn bắt exception. Chính vì `poll` dùng `null` làm tín hiệu "rỗng", nhiều hàng đợi **không cho phép phần tử null**.

### 8.2 ArrayDeque

**`ArrayDeque`** là *hàng đợi hai đầu cài bằng mảng vòng* (circular buffer): một mảng có hai con trỏ `head` và `tail`. Khi `tail` chạy tới cuối mảng, nó "vòng" về đầu mảng nếu còn chỗ trống; khi mảng đầy thực sự thì mới cấp mảng lớn hơn.

```
mảng:  [ E | F | _ | _ | A | B | C | D ]
               ▲           ▲
              tail        head          (phần tử theo thứ tự: A B C D E F)
```

- `addFirst`, `addLast`, `pollFirst`, `pollLast`: amortized O(1).
- **Không cho phép null** (vì null là tín hiệu "rỗng" của `poll`).
- Javadoc của chính nó viết: *"likely to be faster than `Stack` when used as a stack, and faster than `LinkedList` when used as a queue"*.

ArrayDeque dùng được cả làm **stack** (LIFO: vào sau ra trước) lẫn **queue** (FIFO: vào trước ra trước):

```java
Deque<Integer> stack = new ArrayDeque<>();
stack.push(1); stack.push(2);
stack.pop();      // 2: LIFO

Deque<Integer> queue = new ArrayDeque<>();
queue.offer(1); queue.offer(2);
queue.poll();     // 1: FIFO
```

> 💡 **Liên hệ .NET**: .NET có `Stack<T>` và `Queue<T>` riêng, đều dùng tốt. Trong Java, class `Stack` là legacy (kế thừa `Vector`), nên **ArrayDeque thay cho cả hai**.

### 8.3 PriorityQueue

**Bài toán:** hệ thống xử lý lệnh cần luôn lấy ra lệnh có **độ ưu tiên cao nhất** trước, trong khi lệnh mới liên tục được thêm vào. Sort lại cả danh sách mỗi lần thêm thì quá tốn.

**`PriorityQueue`** giải quyết bằng **binary heap**: một cây nhị phân gần đầy, lưu trong mảng, với tính chất "cha luôn nhỏ hơn hoặc bằng con" (min-heap). Nhờ vậy phần tử nhỏ nhất luôn ở gốc (ô đầu mảng). Mặc định "nhỏ nhất" theo natural ordering hoặc Comparator bạn truyền vào.

- `offer` và `poll`: O(log n), vì chỉ cần "đẩy" phần tử lên hoặc xuống theo một nhánh cây để khôi phục tính chất heap.
- `peek`: O(1), chỉ nhìn ô đầu mảng.
- `remove(Object)` và `contains`: O(n), vì heap không sắp xếp hoàn toàn nên phải duyệt.
- **Iterator KHÔNG duyệt theo thứ tự ưu tiên.** Nó duyệt mảng heap theo thứ tự lưu trữ, mà heap chỉ đảm bảo cha nhỏ hơn con, không đảm bảo anh em sắp xếp. Chỉ có `poll` liên tục mới ra đúng thứ tự.
- Không thread-safe; bản đa luồng là `PriorityBlockingQueue`. Không cho null.

Ứng dụng kinh điển là bài **Top-K**: tìm K phần tử lớn nhất trong một luồng dữ liệu rất lớn.

```java
// Top-K phần tử lớn nhất: giữ một min-heap kích thước K → O(n log K)
static List<Integer> topK(int[] nums, int k) {
    PriorityQueue<Integer> heap = new PriorityQueue<>(k); // min-heap
    for (int n : nums) {
        heap.offer(n);
        if (heap.size() > k) heap.poll(); // bỏ phần tử nhỏ nhất, chỉ giữ lại K phần tử lớn nhất
    }
    List<Integer> result = new ArrayList<>(heap);
    result.sort(Comparator.reverseOrder());
    return result;
}

// Max-heap: đảo Comparator
PriorityQueue<Integer> maxHeap = new PriorityQueue<>(Comparator.reverseOrder());
```

Vì sao dùng **min**-heap để tìm phần tử **lớn** nhất? Heap luôn chứa K "ứng viên" tốt nhất đến hiện tại, và gốc là ứng viên **yếu nhất** trong số đó. Khi có phần tử mới, ta thêm vào rồi loại ứng viên yếu nhất. Chi phí O(n log K) và bộ nhớ chỉ O(K), tốt hơn nhiều so với sort toàn bộ O(n log n) khi K nhỏ.

### 8.4 BlockingQueue (giới thiệu)

**`BlockingQueue`** là hàng đợi cho đa luồng, có thêm thao tác **chờ**: `put` chờ khi đầy, `take` chờ khi rỗng. Các cài đặt chính: `ArrayBlockingQueue` (có giới hạn), `LinkedBlockingQueue` (giới hạn tùy chọn, **mặc định là `Integer.MAX_VALUE`**, tức gần như vô hạn, dễ gây tràn bộ nhớ), `SynchronousQueue` (không chứa phần tử nào, mỗi `put` phải chờ một `take`), `DelayQueue`, `LinkedTransferQueue`. Chúng dùng cho mô hình producer-consumer và làm hàng đợi công việc trong `ThreadPoolExecutor`. Chi tiết ở phần concurrency.

**Khi phỏng vấn, trả lời gọn như sau:** *"Queue có hai họ method: add/remove/element ném exception, offer/poll/peek trả false hoặc null. ArrayDeque là mảng vòng, O(1) ở hai đầu, không cho null, là lựa chọn mặc định cho cả stack lẫn queue thay cho Stack và LinkedList. PriorityQueue là binary min-heap, offer và poll O(log n), peek O(1), nhưng iterator không theo thứ tự ưu tiên. Bài top-K dùng min-heap kích thước K cho O(n log K)."*

---

## Phần 9: Iterator fail-fast vs fail-safe, ConcurrentModificationException

### 9.1 Hiện tượng: xóa phần tử trong vòng for-each

```java
List<String> list = new ArrayList<>(List.of("a", "b", "c", "d"));

for (String s : list) {
    if (s.equals("a")) list.remove(s);   // ném ConcurrentModificationException
}
```

Cái tên **`ConcurrentModificationException`** (CME) khiến nhiều người nghĩ đây là lỗi đa luồng. Thực tế, trường hợp phổ biến nhất xảy ra **ngay trong một thread**, như ví dụ trên.

### 9.2 Cơ chế fail-fast: `modCount`

Các collection không dành cho đa luồng (`ArrayList`, `HashMap`...) có iterator kiểu **fail-fast** ("hỏng sớm": phát hiện bất thường thì ném lỗi ngay thay vì chạy tiếp với dữ liệu sai). Cơ chế:

1. Collection có field `modCount`, tăng mỗi khi có **thay đổi cấu trúc** (thêm hoặc xóa phần tử; `set` thay giá trị tại chỗ thì không tính).
2. Khi tạo iterator, nó ghi nhớ `expectedModCount = modCount`.
3. Mỗi lần gọi `next()`, iterator so sánh `modCount` với `expectedModCount`. Nếu khác, nghĩa là ai đó đã sửa collection mà không qua iterator, nó ném CME.

Áp vào ví dụ: vòng for-each thực chất dùng iterator. `list.remove(s)` gọi trực tiếp trên list, làm `modCount` tăng. Lần `next()` tiếp theo phát hiện chênh lệch và ném CME.

**Một trường hợp thú vị:** nếu xóa **phần tử kế cuối** (ở ví dụ trên là `"c"`), sẽ **không** có CME. Lý do: sau khi xóa, `size` giảm còn 3, và con trỏ (cursor) của iterator lúc đó cũng bằng 3. `hasNext()` kiểm tra `cursor != size`, thấy bằng nhau nên trả `false`, vòng lặp kết thúc mà không gọi `next()` lần nào nữa. Phần tử `"d"` bị bỏ qua không được duyệt, một **bug âm thầm**.

> ⚠️ Fail-fast chỉ là **"best effort"** (cố gắng hết mức), **không được đảm bảo**. Javadoc nói rõ không được viết chương trình dựa vào CME để phát hiện lỗi đồng thời. CME chỉ là công cụ giúp phát hiện bug.

### 9.3 Cách xóa đúng khi duyệt

```java
// 1. Iterator.remove(): xóa QUA iterator, nó tự cập nhật expectedModCount
Iterator<String> it = list.iterator();
while (it.hasNext()) {
    if (it.next().startsWith("a")) it.remove();
}

// 2. removeIf (Java 8): gọn nhất. ArrayList cài đặt O(n): đánh dấu rồi dồn một lượt,
//    không dịch mảng sau mỗi lần xóa
list.removeIf(s -> s.startsWith("a"));

// 3. Duyệt index từ cuối về đầu: xóa phần tử phía sau không làm lệch index phía trước
for (int i = list.size() - 1; i >= 0; i--) {
    if (list.get(i).startsWith("a")) list.remove(i);
}

// 4. Với Map: xóa qua view entrySet
map.entrySet().removeIf(e -> e.getValue() == null);
```

Một cách khác: gom các phần tử cần xóa vào một list riêng, sau vòng lặp mới gọi `removeAll`.

### 9.4 Fail-safe: snapshot và weakly consistent

Các collection dành cho đa luồng không ném CME. Có hai kiểu:

1. **Snapshot** (bản chụp), ví dụ `CopyOnWriteArrayList`, `CopyOnWriteArraySet`: iterator duyệt trên **bản chụp của mảng** tại thời điểm tạo iterator. Các thay đổi sau đó không ảnh hưởng (và không được nhìn thấy). `iterator.remove()` không được hỗ trợ.
2. **Weakly consistent** (nhất quán yếu), ví dụ `ConcurrentHashMap`, `ConcurrentLinkedQueue`, `ConcurrentSkipListMap`: không ném CME, mỗi phần tử được duyệt **tối đa một lần**, và các thay đổi xảy ra sau khi tạo iterator **có thể thấy, có thể không**.

| Loại | Ví dụ | Hành vi |
|---|---|---|
| Snapshot (copy-on-write) | `CopyOnWriteArrayList`, `CopyOnWriteArraySet` | Iterator duyệt trên bản chụp mảng lúc tạo; không thấy thay đổi sau đó; không hỗ trợ `iterator.remove()` |
| Weakly consistent | `ConcurrentHashMap`, `ConcurrentLinkedQueue`, `ConcurrentSkipListMap` | Không ném CME; mỗi phần tử duyệt tối đa một lần; có thể thấy hoặc không thấy thay đổi xảy ra sau khi tạo iterator |

Lưu ý: thuật ngữ "fail-safe" **không có** trong Javadoc chính thức (Javadoc dùng "weakly consistent" và "snapshot"), nhưng phỏng vấn hay dùng. Nói được điều này là một điểm cộng.

#### CopyOnWriteArrayList dùng khi nào?

**Copy-on-write** nghĩa là *mỗi lần ghi, tạo một bản sao mới của toàn bộ mảng, sửa trên bản sao, rồi tráo con trỏ sang bản mới*. Đọc thì không cần khóa (luôn đọc một mảng không ai sửa). Hệ quả: ghi tốn O(n) và tạo rác, đọc cực nhanh. Chỉ phù hợp khi **đọc rất nhiều, ghi rất ít**: danh sách listener, cấu hình được nạp lại thỉnh thoảng.

> 💡 **Liên hệ .NET**: .NET có đúng cơ chế này: sửa `List<T>` trong `foreach` ném `InvalidOperationException: Collection was modified`. Java dùng `modCount`, .NET dùng field `_version`, cùng ý tưởng.

**Khi phỏng vấn, trả lời gọn như sau:** *"Collection thường có modCount tăng mỗi lần thay đổi cấu trúc; iterator nhớ expectedModCount và ném ConcurrentModificationException khi thấy khác. Lỗi này hay xảy ra ngay trong một thread khi sửa list trong for-each, và xóa phần tử kế cuối thì lại không ném mà bỏ sót phần tử. Xóa đúng cách là dùng `Iterator.remove`, `removeIf` hoặc duyệt index ngược. Collection đồng thời thì không ném CME: CopyOnWriteArrayList duyệt trên snapshot, ConcurrentHashMap thì weakly consistent."*

---

## Phần 10: Immutable/unmodifiable collections

### 10.1 Bài toán: trả collection nội bộ ra ngoài

```java
public class Order {
    private final List<OrderLine> lines = new ArrayList<>();
    public List<OrderLine> getLines() { return lines; }   // trả thẳng list nội bộ
}

order.getLines().add(freeLine);   // ai đó thêm dòng hàng mà không qua logic tính tổng tiền
```

Người gọi giờ có thể sửa trạng thái bên trong `Order` mà không qua bất kỳ kiểm tra nào. Để chặn, bạn cần trả về một collection **không sửa được**. Java có nhiều cách, và chúng khác nhau ở những chi tiết rất dễ bị hỏi.

### 10.2 Hai khái niệm: unmodifiable view và immutable

- **Unmodifiable view** (view không sửa được): một lớp bọc quanh collection gốc, chặn mọi thao tác ghi qua nó (ném `UnsupportedOperationException`, viết tắt UOE). Nhưng **collection gốc vẫn sửa được**, và view sẽ thấy thay đổi đó.
- **Immutable** (bất biến thật): không ai sửa được, kể cả người tạo ra nó. Thường là một bản copy độc lập.

```java
List<String> source = new ArrayList<>(List.of("a"));
List<String> view = Collections.unmodifiableList(source); // view chỉ đọc
List<String> copy = List.copyOf(source);                  // bản copy bất biến
source.add("b");
System.out.println(view); // [a, b]: view nhìn xuyên xuống list gốc, nên thấy thay đổi!
System.out.println(copy); // [a]: bản copy độc lập, không bị ảnh hưởng
```

### 10.3 So sánh các cách tạo

1. **`Collections.unmodifiableList(list)`** (Java 1.2): unmodifiable view. Rẻ (không copy), nhưng thay đổi của list gốc vẫn lọt qua. Cho phép null.
2. **`List.of(...)`** (Java 9, JEP 269): immutable thật. **Không cho null**: truyền null vào ném NPE, và đáng ngạc nhiên là cả `contains(null)` cũng ném NPE.
3. **`List.copyOf(coll)`** (Java 10): tạo bản copy immutable từ một collection có sẵn. Không cho null. Nếu đầu vào vốn đã là immutable list (từ `List.of`/`copyOf`), nó trả lại luôn mà không copy.
4. **`Arrays.asList(arr)`**: list **kích thước cố định** bọc quanh mảng. `set` được (và ghi xuyên xuống mảng gốc), nhưng `add`/`remove` ném UOE. Cho phép null.
5. **`stream.toList()`** (Java 16): trả list unmodifiable, **cho phép null**. Khác với `Collectors.toList()`: cái này không đặc tả kiểu trả về, thực tế là `ArrayList` sửa được (xem Q18).
6. **`Collectors.toUnmodifiableList()`** (Java 10): unmodifiable, không cho null.
7. **Guava `ImmutableList`**: immutable, không cho null.

| Cách tạo | Sửa được qua chính nó? | Thấy thay đổi của nguồn? | Cho null? | Ghi chú |
|---|---|---|---|---|
| `Collections.unmodifiableList(list)` | Không (UOE) | **Có**, vì là view | Có | Java 1.2 |
| `List.of(...)` (Java 9) | Không | Không có nguồn | **Không** (NPE) | Immutable thật; `contains(null)` cũng NPE |
| `List.copyOf(coll)` (Java 10) | Không | Không, vì là bản copy | Không | Nếu đầu vào đã là immutable list thì trả luôn, không copy |
| `Arrays.asList(arr)` | `set` được, `add`/`remove` thì không | Có, ghi xuyên xuống mảng | Có | Kích thước cố định |
| `stream.toList()` (Java 16) | Không | Không áp dụng | **Có** | Khác `Collectors.toList()` (trả ArrayList sửa được, nhưng không được đặc tả) |
| `Collectors.toUnmodifiableList()` (Java 10) | Không | Không áp dụng | Không | |
| Guava `ImmutableList` | Không | Không | Không | |

### 10.4 Đặc điểm khác của `List.of`/`Set.of`/`Map.of`

- `Set.of` và `Map.of` **ném `IllegalArgumentException` nếu có phần tử hoặc key trùng**. Viết `Set.of("a", "a")` là lỗi lúc chạy.
- Thứ tự duyệt của `Set.of`/`Map.of` **không xác định và cố ý thay đổi giữa các lần chạy JVM**: cài đặt dùng một "salt" ngẫu nhiên khởi tạo khi JVM start. Mục đích là để code không vô tình phụ thuộc vào thứ tự (xem Q23).
- `Map.of` nhận tối đa 10 cặp key-value. Nhiều hơn thì dùng `Map.ofEntries(Map.entry(k, v), ...)`.
- Chúng là **value-based**: không nên so sánh bằng `==` hay dùng làm khóa `synchronized`, vì JDK có thể tái sử dụng instance.

### 10.5 Best practice khi trả collection từ API

- Trả **bản immutable** (`List.copyOf`) hoặc **unmodifiable view** để người gọi không phá được trạng thái nội bộ. View rẻ hơn, nhưng người gọi sẽ thấy thay đổi về sau; copy an toàn hơn nhưng tốn chi phí copy.
- **Trả collection rỗng thay vì `null`** (Effective Java Item 54), để người gọi không phải kiểm tra null.
- Cẩn thận chiều ngược lại: method nhận về `List.of()` hay `Collections.emptyList()` rồi gọi `add` sẽ gặp UOE. Đây là bug hay gặp khi một method trả "list rỗng" rồi caller tự thêm phần tử.

> 💡 **Liên hệ .NET**: `Collections.unmodifiableList` tương đương `list.AsReadOnly()` (cũng là view, `ReadOnlyCollection<T>`). `List.of`/`List.copyOf` tương đương `ImmutableList.Create`/`ToImmutableList()` trong `System.Collections.Immutable`.

**Khi phỏng vấn, trả lời gọn như sau:** *"`Collections.unmodifiableList` chỉ là view chỉ đọc, list gốc đổi thì view đổi theo. `List.of` và `List.copyOf` là immutable thật và không cho null, kể cả `contains(null)` cũng ném NPE. `Arrays.asList` là list kích thước cố định ghi xuyên xuống mảng: set được nhưng không add/remove. `Stream.toList()` unmodifiable nhưng cho null, khác `Collectors.toList()` trả ArrayList. Khi trả collection nội bộ ra ngoài, tôi dùng `List.copyOf` hoặc view, và không bao giờ trả null."*

---

## Phần 11: Map chuyên dụng — IdentityHashMap, WeakHashMap, EnumMap

### 11.1 IdentityHashMap

**`IdentityHashMap`** so sánh key bằng **`==`** (cùng object hay không) và dùng `System.identityHashCode` thay cho `hashCode()`. Nó **cố ý vi phạm** hợp đồng chung của `Map` (vốn yêu cầu dùng `equals`). Bên trong nó không dùng `Node` như HashMap, mà dùng **linear probing** (gặp ô đã có thì thử ô kế tiếp) trên một mảng xếp xen kẽ key và value.

Dùng khi nào? Khi bạn quan tâm đến **danh tính object**, không phải giá trị:
- Thuật toán duyệt đồ thị object (serialization, deep copy) cần ghi nhớ "object nào đã thăm rồi". Hai object khác nhau nhưng `equals` bằng nhau vẫn phải được coi là hai object.
- Khi `equals` của key không đáng tin hoặc quá tốn kém, hoặc khi làm proxy.

### 11.2 WeakHashMap

Trước hết cần hiểu **strong reference** và **weak reference**. Biến thông thường (`Order o = ...`) là strong reference: chừng nào còn strong reference tới một object, GC không được thu hồi nó. **`WeakReference`** là tham chiếu "yếu": nó không ngăn GC thu hồi object. Nếu một object chỉ còn weak reference trỏ tới, GC được phép thu hồi nó.

**`WeakHashMap`** giữ **key** bằng `WeakReference`. Khi key không còn strong reference nào ở nơi khác, GC thu hồi key, và entry tương ứng sẽ bị xóa khỏi map (việc dọn dẹp xảy ra ở lần truy cập map tiếp theo, thông qua một `ReferenceQueue`).

Dùng khi nào? Khi cần **gắn thêm dữ liệu (metadata) vào một object mà vòng đời của object do nơi khác quản lý**, và bạn không muốn chính cái map làm object sống lâu hơn. Ví dụ: cache thông tin phân tích được cho mỗi `Class` object; khi class bị unload thì entry tự biến mất. Kiểu map này gọi là canonicalizing map.

Bốn bẫy cần biết:
1. **Value giữ strong reference ngược tới key** thì key không bao giờ bị thu hồi (vì chính map giữ value, value giữ key), dẫn tới leak.
2. **Key là String literal hoặc `Integer` nhỏ** luôn có strong reference từ String pool hoặc Integer cache, nên không bao giờ bị xóa.
3. **Không phù hợp làm cache thông thường**: entry biến mất khi GC chạy, không theo kích thước, LRU hay thời gian sống. Cache theo áp lực bộ nhớ thì có `SoftReference`, nhưng tốt nhất dùng Caffeine.
4. Không thread-safe.

### 11.3 EnumMap / EnumSet

Khi key là enum, có hai cấu trúc chuyên dụng cực nhanh:
- **`EnumMap<K extends Enum<K>, V>`**: bên trong là một mảng `Object[]` đánh chỉ số theo `ordinal()` của enum. Không cần tính hash, không có collision, bộ nhớ gọn, và duyệt theo đúng thứ tự khai báo enum. Không cho null key.
- **`EnumSet`**: một **bit vector**, mỗi hằng enum ứng với một bit. `RegularEnumSet` dùng một số `long` cho enum có tối đa 64 hằng; `JumboEnumSet` dùng mảng `long[]` cho enum lớn hơn. Các phép hợp, giao, bù chỉ là phép toán bit.

```java
enum Status { NEW, PROCESSING, DONE, FAILED }

Map<Status, Long> counts = new EnumMap<>(Status.class);
EnumSet<Status> terminal = EnumSet.of(Status.DONE, Status.FAILED);  // trạng thái kết thúc
EnumSet<Status> active = EnumSet.complementOf(terminal);            // phần bù: NEW, PROCESSING

// Gom nhóm đơn hàng theo trạng thái vào EnumMap bằng stream
Map<Status, List<Order>> byStatus = orders.stream()
        .collect(Collectors.groupingBy(Order::status, () -> new EnumMap<>(Status.class), Collectors.toList()));
```

### 11.4 Bảng so sánh các Map

| Map | Thứ tự duyệt | Null key | Thread-safe | get/put |
|---|---|---|---|---|
| HashMap | Không đảm bảo | Cho một null key | Không | O(1) |
| LinkedHashMap | Theo thứ tự chèn hoặc truy cập | Cho một null key | Không | O(1) |
| TreeMap | Sắp xếp | Không (với natural ordering) | Không | O(log n) |
| Hashtable | Không đảm bảo | Không | Có (khóa toàn bộ) | O(1) |
| ConcurrentHashMap | Không đảm bảo | Không | Có (khóa chi tiết theo bucket) | O(1) |
| ConcurrentSkipListMap | Sắp xếp | Không | Có (lock-free) | O(log n) |
| EnumMap | Theo ordinal | Không | Không | O(1) |
| IdentityHashMap | Không đảm bảo | Cho một null key | Không | O(1) |
| WeakHashMap | Không đảm bảo | Cho một null key | Không | O(1) |

**Khi phỏng vấn, trả lời gọn như sau:** *"IdentityHashMap so key bằng `==`, dùng khi quan tâm danh tính object như theo dõi object đã thăm trong serialization. WeakHashMap giữ key bằng weak reference, entry tự mất khi key không còn ai tham chiếu, hợp để gắn metadata vào object, không hợp làm cache vì phụ thuộc GC và dễ leak nếu value tham chiếu ngược key. EnumMap là mảng theo ordinal, EnumSet là bit vector, nên khi key là enum thì luôn dùng chúng."*

---

## Phần 12: Concurrent collections (tổng quan)

Chi tiết nằm ở phần concurrency; ở đây chỉ cần nắm đủ để so sánh với collection thường.

### 12.1 ConcurrentHashMap

**Java 7** chia map thành các **Segment** (mặc định 16), mỗi segment là một bảng băm nhỏ có khóa riêng (`ReentrantLock`). Hai thread ghi vào hai segment khác nhau không chặn nhau, nên tối đa 16 thread ghi song song.

**Java 8+** bỏ segment, chuyển sang khóa chi tiết hơn nữa:
1. Cấu trúc table giống HashMap (mảng bucket, list, cũng treeify).
2. Khi bucket **trống**, chèn node bằng **CAS** (Compare-And-Swap: một lệnh CPU nguyên tử "nếu giá trị hiện tại vẫn là X thì đổi thành Y", không cần khóa).
3. Khi bucket **đã có node**, khóa bằng `synchronized` trên **node đầu của bucket đó**. Hai thread ghi vào hai bucket khác nhau không chặn nhau.
4. **`get` không khóa**, dùng đọc `volatile` để luôn thấy dữ liệu mới nhất.
5. Resize có thể được **nhiều thread cùng làm**: mỗi thread nhận chuyển một đoạn bucket; bucket đã chuyển được đánh dấu bằng `ForwardingNode`.
6. `size()` chỉ là **ước lượng** khi đang có cập nhật đồng thời (đếm bằng `CounterCell`, giống `LongAdder`); `mappingCount()` trả về `long` cho map rất lớn.
7. Các thao tác nguyên tử: `putIfAbsent`, `computeIfAbsent`, `merge`, `compute`.

#### Bẫy: dùng ConcurrentHashMap nhưng vẫn race condition

```java
// SAI: kiểm tra rồi hành động (check-then-act) qua HAI lời gọi riêng, không nguyên tử
if (!chm.containsKey(k)) chm.put(k, v);
// Giữa containsKey và put, thread khác có thể đã put k → bị ghi đè

// ĐÚNG: dùng thao tác nguyên tử có sẵn
chm.putIfAbsent(k, v);
chm.merge(word, 1L, Long::sum); // đếm đồng thời chính xác
```

Mỗi method riêng lẻ của ConcurrentHashMap là thread-safe, nhưng **ghép hai method** lại thì không. Phải dùng các method nguyên tử gộp sẵn.

### 12.2 Collections.synchronizedList/Map

Bọc collection thường bằng một **khóa duy nhất** (mutex) cho mọi thao tác. Mỗi method đơn lẻ an toàn, nhưng **duyệt phải tự khóa**: Javadoc yêu cầu viết `synchronized (list) { for (...) { ... } }`, nếu không vẫn có thể gặp CME khi thread khác sửa trong lúc duyệt.

> 💡 **Liên hệ .NET**: `ConcurrentHashMap` tương ứng `ConcurrentDictionary`; `computeIfAbsent` tương đương `GetOrAdd`.

**Khi phỏng vấn, trả lời gọn như sau:** *"ConcurrentHashMap Java 8 dùng CAS khi bucket trống và synchronized trên node đầu khi có collision, get không khóa, resize nhiều thread cùng làm, size chỉ là ước lượng. Bẫy hay gặp là check-then-act bằng containsKey rồi put, phải dùng putIfAbsent, computeIfAbsent hay merge. synchronizedMap/List chỉ có một khóa và khi duyệt phải tự synchronized."*

---

## Phần 13: Big-O tổng hợp và chọn collection

### 13.1 Bảng Big-O

| Collection | add | remove | get/contains | Ghi chú |
|---|---|---|---|---|
| ArrayList | O(1)* | O(n) | get O(1), contains O(n) | *amortized |
| LinkedList | O(1) ở đầu/cuối | O(1) ở đầu/cuối, O(n) ở giữa | O(n) | |
| ArrayDeque | O(1)* | O(1) ở đầu/cuối | contains O(n) | |
| HashSet/HashMap | O(1) trung bình | O(1) trung bình | O(1) trung bình | Worst case O(log n) sau treeify (O(n) trước Java 8) |
| LinkedHashMap | O(1) | O(1) | O(1) | |
| TreeSet/TreeMap | O(log n) | O(log n) | O(log n) | |
| PriorityQueue | O(log n) | poll O(log n), remove(o) O(n) | peek O(1), contains O(n) | |
| CopyOnWriteArrayList | O(n) | O(n) | get O(1) | |
| ConcurrentSkipListMap | O(log n) | O(log n) | O(log n) | |
| EnumMap | O(1) | O(1) | O(1) | |

### 13.2 Cây quyết định chọn collection

```
Cần key → value?
 ├─ Có → Cần thứ tự sắp xếp/range query? → TreeMap (đồng thời: ConcurrentSkipListMap)
 │       Cần thứ tự chèn / LRU? → LinkedHashMap
 │       Key là enum? → EnumMap
 │       Đa luồng? → ConcurrentHashMap
 │       Còn lại → HashMap
 └─ Không → Cần duy nhất?
           ├─ Có → Sắp xếp? TreeSet | Thứ tự chèn? LinkedHashSet | Enum? EnumSet | HashSet
           └─ Không → FIFO/LIFO? ArrayDeque | Ưu tiên? PriorityQueue | Index? ArrayList
```

Cách dùng cây: tự hỏi lần lượt. Câu đầu tiên là "tôi tra cứu theo key hay chỉ lưu một nhóm phần tử?". Nếu theo key, câu tiếp theo là về thứ tự và đa luồng. Nếu chỉ là nhóm phần tử, câu tiếp theo là "có cần loại trùng không", rồi "lấy ra theo quy tắc nào". Trong đa số trường hợp, câu trả lời rơi vào ba lựa chọn mặc định: **ArrayList, HashMap, HashSet**.

> ⚠️ Big-O chỉ là điểm khởi đầu. Hằng số, cache locality và boxing có thể đảo ngược kết luận (như ArrayList và LinkedList ở Phần 2.3). Với code nhạy hiệu năng, hãy đo bằng **JMH** (Java Microbenchmark Harness) thay vì đoán.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mặc định tôi dùng ArrayList, HashMap, HashSet. Cần sắp xếp hoặc range query thì TreeMap/TreeSet, cần thứ tự chèn hay LRU thì LinkedHashMap, key là enum thì EnumMap/EnumSet, cần stack hay queue thì ArrayDeque, cần ưu tiên thì PriorityQueue, đa luồng thì ConcurrentHashMap. Với code nhạy hiệu năng tôi đo bằng JMH chứ không chỉ dựa vào Big-O."*

---

## Góc nhìn từ .NET

Hầu hết collection của Java đều có "anh em" bên .NET, nên phần khó không phải là học khái niệm mới mà là **tránh nhầm tên và hành vi**. Những khác biệt quan trọng nhất:

**1. Tên gọi bị "đảo".** `List` trong Java là **interface** (tương đương `IList<T>`), còn class bạn dùng hằng ngày là `ArrayList` (tương đương `List<T>` của .NET). `ArrayList` của Java là generic, hoàn toàn khác `ArrayList` non-generic cũ của .NET.

**2. Tra key không tồn tại.** `map.get(missing)` của Java trả `null`, không ném lỗi. Indexer `dict[missing]` của C# ném `KeyNotFoundException`. Vì vậy trong Java, `null` từ `get` có thể nghĩa là "không có key" hoặc "value là null" (với HashMap), và kết hợp với unboxing sẽ ra NPE (`int c = map.get(k)`).

**3. Không có custom equality comparer cho HashMap.** C# có `new Dictionary<string, int>(StringComparer.OrdinalIgnoreCase)`. HashMap của Java luôn dùng `equals`/`hashCode` của chính key. Muốn so sánh khác đi, bạn phải bọc key trong class khác, chuẩn hóa key, hoặc dùng `TreeMap` với Comparator (xem Q27).

**4. Generic không chứa được primitive.** `List<int>` của C# lưu các số liền nhau, không boxing. `List<Integer>` của Java là danh sách các object, tốn bộ nhớ và gây boxing. Với dữ liệu số lớn, dùng mảng `int[]`, `IntStream`, hoặc thư viện như Eclipse Collections, fastutil.

**5. Sort stable.** `Collections.sort` của Java (TimSort) là stable; `List<T>.Sort` của .NET (introsort) không stable, chỉ LINQ `OrderBy` mới stable.

| Java | .NET | Khác biệt dễ nhầm |
|---|---|---|
| `ArrayList<E>` | `List<T>` | `List` trong Java là **interface**; `ArrayList` của Java khác `ArrayList` non-generic cũ của .NET |
| `List<E>` (interface) | `IList<T>` | |
| `Collection<E>` | `ICollection<T>` | |
| `Iterable<E>` / `Iterator<E>` | `IEnumerable<T>` / `IEnumerator<T>` | Java không có `yield return`; `Iterator` có thêm `remove()` |
| `HashMap<K,V>` | `Dictionary<TKey,TValue>` | `map.get(missing)` trả `null`, còn indexer C# ném `KeyNotFoundException` (dùng `TryGetValue`). HashMap cho null key, Dictionary thì không |
| `LinkedHashMap` | Không có sẵn từ đầu (có `OrderedDictionary` non-generic; .NET 9 có `OrderedDictionary<TKey,TValue>`) | |
| `TreeMap` | `SortedDictionary<TKey,TValue>` | `SortedList` của .NET là mảng sắp xếp, không phải cây |
| `HashSet<E>` | `HashSet<T>` | |
| `TreeSet<E>` | `SortedSet<T>` | |
| `ArrayDeque` | `Queue<T>` + `Stack<T>` | Java khuyên không dùng class `Stack` |
| `PriorityQueue<E>` | `PriorityQueue<TElement,TPriority>` (.NET 6) | .NET tách priority thành tham số riêng |
| `ConcurrentHashMap` | `ConcurrentDictionary` | `computeIfAbsent` tương đương `GetOrAdd` |
| `List.of`, `List.copyOf` | `ImmutableList.Create`, `ToImmutableList()`, `ReadOnlyCollection` | `Collections.unmodifiableList` tương đương `AsReadOnly()` (đều là view) |
| `Comparable<T>` / `Comparator<T>` | `IComparable<T>` / `IComparer<T>` | |
| `equals`/`hashCode` | `Equals`/`GetHashCode` + `IEqualityComparer<T>` | HashMap của Java **không nhận custom equality comparer** (phải bọc key hoặc dùng TreeMap với Comparator) |
| CME khi sửa trong for-each | `InvalidOperationException: Collection was modified` | Cùng khái niệm (`modCount` của Java, `_version` của .NET) |
| `Collections.sort` (TimSort, stable) | `List.Sort` (introsort, **không stable**) | LINQ `OrderBy` mới stable |
| Generic không chứa primitive, phải boxing | `List<int>` không boxing | Dùng `int[]`, `IntStream`, hoặc thư viện như Eclipse Collections/fastutil |

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. ArrayList khác LinkedList thế nào? Khi nào dùng LinkedList?**
<details><summary>Đáp án</summary>

ArrayList là mảng động: get O(1), add cuối amortized O(1), chèn/xóa ở giữa O(n). LinkedList là danh sách liên kết đôi: get O(n), thêm/xóa ở hai đầu O(1). Thực tế gần như luôn dùng ArrayList.

Giải thích: ArrayList thắng nhờ cache locality (mảng liền nhau) và tốn ít bộ nhớ hơn nhiều (LinkedList tốn khoảng 24 byte trở lên cho mỗi Node). Ngay cả chèn giữa, LinkedList phải đi qua từng node để tìm vị trí, thường chậm hơn việc ArrayList dịch một khối bộ nhớ. Cần queue/deque thì dùng ArrayDeque. LinkedList chỉ có lợi khi chèn/xóa nhiều qua một `ListIterator` đang đứng đúng vị trí. Xem Phần 2.

**Điểm cộng**: nhắc ArrayList tăng 1,5 lần, cấp phát lười 10 phần tử ở lần add đầu, marker interface `RandomAccess`, và nói rằng bạn sẽ đo bằng JMH thay vì tin Big-O lý thuyết.

</details>

**Q2. HashMap hoạt động thế nào?**
<details><summary>Đáp án</summary>

HashMap là mảng bucket (capacity lũy thừa 2, mặc định 16); key được băm ra vị trí bucket, va chạm thì xâu thành list, list dài thì chuyển thành cây đỏ đen, đầy quá 75% thì resize gấp đôi.

Giải thích luồng `put`: tính `hash = h ^ (h >>> 16)` để trộn bit cao xuống, lấy index = `(n-1) & hash`. Bucket trống thì tạo node. Bucket có node thì so hash rồi `equals` để ghi đè, hoặc nối node mới vào đuôi list. Bucket từ 8 node và table từ 64 bucket thì chuyển sang red-black tree. Khi `size > capacity × 0,75` thì resize gấp đôi, mỗi node ở lại index cũ hoặc chuyển sang index + oldCap. Xem Phần 3.

**Điểm cộng**: giải thích vì sao XOR 16 bit cao, vì sao lũy thừa 2, vì sao ngưỡng 8 (phân phối Poisson), vì sao cần `MIN_TREEIFY_CAPACITY` 64, và chuyện Java 7 chèn đầu list gây vòng lặp vô hạn khi resize đồng thời.

</details>

**Q3. HashMap vs Hashtable vs ConcurrentHashMap?**
<details><summary>Đáp án</summary>

HashMap không thread-safe và nhanh nhất cho một thread; Hashtable thread-safe bằng cách `synchronized` mọi method (legacy, không dùng); ConcurrentHashMap thread-safe với khóa chi tiết, là lựa chọn cho đa luồng.

Giải thích chi tiết:

| | HashMap | Hashtable | ConcurrentHashMap |
|---|---|---|---|
| Thread-safe | Không | Có, `synchronized` mọi method | Có, CAS + khóa theo từng bucket |
| Null | Một null key, nhiều null value | Không cho | Không cho |
| Iterator | Fail-fast | `Enumeration` (không fail-fast) + `Iterator` fail-fast | Weakly consistent |
| Hiệu năng | Nhanh nhất khi một thread | Kém khi nhiều thread tranh chấp | Tốt khi đồng thời |

**Điểm cộng**: giải thích lý do CHM cấm null (mơ hồ giữa "không có key" và "value null" trong môi trường đồng thời, xem Q16).

</details>

**Q4. HashSet đảm bảo phần tử duy nhất bằng cách nào?**
<details><summary>Đáp án</summary>

HashSet bọc một `HashMap<E, Object>`: mỗi phần tử là một key, nên tính duy nhất dựa trên `hashCode()` + `equals()` của phần tử.

Giải thích: `add(e)` thực chất là `map.put(e, PRESENT) == null`, với `PRESENT` là một object hằng dùng chung. Vì vậy phần tử phải cài đặt đúng contract equals/hashCode, và không được đổi state ảnh hưởng tới hashCode khi đang nằm trong set (nếu không sẽ "lạc bucket"). Xem Phần 6.

**Điểm cộng**: nhắc TreeSet thì khác, xác định trùng bằng `compare`, không bằng `equals`.

</details>

**Q5. Comparable và Comparator khác gì nhau?**
<details><summary>Đáp án</summary>

Comparable là thứ tự tự nhiên cài bên trong class (`compareTo`), mỗi class một cái; Comparator là chiến lược so sánh đặt bên ngoài (`compare`), có bao nhiêu cũng được.

Giải thích: Comparable dùng khi class có một thứ tự hiển nhiên (`String`, `LocalDate`). Comparator dùng khi cần nhiều cách sắp xếp hoặc khi không sửa được class. Java 8 có các factory `comparing`, `thenComparing`, `reversed`, `nullsFirst` để nối gọn. Xem Phần 7.

**Điểm cộng**: nhắc tính nhất quán với equals (TreeSet/TreeMap dùng compare để xác định trùng), và không dùng `a - b` vì tràn số.

</details>

**Q6. ConcurrentModificationException là gì? Làm sao tránh?**
<details><summary>Đáp án</summary>

Đó là exception mà iterator fail-fast ném ra khi phát hiện collection bị thay đổi cấu trúc mà không qua chính iterator đó. Nó xảy ra cả trong **một thread**, khi sửa list trong vòng for-each.

Giải thích: collection có `modCount` tăng mỗi lần thêm/xóa; iterator nhớ `expectedModCount` và kiểm tra ở mỗi `next()`. Cách tránh: dùng `Iterator.remove()`, `removeIf`, duyệt index từ cuối về, gom phần tử cần xóa rồi `removeAll`, hoặc dùng concurrent collection nếu nhiều thread. Xem Phần 9.

**Điểm cộng**: nhắc trường hợp xóa phần tử kế cuối không ném CME mà âm thầm bỏ sót phần tử cuối; và fail-fast chỉ là best effort.

</details>

**Q7. `List.of()` khác `Arrays.asList()` và `Collections.unmodifiableList()` thế nào?**
<details><summary>Đáp án</summary>

`List.of` là immutable thật và không cho null; `Arrays.asList` là list kích thước cố định ghi xuyên xuống mảng; `Collections.unmodifiableList` là view chỉ đọc nhìn xuyên xuống list gốc.

Giải thích:
- `Arrays.asList`: `set` được và ghi xuyên vào mảng gốc; không `add`/`remove`; cho null.
- `Collections.unmodifiableList`: không sửa được qua view, nhưng list gốc đổi thì view đổi theo; cho null.
- `List.of`: không ai sửa được; không cho null, kể cả `contains(null)` cũng ném NPE.

Xem Phần 10.

**Điểm cộng**: nhắc thêm `List.copyOf` (Java 10) và `Stream.toList()` (Java 16, cho null).

</details>

**Q8. Khi nào dùng TreeMap thay HashMap?**
<details><summary>Đáp án</summary>

Khi cần key được sắp xếp, hoặc cần truy vấn theo khoảng và lân cận.

Giải thích: TreeMap có `floorKey`, `ceilingEntry`, `subMap`, `headMap`, `firstKey`... mà HashMap không có. Ví dụ: bảng bậc thuế, xếp loại điểm, consistent hashing ring. Đổi lại thao tác là O(log n) thay vì O(1), và key phải Comparable hoặc có Comparator. Xem Phần 5.

**Điểm cộng**: nhắc bản đa luồng là `ConcurrentSkipListMap`, và Comparator phải nhất quán với equals.

</details>

**Q9. ArrayDeque có ưu điểm gì so với Stack và LinkedList?**
<details><summary>Đáp án</summary>

ArrayDeque là mảng vòng, thêm/lấy ở hai đầu amortized O(1), nhanh hơn cả Stack lẫn LinkedList.

Giải thích: `Stack` kế thừa `Vector` (mọi method synchronized, legacy) và còn để lộ các method truy cập theo index, phá vỡ ý nghĩa của stack. `LinkedList` tốn bộ nhớ cho mỗi node và cache locality kém. Nhược điểm của ArrayDeque: không cho null, không thread-safe. Xem Phần 8.2.

**Điểm cộng**: trích Javadoc "likely to be faster than Stack when used as a stack, and faster than LinkedList when used as a queue".

</details>

**Q10. PriorityQueue duyệt bằng iterator có theo thứ tự không?**
<details><summary>Đáp án</summary>

Không. Iterator duyệt mảng heap theo thứ tự lưu trữ, không theo thứ tự ưu tiên.

Giải thích: binary heap chỉ đảm bảo cha nhỏ hơn hoặc bằng con, không đảm bảo các phần tử cùng tầng được sắp xếp. Chỉ `poll()` liên tục mới cho đúng thứ tự. Muốn danh sách đã sắp xếp: copy ra list rồi sort, hoặc poll hết. Xem Phần 8.3.

**Điểm cộng**: nêu độ phức tạp: offer/poll O(log n), peek O(1), contains/remove(Object) O(n).

</details>

### Trung cấp

**Q11. Tại sao capacity của HashMap luôn là lũy thừa của 2?**
<details><summary>Đáp án</summary>

Để tính index bằng phép AND thay cho phép chia, và để resize không phải tính lại hash.

Giải thích:
1. Khi n là lũy thừa 2, `(n - 1) & hash` tương đương `hash mod n` (với hash không âm) nhưng nhanh hơn.
2. Khi resize gấp đôi, node chỉ ở lại index cũ `j` hoặc chuyển sang `j + oldCap`, tùy bit `hash & oldCap`, không cần tính lại và giữ nguyên thứ tự.

Đổi lại, index chỉ dùng các bit thấp của hash, nên cần hàm `hash()` trộn bit cao xuống. Truyền `new HashMap<>(17)` sẽ được capacity 32. Xem Phần 3.3.

**Điểm cộng**: nhắc `tableSizeFor` làm tròn lên lũy thừa 2.

</details>

**Q12. Treeify trong HashMap Java 8 là gì? Vì sao ngưỡng là 8 và cần capacity ≥ 64?**
<details><summary>Đáp án</summary>

Treeify là chuyển một bucket từ linked list sang red-black tree khi nó có khoảng 8 node trở lên, để worst case tra cứu từ O(n) xuống O(log n).

Giải thích: ngưỡng 8 vì với hash ngẫu nhiên và load factor 0,75, xác suất một bucket có 8 phần tử theo phân phối Poisson chỉ khoảng 6×10⁻⁸; gặp trường hợp này là dấu hiệu hashCode tệ hoặc bị tấn công. Nếu table nhỏ hơn 64 thì resize thay vì treeify, vì table nhỏ thì collision nhiều là bình thường và mở rộng hiệu quả hơn. Cây quay về list khi còn ≤ 6 node; khoảng trễ giữa 6 và 8 tránh việc chuyển đổi qua lại liên tục. Xem Phần 3.6.

**Điểm cộng**: liên hệ tấn công hash flooding DoS (CVE-2011-4858 với Tomcat); nhắc key implement Comparable giúp cây hoạt động tốt khi trùng hash.

</details>

**Q13. Chuyện gì xảy ra nếu dùng object mutable làm key HashMap rồi thay đổi nó?**
<details><summary>Đáp án</summary>

hashCode đổi nên `get` tìm ở bucket khác và trả `null`; entry vẫn nằm trong map nhưng không lấy ra được bằng key, gây memory leak và bug logic.

Giải thích: entry được đặt vào bucket theo hash lúc `put`. Sau khi key đổi, hash mới trỏ tới bucket khác, nên `get`, `containsKey`, `remove` đều không tìm thấy; chỉ duyệt mới thấy entry. Key phải immutable, hoặc ít nhất các field tham gia hashCode/equals không được đổi. Xem Phần 3.9.

**Điểm cộng**: đề xuất dùng record với field bất biến hoặc String làm key.

</details>

**Q14. Implement LRU cache trong Java.**
<details><summary>Đáp án</summary>

Cách nhanh: `LinkedHashMap` với `accessOrder = true` và override `removeEldestEntry` trả `size() > max`. Cách tự cài: HashMap kết hợp danh sách liên kết đôi, get/put đều O(1).

Giải thích cách tự cài: dùng `HashMap<K, Node>` để tra node trong O(1), và một danh sách liên kết đôi có node giả head/tail để giữ thứ tự dùng. `get`: tra map, chuyển node về đầu danh sách. `put`: nếu có thì cập nhật và chuyển về đầu; nếu chưa có thì thêm node vào đầu, và nếu vượt dung lượng thì xóa node cuối (cũng xóa khỏi map). Xem Phần 4.

Đa luồng: bọc synchronized (mọi get cũng phải khóa vì get đổi thứ tự) hoặc dùng Caffeine.

**Điểm cộng**: nêu nhược điểm của LRU là "scan pollution" (một lần quét dữ liệu lớn đẩy hết dữ liệu nóng ra khỏi cache), và đó là lý do Caffeine dùng W-TinyLFU.

</details>

**Q15. Fail-fast và fail-safe iterator khác nhau thế nào?**
<details><summary>Đáp án</summary>

Fail-fast ném CME khi phát hiện collection bị sửa trong lúc duyệt; fail-safe không ném, mà duyệt trên snapshot hoặc chấp nhận nhất quán yếu.

Giải thích: fail-fast (ArrayList, HashMap) kiểm tra `modCount`, chỉ là best effort. Fail-safe có hai kiểu: (a) snapshot, như CopyOnWriteArrayList duyệt bản sao mảng, không thấy thay đổi mới; (b) weakly consistent, như ConcurrentHashMap không ném CME và có thể thấy một phần thay đổi. Fail-safe trả giá bằng bộ nhớ (copy-on-write) hoặc tính nhất quán yếu. Xem Phần 9.4.

**Điểm cộng**: nhắc "fail-safe" không phải thuật ngữ của Javadoc; Javadoc dùng "snapshot" và "weakly consistent".

</details>

**Q16. Vì sao ConcurrentHashMap không cho phép null?**
<details><summary>Đáp án</summary>

Để loại bỏ sự mơ hồ: trong map đồng thời, `get(k)` trả `null` không phân biệt được "không có key" hay "value là null".

Giải thích: với HashMap đơn luồng, bạn có thể gọi thêm `containsKey` để phân biệt. Nhưng với CHM, giữa hai lời gọi đó thread khác có thể sửa map, nên không có cách nào phân biệt đúng đắn một cách nguyên tử. Doug Lea chọn cấm null để loại bỏ hẳn vấn đề; điều này cũng cho phép cài đặt nội bộ dùng null làm tín hiệu "không có". Xem Phần 3.7.

**Điểm cộng**: nhắc Hashtable cũng cấm null, còn HashMap cho một null key ở bucket 0.

</details>

**Q17. Sắp xếp danh sách Employee theo phòng ban tăng, lương giảm, tên tăng.**
<details><summary>Đáp án</summary>

```java
list.sort(Comparator.comparing(Employee::dept)
        .thenComparing(Comparator.comparingInt(Employee::salary).reversed())
        .thenComparing(Employee::name));
```

Giải thích: `.reversed()` đảo ngược **toàn bộ** comparator đã nối trước nó, nên phải bọc riêng phần lương thành một comparator con rồi mới `reversed()`, như trên. Một cách khác là `.thenComparing(Employee::salary, Comparator.reverseOrder())`. Sort của Java là stable (TimSort). Xem Phần 7.2.

**Điểm cộng**: dùng `comparingInt` để tránh boxing, và nhắc bẫy `.reversed()` sau lambda không có kiểu tường minh sẽ lỗi suy luận kiểu.

</details>

**Q18. `Collectors.toList()` khác `Stream.toList()` thế nào?**
<details><summary>Đáp án</summary>

`Stream.toList()` (Java 16) trả list **unmodifiable** và cho phép null; `Collectors.toList()` không đặc tả kiểu hay khả năng sửa, thực tế trả `ArrayList` sửa được.

Giải thích: ngoài ra còn `Collectors.toUnmodifiableList()` (Java 10): unmodifiable và **không** cho null. Đổi code từ `collect(Collectors.toList())` sang `.toList()` có thể làm vỡ đoạn code nào đó gọi `add` lên kết quả, gây `UnsupportedOperationException`. Xem Phần 10.3.

**Điểm cộng**: nói rằng khi refactor sang `.toList()` bạn sẽ tìm các chỗ sửa kết quả trước.

</details>

**Q19. WeakHashMap dùng để làm gì? Có nên dùng làm cache?**
<details><summary>Đáp án</summary>

WeakHashMap giữ key bằng weak reference, entry tự bị xóa khi key không còn strong reference nào; dùng để gắn metadata vào object mà không kéo dài vòng đời của object đó. Không nên dùng làm cache thông thường.

Giải thích: entry bị xóa theo GC chứ không theo dung lượng, LRU hay TTL; key là String literal không bao giờ bị thu hồi (do String pool giữ); value tham chiếu ngược tới key gây leak. Cache nên dùng Caffeine. Xem Phần 11.2.

**Điểm cộng**: phân biệt WeakReference (bị thu hồi ngay khi không còn strong ref) với SoftReference (chỉ bị thu hồi khi thiếu bộ nhớ).

</details>

**Q20. Duyệt và sửa `Collections.synchronizedList` từ nhiều thread có an toàn không?**
<details><summary>Đáp án</summary>

Không hoàn toàn. Từng method riêng lẻ an toàn, nhưng duyệt bằng iterator và các thao tác ghép (check-then-act) thì không nguyên tử.

Giải thích: Javadoc yêu cầu tự viết `synchronized (list) { for (...) }` khi duyệt, nếu không vẫn có thể gặp CME. Các thao tác như "nếu chưa có thì thêm" cũng phải tự khóa. Nếu đọc nhiều ghi ít, dùng CopyOnWriteArrayList. Xem Phần 12.2.

**Điểm cộng**: chỉ ra rằng synchronizedList dùng chính object list làm khóa, nên khóa ngoài bằng `synchronized (list)` mới phối hợp được với các method bên trong.

</details>

### Senior

**Q21. Bạn gặp HashMap có hiệu năng rất tệ trên production (CPU cao ở `HashMap.get`). Điều tra thế nào?**
<details><summary>Đáp án</summary>

Lấy thread dump và profile để xác định nguyên nhân, thường là hashCode tệ, HashMap bị dùng chung giữa nhiều thread, hoặc `equals` quá đắt.

Giải thích các nguyên nhân khả dĩ:
1. **hashCode tệ** (trả hằng số, hoặc chỉ dựa trên một field ít giá trị) làm mọi key dồn vào một bucket. Java 8+ treeify giảm thiểu, nhưng nếu key không Comparable thì cây vẫn kém.
2. **HashMap dùng chung nhiều thread**: Java 7 có thể vòng lặp vô hạn (CPU 100%, thread kẹt ở `HashMap.get`/`transfer`); Java 8 có thể hỏng cấu trúc.
3. **Map khổng lồ bị xóa gần hết** nhưng duyệt vẫn chậm vì table không co lại.
4. **`equals` tốn kém** (so sánh sâu).

Cách điều tra: lấy thread dump (`jstack`) nhiều lần để thấy stack kẹt tại `HashMap.getNode`/`TreeNode.find`; heap dump để xem phân bố bucket; JFR hoặc async-profiler. Khắc phục: sửa hashCode, dùng ConcurrentHashMap, khởi tạo đúng capacity.

**Điểm cộng**: trình bày theo thứ tự "thu thập bằng chứng trước, giả thuyết sau", và nhắc việc lấy nhiều thread dump cách nhau vài giây để phân biệt thread kẹt với thread chỉ tình cờ đang chạy.

</details>

**Q22. ConcurrentHashMap Java 7 và Java 8 khác nhau thế nào?**
<details><summary>Đáp án</summary>

Java 7 chia map thành các Segment có khóa riêng; Java 8 bỏ segment, dùng CAS cho bucket trống và `synchronized` trên node đầu của từng bucket.

Giải thích:
- **Java 7**: mảng `Segment` (kế thừa `ReentrantLock`), mỗi segment là một bảng băm nhỏ; `concurrencyLevel` mặc định 16, tức tối đa 16 thread ghi song song; `size()` thử đếm không khóa vài lần, không được thì khóa tất cả segment.
- **Java 8**: bỏ segment (class `Segment` chỉ giữ lại để tương thích serialization); table node giống HashMap; chèn vào bucket trống bằng CAS; bucket có node thì `synchronized` trên node đầu; `get` không khóa (đọc volatile); resize nhiều thread cùng làm (`ForwardingNode`); size đếm bằng `baseCount` + `CounterCell[]` (giống LongAdder); thêm `computeIfAbsent`, `merge` và các thao tác hàng loạt song song (`forEach(parallelismThreshold, ...)`, `reduce`, `search`).

Xem Phần 12.1.

**Điểm cộng**: giải thích vì sao khóa theo bucket tốt hơn: mức độ song song tăng theo số bucket thay vì cố định 16.

</details>

**Q23. Tại sao Set.of()/Map.of() có thứ tự duyệt thay đổi giữa các lần chạy?**
<details><summary>Đáp án</summary>

Vì cài đặt cố ý dùng một giá trị `SALT` ngẫu nhiên khởi tạo khi JVM start để tính vị trí phần tử, nhằm ngăn developer phụ thuộc vào thứ tự không được đặc tả.

Giải thích: cài đặt nằm trong `ImmutableCollections.SetN/MapN`. Bài học lịch sử: khi Java 8 đổi cài đặt HashMap, thứ tự duyệt thay đổi và làm vỡ test của rất nhiều dự án vốn vô tình phụ thuộc vào thứ tự cũ. Ngẫu nhiên hóa ngay từ đầu khiến lỗi kiểu này lộ ra sớm. Cần thứ tự thì dùng `LinkedHashSet`, `List` hoặc `TreeSet`. Xem Phần 10.4.

**Điểm cộng**: liên hệ tới nguyên tắc "đừng phụ thuộc vào hành vi không được đặc tả", ví dụ thứ tự field khi serialize JSON từ HashMap.

</details>

**Q24. Thiết kế cấu trúc dữ liệu cho leaderboard: cập nhật điểm người chơi và lấy top 10 liên tục, đa luồng.**
<details><summary>Đáp án</summary>

Kết hợp một `ConcurrentHashMap` để tra điểm hiện tại với một `ConcurrentSkipListSet` sắp xếp theo điểm; ở quy mô phân tán thì dùng Redis Sorted Set.

Giải thích hướng tiếp cận:
- `ConcurrentHashMap<PlayerId, Score>` để tra điểm hiện tại của người chơi.
- `ConcurrentSkipListSet<Entry(score, playerId)>` sắp xếp theo điểm giảm dần, phân xử hòa theo playerId (Comparator **phải** nhất quán với equals, nếu không hai người cùng điểm sẽ bị nuốt mất một). Cập nhật điểm: xóa entry cũ rồi thêm entry mới. Hai bước này không nguyên tử, nên hoặc khóa theo từng người chơi (striped lock), hoặc chấp nhận nhất quán yếu.
- Lấy top 10: duyệt 10 phần tử đầu, O(log n + 10).
- Quy mô lớn hoặc phân tán: Redis Sorted Set (`ZADD`, `ZREVRANGE`).

**Điểm cộng**: nêu đánh đổi giữa tính nhất quán và throughput; nếu chỉ cần top-K gần đúng thì có thể chụp snapshot định kỳ.

</details>

**Q25. Một API trả `List` nội bộ của entity ra ngoài. Rủi ro và cách thiết kế?**
<details><summary>Đáp án</summary>

Rủi ro là người gọi sửa list và phá vỡ invariant của entity; cách thiết kế là trả view chỉ đọc hoặc bản copy, và cung cấp method nghiệp vụ để sửa.

Giải thích rủi ro: người gọi thêm `OrderLine` mà không qua logic cập nhật tổng tiền. Với JPA, collection thực chất là `PersistentBag`; nếu ai đó gán một collection mới thay vì sửa collection cũ, có thể gặp lỗi orphanRemoval: "A collection with cascade=all-delete-orphan was no longer referenced by the owning entity instance".

Thiết kế: trả `Collections.unmodifiableList(items)` (view, rẻ) hoặc `List.copyOf(items)` (snapshot); cung cấp method nghiệp vụ `addLine(...)`/`removeLine(...)` để bảo vệ invariant; với JPA thì giữ nguyên instance collection, chỉ sửa nội dung.

**Điểm cộng**: liên hệ với encapsulation và aggregate root trong DDD.

</details>

**Q26. Vì sao `HashMap.newHashMap(n)` được thêm ở Java 19? Lỗi phổ biến trước đó là gì?**
<details><summary>Đáp án</summary>

Vì rất nhiều người viết `new HashMap<>(n)` với ý "chứa n phần tử", nhưng tham số là **capacity**, nên map vẫn resize khi vượt 0,75n phần tử.

Giải thích: ví dụ `new HashMap<>(100)` có capacity 128, threshold 96, nên phần tử thứ 97 vẫn gây resize. Java 19 (JDK-8186958) thêm `HashMap.newHashMap`, `LinkedHashMap.newLinkedHashMap`, `HashSet.newHashSet`..., nhận **số phần tử dự kiến** và tự tính capacity = ceil(n / 0,75). Xem Phần 3.5.

**Điểm cộng**: nhắc trước Java 19 có thể dùng `Maps.newHashMapWithExpectedSize` của Guava.

</details>

**Q27. Bạn cần một Map với key là String nhưng so sánh không phân biệt hoa thường. Làm thế nào?**
<details><summary>Đáp án</summary>

HashMap của Java không nhận custom equality comparer, nên phải dùng TreeMap với `String.CASE_INSENSITIVE_ORDER`, chuẩn hóa key, hoặc bọc key.

Giải thích ba lựa chọn (khác `Dictionary(StringComparer.OrdinalIgnoreCase)` của C#):
1. `new TreeMap<>(String.CASE_INSENSITIVE_ORDER)`: O(log n), đơn giản. Spring có `LinkedCaseInsensitiveMap` dùng cho HTTP header.
2. Chuẩn hóa key khi put/get: `key.toLowerCase(Locale.ROOT)`. Chú ý phải chỉ định Locale, nếu không sẽ dính bẫy chữ "I" tiếng Thổ Nhĩ Kỳ (ở locale Turkish, `"I".toLowerCase()` không ra `"i"`).
3. Bọc key trong một wrapper class có equals/hashCode không phân biệt hoa thường.

**Điểm cộng**: nhắc bẫy Turkish locale, đây là dấu hiệu bạn từng gặp lỗi thật.

</details>

**Q28. Comparator vi phạm contract gây lỗi gì trong production?**
<details><summary>Đáp án</summary>

TimSort có thể ném `IllegalArgumentException: Comparison method violates its general contract!`, và TreeSet/TreeMap có thể âm thầm "nuốt" phần tử.

Giải thích: lỗi TimSort thường không tái hiện được với dữ liệu nhỏ, vì nó chỉ lộ ra khi list có từ 32 phần tử trở lên và rơi vào nhánh merge. Nguyên nhân hay gặp: trả 1/-1 nhưng không bao giờ trả 0; so sánh double bằng phép trừ rồi ép kiểu int; dựa trên giá trị thay đổi trong lúc sort (thời gian hiện tại, số ngẫu nhiên); không bắc cầu khi xử lý null. Sửa bằng `Comparator.comparing*`, `Double.compare`, `nullsFirst`. Ngoài ra, Comparator không nhất quán với equals làm TreeSet/TreeMap nuốt phần tử (Phần 6.2).

**Điểm cộng**: giải thích vì sao lỗi chỉ lộ ra với list lớn (dưới 32 phần tử TimSort dùng binary insertion sort, không kiểm tra contract).

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"HashMap không thread-safe vì có thể vòng lặp vô hạn".**
   - (a) Sai hay gặp: chỉ nêu lý do vòng lặp vô hạn.
   - (b) Vì sao chưa đủ: vòng lặp vô hạn chỉ xảy ra ở Java 7 (do chèn đầu list khi resize).
   - (c) Đúng: nói rõ là Java 7; follow-up "Java 8 thì sao?" thì trả lời vẫn không an toàn: mất dữ liệu, size sai, không có visibility.

2. **"HashMap get luôn O(1)".**
   - (a) Sai hay gặp: khẳng định luôn O(1).
   - (b) Vì sao sai: đó chỉ là trung bình với hash phân tán tốt.
   - (c) Đúng: trung bình O(1); worst case O(log n) sau treeify (Java 8+), O(n) trước Java 8 hoặc khi bucket chưa đủ ngưỡng treeify.

3. **`new HashMap<>(100)` chứa được 100 phần tử không resize?**
   - (a) Sai hay gặp: "có".
   - (b) Vì sao sai: tham số là capacity, được làm tròn thành 128, threshold là 96.
   - (c) Đúng: resize khi vượt 96 phần tử; dùng `HashMap.newHashMap(100)` (Java 19+).

4. **`list.remove(1)` trên `List<Integer>`.**
   - (a) Sai hay gặp: nghĩ nó xóa phần tử có giá trị 1.
   - (b) Vì sao sai: overload `remove(int index)` được chọn vì không cần boxing.
   - (c) Đúng: nó xóa theo index; xóa theo giá trị phải viết `remove(Integer.valueOf(1))`.

5. **Xóa phần tử trong for-each luôn ném CME?**
   - (a) Sai hay gặp: "luôn ném".
   - (b) Vì sao sai: xóa phần tử kế cuối làm `hasNext()` trả false, vòng lặp kết thúc sớm, không ném gì.
   - (c) Đúng: nêu trường hợp đặc biệt và hậu quả là bỏ sót phần tử cuối.

6. **`Arrays.asList(int[])`.**
   - (a) Sai hay gặp: nghĩ nó trả `List<Integer>`.
   - (b) Vì sao sai: generic không chứa primitive, nên cả mảng `int[]` được coi là **một** phần tử.
   - (c) Đúng: nó trả `List<int[]>` một phần tử; dùng `Arrays.stream(arr).boxed().toList()` hoặc `IntStream`.

7. **`List.of(...).contains(null)`.**
   - (a) Sai hay gặp: nghĩ nó trả `false`.
   - (b) Vì sao sai: immutable collection của Java 9 từ chối null ở mọi nơi.
   - (c) Đúng: nó ném NPE.

8. **`Map.of` với key trùng.**
   - (a) Sai hay gặp: nghĩ key sau ghi đè key trước như `put`.
   - (b) Vì sao sai: factory method coi key trùng là lỗi lập trình.
   - (c) Đúng: ném `IllegalArgumentException`.

9. **TreeSet với Comparator chỉ so một field.**
   - (a) Sai hay gặp: nghĩ TreeSet dùng `equals` để loại trùng.
   - (b) Vì sao sai: TreeSet dùng `compare`; hai phần tử khác nhau nhưng `compare` trả 0 bị coi là trùng.
   - (c) Đúng: thêm tiêu chí phụ bằng `thenComparing` để Comparator nhất quán với equals.

10. **Sửa map bên trong `computeIfAbsent`.**
    - (a) Sai hay gặp: gọi `map.put` hoặc `computeIfAbsent` lồng nhau trên cùng map trong function (ví dụ memoization đệ quy).
    - (b) Vì sao sai: HashMap Java 9+ ném CME; CHM Java 8 có thể treo.
    - (c) Đúng: không sửa map trong function; tính giá trị trước rồi mới put.

11. **`ConcurrentHashMap.size()` chính xác?**
    - (a) Sai hay gặp: dùng `size()` để ra quyết định nghiệp vụ chính xác.
    - (b) Vì sao sai: khi đang có cập nhật đồng thời, `size()` chỉ là ước lượng.
    - (c) Đúng: nói rõ là ước lượng; dùng `mappingCount()` cho map lớn.

12. **Collection view và `subList`.**
    - (a) Sai hay gặp: coi `keySet()`, `values()`, `subList()` là bản copy.
    - (b) Vì sao sai: chúng là view phản ánh collection gốc; `subList` của ArrayList còn bị vô hiệu (CME) khi list gốc thay đổi cấu trúc.
    - (c) Đúng: muốn độc lập thì copy: `new ArrayList<>(list.subList(0, 10))`.

13. **"LinkedList nhanh hơn khi chèn".**
    - (a) Sai hay gặp: kết luận chỉ dựa vào Big-O.
    - (b) Vì sao sai: bỏ qua chi phí tìm vị trí và cache miss.
    - (c) Đúng: follow-up "bạn đã đo chưa?" thì trả lời bằng cache locality và đề xuất đo bằng JMH.

14. **Chuỗi câu hỏi đào sâu về HashMap.**
    - (a) Sai hay gặp: chỉ thuộc mô tả chung, bí khi bị hỏi chi tiết.
    - (b) Vì sao sai: interviewer senior luôn hỏi tiếp: "Nếu hashCode luôn trả 1 thì sao?", "Null key nằm ở đâu?", "Java 7 chèn đầu hay đuôi?", "Vì sao Java 8 đổi?".
    - (c) Đúng: hashCode trả 1 thì mọi key vào một bucket, treeify thành cây (O(log n) nếu key Comparable); null key ở bucket 0; Java 7 chèn đầu, Java 8 chèn đuôi để giữ thứ tự khi resize và tránh vòng lặp.

15. **`Collections.emptyList()` / `List.of()` rồi gọi `add`.**
    - (a) Sai hay gặp: method trả list rỗng, caller thêm phần tử vào kết quả.
    - (b) Vì sao sai: hai list này immutable, `add` ném UOE.
    - (c) Đúng: caller cần list sửa được thì tự tạo `new ArrayList<>(result)`; API nên ghi rõ kết quả có sửa được không.

---

## Bài tập thực hành

1. **HashMap bad hash**: tạo class key có `hashCode()` trả hằng số; put 100.000 phần tử, đo thời gian `get` so với hashCode tốt. Lặp lại khi key implement `Comparable` và khi không implement, quan sát khác biệt do treeify.
2. **Mutable key**: tái hiện entry "mồ côi" trong HashMap như Phần 3.9, sau đó viết lại bằng record immutable.
3. **LRU cache**: cài đặt LRU bằng `LinkedHashMap` và bằng HashMap + danh sách liên kết đôi tự viết; viết unit test cho cả hai. Bonus: phiên bản thread-safe.
4. **CME**: viết 4 cách xóa các số chẵn khỏi `ArrayList<Integer>` (cả sai lẫn đúng), quan sát CME và trường hợp không ném CME khi xóa phần tử kế cuối.
5. **Top-K**: dùng `PriorityQueue` tìm 10 từ xuất hiện nhiều nhất trong một file text lớn (kết hợp `HashMap.merge`). So sánh với cách sort toàn bộ.
6. **Benchmark JMH**: so sánh ArrayList và LinkedList cho: add cuối, get ngẫu nhiên, chèn giữa, duyệt. Ghi lại kết quả và giải thích bằng cache locality.

---

## Tài liệu tham khảo

- Java SE 21 API – package `java.util`: https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/package-summary.html
- Java SE 21 Documentation (mục Core Libraries → Collections): https://docs.oracle.com/en/java/javase/21/
- Mã nguồn OpenJDK (đọc `HashMap.java`, `ConcurrentHashMap.java`): https://github.com/openjdk/jdk
- JEP 269 (Convenience Factory Methods for Collections), JEP 431 (Sequenced Collections): https://openjdk.org/jeps/0
- Joshua Bloch – *Effective Java*, 3rd Edition
- Maurice Naftalin, Philip Wadler – *Java Generics and Collections*
- Caffeine cache: https://github.com/ben-manes/caffeine
