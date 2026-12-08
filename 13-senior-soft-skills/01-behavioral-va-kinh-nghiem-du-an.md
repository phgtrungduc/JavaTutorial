# 13. Behavioral, kể dự án & kỹ năng Senior

> Mức độ ưu tiên: ⭐⭐⭐: Thời gian ôn đề xuất: 3–4 giờ (chủ yếu là **tự viết ra** câu chuyện của mình)
> Ở vòng senior, phần này thường quyết định mức offer và level. Kỹ thuật tốt nhưng không kể được mình đã tạo ra tác động gì thì dễ bị xếp ở mức Mid.

## Mục lục
- [Checklist](#checklist-kiến-thức-cần-nắm)
- [1. Phương pháp STAR](#1-phương-pháp-star)
- [2. Giới thiệu bản thân & câu chuyện chuyển từ .NET sang Java](#2-giới-thiệu-bản-thân--câu-chuyện-chuyển-từ-net-sang-java)
- [3. Kể về dự án: khung trình bày kiến trúc](#3-kể-về-dự-án-khung-trình-bày-kiến-trúc)
- [4. Ngân hàng câu chuyện cần chuẩn bị](#4-ngân-hàng-câu-chuyện-cần-chuẩn-bị)
- [5. Câu hỏi behavioral thường gặp](#5-câu-hỏi-behavioral-thường-gặp)
- [6. Câu hỏi về leadership, mentoring, code review](#6-câu-hỏi-về-leadership-mentoring-code-review)
- [7. Câu hỏi nên hỏi ngược interviewer](#7-câu-hỏi-nên-hỏi-ngược-interviewer)
- [8. Deal lương & những điều nên tránh](#8-deal-lương--những-điều-nên-tránh)
- [Bài tập thực hành](#bài-tập-thực-hành)

## Checklist kiến thức cần nắm
- [ ] Có bài giới thiệu bản thân 90 giây (đã tập nói thành tiếng)
- [ ] Trả lời được câu "Vì sao chuyển từ .NET sang Java?" một cách tích cực
- [ ] Vẽ được kiến trúc dự án gần nhất trong 3 phút (service, DB, queue, cache, luồng chính)
- [ ] Có số liệu cho dự án: số user/TPS/dữ liệu, latency, team size, vai trò của mình
- [ ] 1 câu chuyện về production incident (điều tra → fix → phòng ngừa)
- [ ] 1 câu chuyện về tối ưu hiệu năng (có số trước/sau)
- [ ] 1 câu chuyện về quyết định kỹ thuật / trade-off
- [ ] 1 câu chuyện về bất đồng với đồng nghiệp/lead và cách giải quyết
- [ ] 1 câu chuyện về mentoring / giúp người khác tiến bộ
- [ ] 1 câu chuyện về thất bại / sai lầm và bài học
- [ ] 1 câu chuyện về deadline gấp / thay đổi yêu cầu
- [ ] Biết cách nói về technical debt và cách thuyết phục business
- [ ] Chuẩn bị 3–5 câu hỏi ngược
- [ ] Biết mức lương mong muốn + khoảng có thể chấp nhận

---

## 1. Phương pháp STAR

| Phần | Nội dung | Tỷ trọng thời gian |
|---|---|---|
| **S**ituation | Bối cảnh: dự án gì, quy mô, vấn đề gì | 15% |
| **T**ask | Trách nhiệm cụ thể của **bạn** | 10% |
| **A**ction | Bạn đã **làm gì**, vì sao chọn cách đó, đã cân nhắc phương án nào khác | **50%** |
| **R**esult | Kết quả **có số liệu** + bài học + điều sẽ làm khác đi | 25% |

**Quy tắc vàng**
- Nói **"tôi"** ở phần Action, không nói "chúng tôi" chung chung. Interviewer muốn biết đóng góp của bạn.
- Mỗi câu chuyện **2–3 phút**. Chuẩn bị sẵn chi tiết để trả lời khi bị hỏi đào sâu.
- Luôn có **bài học / cải tiến quy trình** ở cuối. Đó là dấu hiệu của senior.

### Ví dụ mẫu: production incident

> **S**: Hệ thống order (Spring Boot, 8 instance trên K8s, ~1.500 req/s giờ cao điểm). Sau một lần deploy, p99 latency tăng từ 200ms lên 4s và bắt đầu có lỗi 500 hàng loạt.
>
> **T**: Tôi đang on-call, chịu trách nhiệm khôi phục dịch vụ và tìm nguyên nhân gốc.
>
> **A**: Đầu tiên tôi rollback để giảm thiệt hại (mất khoảng 10 phút). Sau đó xem metrics: HikariCP `pending connections` tăng vọt, pool 10 connection luôn ở trạng thái active. Thread dump cho thấy phần lớn thread Tomcat bị chặn ở `HikariPool.getConnection`. Đọc lại diff thì thấy một method mới được gắn `@Transactional` ở tầng service nhưng bên trong lại gọi HTTP sang payment service (timeout 5s), nên connection DB bị giữ suốt thời gian chờ HTTP. Tôi tách lời gọi HTTP ra khỏi transaction, đặt timeout hợp lý, và thêm circuit breaker bằng Resilience4j.
>
> **R**: p99 trở về 180ms. Tôi viết post-mortem (không đổ lỗi cá nhân), thêm alert cho Hikari pending > 0 kéo dài quá 1 phút, và thêm mục "không gọi I/O ngoài trong transaction" vào checklist code review. 6 tháng sau đó không tái diễn lỗi tương tự.

Câu chuyện này đồng thời chứng minh: kiến thức Spring transaction, connection pool, cách điều tra bằng thread dump, resilience, và tư duy cải tiến quy trình.

---

## 2. Giới thiệu bản thân & câu chuyện chuyển từ .NET sang Java

### Khung 90 giây
1. **Hiện tại** (20s): vai trò, số năm kinh nghiệm, stack chính.
2. **Thành tựu nổi bật** (40s): 1–2 dự án có tác động, kèm số liệu.
3. **Điểm mạnh khác biệt** (15s): kinh nghiệm đa nền tảng .NET + Java, hiểu kiến trúc.
4. **Vì sao ở đây** (15s): điều gì ở công ty/vị trí này hấp dẫn bạn.

### Mẫu tham khảo (tự điều chỉnh theo sự thật của bạn)
> "Em có X năm làm backend, trong đó phần lớn với .NET (ASP.NET Core, EF Core, SQL Server) và khoảng 1 năm gần đây chuyển sang Java Spring Boot. Ở dự án gần nhất em làm [hệ thống gì], phụ trách [module], [thành tựu có số liệu]. Vì làm qua cả hai hệ sinh thái nên em thường so sánh để chọn giải pháp phù hợp, ví dụ [một ví dụ ngắn]. Em ứng tuyển vị trí này vì [lý do cụ thể về sản phẩm/kỹ thuật của công ty]."

### "Vì sao bạn chuyển từ .NET sang Java?"
❌ Tránh: "Vì .NET dở" / "Vì Java nhiều việc hơn, lương cao hơn" (dù có thể đúng).

✅ Hướng trả lời tích cực:
- Dự án/công ty chuyển stack, và bạn **chủ động** nhận việc học nhanh để đóng góp.
- Muốn mở rộng kinh nghiệm với hệ sinh thái mạnh về microservices, big data, cộng đồng open source (Spring, Kafka, Hibernate...).
- **Biến nó thành điểm mạnh**: "Các khái niệm cốt lõi như DI, ORM, transaction, async, distributed system là chung. Em mang được góc nhìn từ .NET, ví dụ hiểu rõ khác biệt giữa async/await và mô hình thread của Java nên em nắm nhanh Virtual Threads và WebFlux."

### "1 năm Java mà ứng tuyển Senior?"
Chuẩn bị sẵn câu trả lời:
> "Đúng là em có khoảng 1 năm với Java, nhưng có X năm kinh nghiệm backend. Phần khó nhất của senior là thiết kế hệ thống, debug production, đánh đổi kỹ thuật và làm việc với team thì không phụ thuộc ngôn ngữ. Về phần đặc thù Java, em đã [những gì đã làm: đọc source Spring, xử lý vấn đề JPA N+1, tuning JVM...]."

Sau đó **chứng minh bằng chiều sâu** ở các câu kỹ thuật: hiểu cơ chế proxy, JMM, GC, Hibernate. Đây là lý do bộ tài liệu này tập trung vào phần "bên trong".

---

## 3. Kể về dự án: khung trình bày kiến trúc

Interviewer rất hay nói: *"Vẽ kiến trúc dự án gần nhất của bạn."* Hãy chuẩn bị theo thứ tự sau:

1. **Bài toán business** (1 câu): hệ thống giải quyết vấn đề gì, cho ai.
2. **Quy mô**: số user, request/s, dữ liệu (GB/TB), số service, team size.
3. **Sơ đồ high-level**:
   ```
   Client → API Gateway → [Service A] → PostgreSQL
                        → [Service B] → Redis
                             ↓ (Kafka)
                        [Service C] → Elasticsearch
   ```
4. **Luồng chính** (1 use case quan trọng, đi end-to-end).
5. **Phần bạn sở hữu** và quyết định bạn đã đưa ra.
6. **Thách thức kỹ thuật lớn nhất** + cách giải.
7. **Nếu làm lại, bạn sẽ thay đổi gì?** ← câu hỏi kinh điển, phải chuẩn bị trước.

**Các câu follow-up hay gặp**, cần sẵn câu trả lời cho dự án của bạn:
- Deploy thế nào? CI/CD ra sao? Bao lâu release một lần?
- Monitoring/alerting dùng gì? Làm sao biết hệ thống có vấn đề?
- Dữ liệu nhất quán giữa các service bằng cách nào?
- Nếu traffic tăng 10 lần, chỗ nào chết trước?
- Test coverage bao nhiêu, test những loại nào?
- Bảo mật API thế nào?
- Database có bao nhiêu bảng lớn, đã tối ưu query nào?

---

## 4. Ngân hàng câu chuyện cần chuẩn bị

Viết ra **6–8 câu chuyện**, mỗi câu dùng lại được cho nhiều câu hỏi:

| # | Chủ đề câu chuyện | Dùng cho các câu hỏi |
|---|---|---|
| 1 | Production incident nghiêm trọng | "Lỗi khó nhất từng debug", "Làm việc dưới áp lực", "On-call" |
| 2 | Tối ưu hiệu năng (query, cache, JVM) | "Thành tựu kỹ thuật", "Cải thiện hệ thống" |
| 3 | Quyết định kiến trúc / chọn công nghệ | "Trade-off", "Thuyết phục team", "Quyết định khó" |
| 4 | Bất đồng với đồng nghiệp / lead / PO | "Xung đột", "Disagree and commit" |
| 5 | Mentor junior / onboard thành viên mới | "Leadership", "Giúp đỡ người khác" |
| 6 | Sai lầm của bản thân | "Thất bại", "Điểm yếu", "Bài học" |
| 7 | Deadline gấp / scope thay đổi | "Ưu tiên công việc", "Làm việc với business" |
| 8 | Học công nghệ mới nhanh (chuyển .NET → Java) | "Khả năng học hỏi", "Thích nghi" |

**Template để tự điền** (copy cho từng câu chuyện):

```
### Câu chuyện #_: <tên ngắn>
- Situation:
- Task:
- Action (tôi đã làm gì, vì sao, phương án nào đã loại):
  1.
  2.
  3.
- Result (số liệu):
- Bài học / cải tiến quy trình:
- Kiến thức kỹ thuật thể hiện được:
- Câu follow-up có thể bị hỏi + câu trả lời:
```

---

## 5. Câu hỏi behavioral thường gặp

**Q1. Kể về lỗi khó nhất bạn từng debug.**
<details><summary>Gợi ý</summary>

Chọn lỗi có **quá trình điều tra** thú vị: race condition, memory leak, deadlock DB, lỗi chỉ xảy ra trên production. Nhấn mạnh **phương pháp**: thu hẹp phạm vi, dùng công cụ (log, metrics, thread dump, heap dump, JFR), đặt giả thuyết rồi kiểm chứng. Kết thúc bằng việc phòng ngừa: test, alert, checklist.
</details>

**Q2. Kể về một lần bạn bất đồng với quyết định kỹ thuật của lead/team.**
<details><summary>Gợi ý</summary>

Cấu trúc: tôn trọng → dùng dữ liệu (benchmark, PoC, tài liệu) → thảo luận → nếu team vẫn chọn hướng khác thì **disagree and commit**, ủng hộ hết mình và ghi lại rủi ro. Tránh kể chuyện mà bạn "thắng" và người khác "sai" một cách hả hê.
</details>

**Q3. Thất bại lớn nhất của bạn?**
<details><summary>Gợi ý</summary>

Chọn một thất bại **thật** nhưng không phải thảm họa do thiếu đạo đức nghề nghiệp. Ví dụ: ước lượng sai thời gian, thiết kế không scale, migrate dữ liệu thiếu kế hoạch rollback. Tập trung 60% vào bài học và bạn đã thay đổi cách làm việc thế nào.
</details>

**Q4. Làm sao bạn xử lý khi deadline gấp mà chất lượng code có thể bị ảnh hưởng?**
<details><summary>Gợi ý</summary>

Senior không chọn một trong hai mà **đàm phán scope**: cắt tính năng, chia giai đoạn (MVP), nói rõ rủi ro với PO. Nếu buộc phải chấp nhận nợ kỹ thuật thì **ghi lại** (ticket), có kế hoạch trả nợ, và không bao giờ bỏ qua những thứ không thể thương lượng: bảo mật, tính toàn vẹn dữ liệu, test cho luồng tiền.
</details>

**Q5. Bạn thuyết phục business dành thời gian xử lý technical debt thế nào?**
<details><summary>Gợi ý</summary>

Nói bằng ngôn ngữ business: thời gian ra tính năng chậm đi bao nhiêu, số incident, chi phí hạ tầng, rủi ro bảo mật. Đề xuất phân bổ cụ thể (ví dụ 15–20% capacity mỗi sprint) hoặc gắn việc refactor vào tính năng sắp làm (boy scout rule). Đưa ra số liệu trước/sau.
</details>

**Q6. Bạn cập nhật kiến thức như thế nào?**
<details><summary>Gợi ý</summary>

Cụ thể: blog Spring (spring.io/blog), release notes Java/Spring Boot, sách (Effective Java, Java Concurrency in Practice, Designing Data-Intensive Applications), đọc source code framework, side project, chia sẻ lại cho team qua tech talk. Nêu **một thứ mới gần đây** bạn đã học và áp dụng (ví dụ Virtual Threads, `RestClient`, `@ServiceConnection`).
</details>

**Q7. Điểm yếu của bạn là gì?**
<details><summary>Gợi ý</summary>

Một điểm yếu thật, liên quan đến công việc nhưng không phải kỹ năng cốt lõi của vị trí, kèm những gì bạn đang làm để cải thiện. Ví dụ: "Kinh nghiệm với hệ sinh thái Java còn ngắn hơn .NET, nên em đang bù bằng cách đọc source Spring và Hibernate, và đã hệ thống lại kiến thức JVM/concurrency." Hoặc: "Trước đây em hay ôm việc, giờ em chủ động delegate và nhờ review sớm."
</details>

**Q8. Vì sao bạn muốn rời công ty hiện tại?**
<details><summary>Gợi ý</summary>

Hướng tới tương lai (muốn thử thách mới, quy mô lớn hơn, sản phẩm phù hợp hơn), **không nói xấu** công ty cũ.
</details>

**Q9. Kể về lần bạn phải làm việc với yêu cầu không rõ ràng.**
<details><summary>Gợi ý</summary>

Chủ động làm rõ: hỏi PO/BA, viết lại yêu cầu thành acceptance criteria, làm prototype, chia nhỏ để có phản hồi sớm. Thể hiện được rằng bạn không chỉ chờ người khác giao việc chi tiết.
</details>

**Q10. Bạn ưu tiên công việc thế nào khi có nhiều việc cùng lúc?**
<details><summary>Gợi ý</summary>

Theo mức độ ảnh hưởng và khẩn cấp: production incident > việc đang chặn người khác > cam kết sprint > cải tiến. Minh bạch với lead về những việc sẽ bị trễ.
</details>

---

## 6. Câu hỏi về leadership, mentoring, code review

**Q11. Khi review code, bạn chú ý những gì?**
<details><summary>Gợi ý</summary>

Theo thứ tự ưu tiên:
1. **Đúng đắn**: logic, edge case, xử lý lỗi, concurrency, transaction boundary.
2. **Bảo mật**: injection, phân quyền, lộ dữ liệu nhạy cảm trong log.
3. **Hiệu năng**: N+1, query thiếu index, gọi I/O trong vòng lặp, giữ transaction quá lâu.
4. **Thiết kế**: đặt trách nhiệm đúng chỗ, coupling, có dễ test không.
5. **Khả năng đọc hiểu**: đặt tên, độ dài method, comment giải thích "vì sao".
6. **Test**: có test cho luồng chính và các case lỗi không.

Về thái độ: comment mang tính đề xuất và giải thích lý do, phân biệt rõ "bắt buộc sửa" với "nit". Để công cụ tự động (formatter, linter, SonarQube) lo phần style. PR nên nhỏ.
</details>

**Q12. Bạn mentor junior thế nào?**
<details><summary>Gợi ý</summary>

Pair programming, giao task vừa sức rồi tăng dần, review code kèm giải thích, khuyến khích họ tự tìm hiểu trước khi hỏi (nhưng không để kẹt quá lâu), 1-1 định kỳ. Đưa ra một ví dụ cụ thể: một bạn junior đã tiến bộ ra sao nhờ bạn.
</details>

**Q13. Team có một thành viên thường xuyên trễ deadline hoặc code kém chất lượng, bạn làm gì?**
<details><summary>Gợi ý</summary>

Trao đổi riêng để tìm nguyên nhân (thiếu kiến thức? task không rõ? vấn đề cá nhân?), hỗ trợ cụ thể (pair, chia nhỏ task, tài liệu), đặt kỳ vọng rõ ràng. Nếu không cải thiện thì báo với manager. Không chỉ trích trước mặt team.
</details>

**Q14. Bạn đưa một công nghệ mới vào dự án như thế nào?**
<details><summary>Gợi ý</summary>

Xác định vấn đề thật cần giải → so sánh phương án (kể cả "không làm gì") → PoC có tiêu chí đánh giá → viết ADR (Architecture Decision Record) → áp dụng thử ở phạm vi nhỏ → đo lường → mở rộng. Cân nhắc chi phí học, vận hành, khả năng tuyển người, mức độ trưởng thành của cộng đồng.
</details>

**Q15. Bạn đảm bảo chất lượng của cả team (không chỉ code của mình) thế nào?**
<details><summary>Gợi ý</summary>

Coding convention + công cụ tự động, CI bắt buộc test/quality gate, Definition of Done rõ ràng, template PR, chia sẻ kiến thức (tech talk, tài liệu), post-mortem không đổ lỗi cá nhân, theo dõi các chỉ số DORA (deployment frequency, lead time, change failure rate, MTTR).
</details>

---

## 7. Câu hỏi nên hỏi ngược interviewer

Luôn hỏi 2–3 câu: điều này thể hiện sự quan tâm và giúp bạn đánh giá công ty.

**Về kỹ thuật**
- Kiến trúc hiện tại của hệ thống thế nào? Đang gặp thách thức kỹ thuật lớn nhất nào?
- Đang dùng Java/Spring Boot phiên bản nào? Có kế hoạch nâng cấp không?
- Quy trình từ commit đến production mất bao lâu? Bao lâu deploy một lần?
- Có on-call không? Một incident gần đây được xử lý thế nào?
- Tỷ lệ thời gian dành cho tính năng mới so với technical debt?

**Về team & vai trò**
- Senior ở đây được kỳ vọng làm gì trong 3–6 tháng đầu?
- Team có bao nhiêu người, cơ cấu thế nào? Quyết định kỹ thuật được đưa ra ra sao?
- Code review và chia sẻ kiến thức diễn ra thế nào?
- Lộ trình phát triển từ Senior lên Tech Lead/Staff ở đây thế nào?

**Tránh** hỏi ngay ở vòng kỹ thuật những câu chỉ về lương, nghỉ phép, OT (để dành cho vòng HR).

---

## 8. Deal lương & những điều nên tránh

**Deal lương**
- Tìm hiểu mặt bằng lương trước (báo cáo lương IT tại Việt Nam, đồng nghiệp, recruiter).
- Đưa ra **một khoảng** mà mức thấp nhất của khoảng đó vẫn khiến bạn hài lòng.
- Hỏi về tổng gói: lương tháng 13, thưởng, bảo hiểm, review lương, remote, ngân sách học tập.
- Nếu có offer khác, có thể đề cập một cách chuyên nghiệp.

**Những điều nên tránh trong buổi phỏng vấn**
- Nói xấu công ty, sếp hay đồng nghiệp cũ.
- Bịa kinh nghiệm: interviewer senior sẽ hỏi đào sâu và phát hiện ra.
- Trả lời quá dài, lan man. Hãy trả lời ý chính trước, rồi hỏi "Anh/chị có muốn em đi sâu hơn phần nào không?"
- Im lặng khi không biết. Hãy suy luận thành tiếng.
- Chỉ nói "chúng tôi" mà không rõ phần đóng góp của bạn.
- Coi nhẹ câu hỏi ngược.

---

## Bài tập thực hành

1. Viết và **ghi âm** bài giới thiệu 90 giây, nghe lại rồi cắt bớt những phần thừa.
2. Điền đủ **6 câu chuyện** theo template ở mục 4.
3. Vẽ kiến trúc dự án gần nhất trên giấy trong 3 phút, rồi nhờ bạn bè hỏi 5 câu follow-up.
4. Viết câu trả lời cho 3 câu: "Vì sao chuyển sang Java?", "1 năm Java mà apply Senior?", "Nếu làm lại dự án, bạn sẽ thay đổi gì?"
5. Mock interview với bạn bè: 30 phút kỹ thuật (lấy câu ⭐⭐⭐ từ README) + 15 phút behavioral.

## Tài liệu tham khảo
- *The Staff Engineer's Path*: Tanya Reilly (tư duy và vai trò của kỹ sư cấp cao)
- *Cracking the Coding Interview*: Gayle Laakmann McDowell (phần behavioral)
- *Accelerate*: Forsgren, Humble, Kim (các chỉ số DORA)
- Google SRE Book: chương về Postmortem Culture (https://sre.google/books/)
