package com.tutorial.web.mvc;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bean Validation với {@code @Valid} + custom constraint {@code @LotSize}, lỗi trả về ProblemDetail có
 * danh sách field. Xem 01-spring-mvc-rest-api.md, Phần 5 (5.1, 5.2, 5.4) và Phần 6.2.
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=ValidationTest}
 *
 * <p>Kết quả mong đợi: mỗi loại lỗi đầu vào -> 400, nhưng do exception khác nhau:
 * <ul>
 *   <li>Vi phạm constraint -> {@code MethodArgumentNotValidException} -> handler tùy biến thêm {@code errors}.</li>
 *   <li>JSON hỏng / enum không tồn tại -> {@code HttpMessageNotReadableException} (lỗi trước cả bước validate).</li>
 * </ul>
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Bỏ {@code @Valid} trong OrderController#place rồi chạy lại: test quantity 150 nhận 201 thay vì 400.</li>
 *   <li>Đổi message của @LotSize thành {@code "{lot.invalid}"} và tạo {@code src/main/resources/ValidationMessages.properties}
 *       chứa {@code lot.invalid=Sai lô {value}}: message lấy từ file (i18n).</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ValidationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void quantityKhongChanLo_tra400VoiMessageCuaCustomConstraint() throws Exception {
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol":"FPT","side":"BUY","quantity":150,"price":120000}"""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("quantity"))
                .andExpect(jsonPath("$.errors[0].message").value("khối lượng phải là bội số của lô 100"));
    }

    @Test
    void nhieuLoi_traVeTatCaFieldLoiMotLan() throws Exception {
        // Bean Validation kiểm TẤT CẢ constraint rồi mới báo, không dừng ở lỗi đầu tiên
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol":"fpt","quantity":-100,"price":0}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(4)))   // symbol, side, quantity(@Positive), price
                .andExpect(jsonPath("$.errors[*].field", hasItem("side")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("symbol")));
    }

    @Test
    void jsonHong_tra400TuResponseEntityExceptionHandler() throws Exception {
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content("{\"symbol\":"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void enumKhongTonTai_tra400() throws Exception {
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol":"FPT","side":"HOLD","quantity":100,"price":120000}"""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sai_ContentType_tra415() throws Exception {
        mvc.perform(post("/api/v1/orders").contentType(MediaType.TEXT_PLAIN).content("FPT BUY 100"))
                .andExpect(status().isUnsupportedMediaType());
    }
}
