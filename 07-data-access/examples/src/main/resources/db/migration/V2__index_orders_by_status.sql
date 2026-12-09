-- Migration thứ hai: thêm index phục vụ màn hình "lệnh đang chờ" (lọc theo status, sắp theo id).
-- Composite index (status, id): cột lọc bằng đứng trước, cột sắp xếp đứng sau (02-spring-data-sql-database.md, Phần 10.3).
-- Quy tắc Flyway: KHÔNG sửa V1 đã chạy, mọi thay đổi schema là một file Vn mới.
CREATE INDEX idx_trade_orders_status_id ON trade_orders (status, id);
