package com.tutorial.web.error;

import com.tutorial.web.order.IdempotencyKeyReusedException;
import com.tutorial.web.order.OrderNotFoundException;
import com.tutorial.web.order.OrderStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.Map;

/**
 * Xử lý exception tập trung, mọi lỗi trả về {@link ProblemDetail} (RFC 9457, trước là RFC 7807),
 * content type {@code application/problem+json}. Xem 01-spring-mvc-rest-api.md, Phần 6.
 *
 * <p>Kế thừa {@link ResponseEntityExceptionHandler} để có sẵn xử lý cho exception chuẩn của MVC
 * (body JSON hỏng -> 400, sai method -> 405, Accept không hỗ trợ -> 406, ResponseStatusException...).
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Xóa method {@link #handleNotFound}: GET lệnh không tồn tại sẽ rơi vào fallback {@link #handleUnknown}
 *       -> 500 thay vì 404. Handler được chọn theo exception "gần nhất" trong cây kế thừa.</li>
 *   <li>Bỏ {@code extends ResponseEntityExceptionHandler} (và xóa luôn method {@code handleMethodArgumentNotValid}
 *       để compile được): lỗi validation, JSON hỏng... đều bị fallback {@code Exception.class} bắt -> 500. Đó là lý do
 *       fallback toàn cục nguy hiểm nếu thiếu các handler chuẩn.</li>
 *   <li>Trong {@link #handleUnknown}, trả {@code ex.getMessage()} làm detail: test {@code boom_tra500KhongLoChiTiet}
 *       đỏ vì lộ "DB password" ra client.</li>
 * </ul>
 */
@RestControllerAdvice // = @ControllerAdvice + @ResponseBody
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail handleNotFound(OrderNotFoundException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        pd.setTitle("Order not found");
        pd.setType(URI.create("https://api.example.com/problems/order-not-found"));
        pd.setProperty("orderId", ex.getOrderId()); // field mở rộng; "instance" Spring tự điền = path request
        return pd;
    }

    @ExceptionHandler(OrderStateException.class)
    public ProblemDetail handleConflict(OrderStateException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        pd.setTitle("Order state conflict");
        return pd;
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ProblemDetail handleKeyReuse(IdempotencyKeyReusedException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
        pd.setTitle("Idempotency key reused");
        return pd;
    }

    /** Tùy biến lỗi validation của @Valid @RequestBody: thêm danh sách field lỗi cho client hiển thị. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail pd = ex.getBody(); // exception chuẩn của Spring 6 mang sẵn một ProblemDetail
        pd.setTitle("Validation failed");
        pd.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("field", fe.getField(), "message", String.valueOf(fe.getDefaultMessage())))
                .toList());
        return ResponseEntity.status(status).headers(headers).body(pd);
    }

    @ExceptionHandler(Exception.class) // fallback: log đầy đủ ở server, client chỉ thấy câu chung chung
    public ProblemDetail handleUnknown(Exception ex) {
        log.error("Unhandled error", ex);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
    }
}
