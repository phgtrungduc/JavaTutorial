package com.tutorial.web.mvc;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Content negotiation: cùng một handler, định dạng response do header {@code Accept} quyết định.
 * Xem 01-spring-mvc-rest-api.md, Phần 1.5.
 *
 * <p>Cơ chế: Spring duyệt danh sách {@code HttpMessageConverter} (JSON đứng trước XML), chọn converter đầu tiên
 * vừa hỗ trợ kiểu trả về vừa khớp Accept. Không converter nào khớp -> 406 Not Acceptable.
 * Converter XML có mặt chỉ vì pom có {@code jackson-dataformat-xml}.
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=ContentNegotiationTest}
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Xóa dependency jackson-dataformat-xml trong pom: test XML chuyển thành 406.</li>
 *   <li>Thêm {@code produces = MediaType.APPLICATION_JSON_VALUE} vào {@code @GetMapping("/{id}")}: Accept XML -> 406
 *       dù converter XML vẫn còn - {@code produces} thu hẹp lựa chọn.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContentNegotiationTest {

    @Autowired
    MockMvc mvc;

    String createOrder() throws Exception {
        return mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol":"VIC","side":"BUY","quantity":100,"price":42000}"""))
                .andReturn().getResponse().getHeader("Location").replace("http://localhost", "");
    }

    @Test
    void khongCoAccept_macDinhJson() throws Exception {
        mvc.perform(get(createOrder()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));
    }

    @Test
    void acceptXml_traXml() throws Exception {
        String xml = mvc.perform(get(createOrder()).accept(MediaType.APPLICATION_XML))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                .andExpect(content().string(containsString("<symbol>VIC</symbol>")))
                .andReturn().getResponse().getContentAsString();
        System.out.println("[KẾT QUẢ] Accept: application/xml ->\n" + xml);
    }

    @Test
    void acceptCsv_tra406() throws Exception {
        mvc.perform(get(createOrder()).accept("text/csv"))
                .andExpect(status().isNotAcceptable());
    }
}
