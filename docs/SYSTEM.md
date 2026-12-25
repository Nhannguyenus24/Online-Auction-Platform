# Tài liệu hệ thống

Mô tả hệ thống **đúng như code hiện tại**. Những điểm yếu đã biết được ghi mã
(ví dụ `BID-1`) và giải thích trong [IMPROVEMENT_PLAN.md](IMPROVEMENT_PLAN.md).

- [1. Tổng quan](#1-tổng-quan)
- [2. Các service](#2-các-service)
- [3. Luồng nghiệp vụ chính](#3-luồng-nghiệp-vụ-chính)
- [4. Dữ liệu](#4-dữ-liệu)
- [5. Xác thực và phân quyền](#5-xác-thực-và-phân-quyền)
- [6. API](#6-api)
- [7. Cấu hình](#7-cấu-hình)
- [8. Chạy ở local](#8-chạy-ở-local)
- [9. Vận hành](#9-vận-hành)
- [10. Tài liệu khác](#10-tài-liệu-khác)

## 1. Tổng quan

Sàn đấu giá trực tuyến: seller đăng sản phẩm, bidder đặt giá tối đa, hệ thống tự
nâng giá thay họ, người thắng thanh toán qua Stripe và chat với seller.

```mermaid
flowchart LR
    SPA["Frontend<br/>React 19 + Vite"]
    GW["gateway :8080<br/>REST, JWT, rate limit"]
    USER["user :9090<br/>gRPC"]
    PROD["products :9091<br/>gRPC"]
    CHAT["chat :8085<br/>REST + STOMP"]
    NOTI["notification<br/>consumer"]
    DB[("MySQL 8<br/>mydb")]
    REDIS[("Redis")]
    MQ[["RabbitMQ<br/>queue dev"]]
    EXT["Stripe, Cloudinary,<br/>Google OAuth"]
    SMTP["SMTP"]

    SPA -->|HTTPS| GW
    SPA -->|"HTTP + WebSocket,<br/>không qua gateway"| CHAT
    GW -->|gRPC| USER
    GW -->|gRPC| PROD
    GW --> EXT
    USER --> DB & REDIS
    PROD --> DB & REDIS
    USER --> MQ
    PROD --> MQ
    MQ --> NOTI
    NOTI --> DB & SMTP
    CHAT --> DB
```

Tất cả service dùng chung một database `mydb`. Ví dụ `products` ghi thẳng vào
bảng `conversations` của chat và đọc bảng `users`.

| Lớp | Công nghệ |
| --- | --- |
| Backend | Java 21, Spring Boot 3.5.7, Maven multi-module, Reactor, R2DBC (chat dùng JPA) |
| Giao tiếp | REST, gRPC (protobuf), STOMP/SockJS, RabbitMQ |
| Lưu trữ | MySQL 8.0, Redis 7 |
| Frontend | React 19, Vite 7, MUI 7, React Router 7, axios |
| Quan sát | Loki + Grafana, Actuator/Micrometer (chỉ gateway) |

## 2. Các service

| Service | Cổng | Trách nhiệm |
| --- | --- | --- |
| `gateway` | 8080 HTTP | Điểm vào REST duy nhất (trừ chat). Xác thực JWT, phân quyền theo role, rate limit, CORS, upload ảnh Cloudinary, tạo Stripe PaymentIntent, xác minh Google ID token |
| `user` | 9090 gRPC | Đăng ký, OTP, đăng nhập, phát JWT, hồ sơ, đánh giá, quản trị người dùng |
| `products` | 9091 gRPC | Danh mục, sản phẩm, đấu giá, buy-now, kết thúc phiên, đơn hàng, watchlist, hỏi đáp |
| `chat` | 8085 HTTP/WS | Hội thoại seller và bidder theo đơn hàng |
| `notification` | không mở cổng | Đọc queue `dev`, gửi email theo template Thymeleaf |

Thư viện dùng chung trong `backend/common_libs`:

| Module | Nội dung |
| --- | --- |
| `lib_proto` | Hợp đồng gRPC, 7 file `.proto` |
| `lib_entities` | Entity, DTO, record, `RabbitMessage`, `EventType` |
| `lib_mysql`, `lib_redis`, `lib_rabbitmq` | Client reactive cho hạ tầng |
| `lib_utils` | `JwtUtils`, hằng số, validation, xử lý lỗi gRPC, `TimeUtils` |

Đổi `common_libs` nghĩa là phải build lại mọi service.

## 3. Luồng nghiệp vụ chính

### 3.1 Đặt giá

Số tiền bidder nhập là **giá tối đa**, không phải giá hiện hành. Hệ thống giữ
giá tối đa của từng người trong Redis và tính ra giá hiện hành.

```mermaid
sequenceDiagram
    participant B as Bidder
    participant G as gateway
    participant P as products
    participant M as MySQL
    participant R as Redis
    participant Q as RabbitMQ
    B->>G: POST /api/bidder/products/{id}/bids
    G->>P: gRPC placeBid(productId, userId, max)
    P->>M: SELECT ... FOR UPDATE
    P->>P: Kiểm tra trạng thái, thời gian, giá tối thiểu, tư cách người đặt
    P->>M: INSERT bids (amount = giá tối đa)
    P->>R: ZADD auction:{id}:bids
    P->>R: Đọc 2 giá tối đa cao nhất
    P->>M: UPDATE current_price
    P->>Q: Báo người bị vượt giá
    P->>M: UPDATE ends_at nếu được gia hạn
    P-->>G: Kết quả
```

Quy tắc hiện tại (`BidderService.placeBid`):

| Quy tắc | Giá trị |
| --- | --- |
| Giá tối đa hợp lệ | `>= current_price + step_price`, kể cả bid đầu tiên |
| Người đặt | Không phải seller của sản phẩm, không bị seller cấm (áp dụng cả mua ngay) |
| Uy tín | Có đánh giá thì phải đạt từ 80% tích cực; chưa có đánh giá thì được phép |
| Chỉ một bidder | giá mới = giá hiện tại + bước giá |
| Từ hai bidder | giá mới = `min(max thứ hai + bước giá, max cao nhất)` |
| Hai giá tối đa bằng nhau | giá mới = giá tối đa đó |
| Gia hạn | Còn ít hơn `auto_extend_seconds` (mặc định 600) thì `ends_at = now + auto_extend_seconds` |

Khoá dòng `products` giúp các bid trên cùng sản phẩm chạy tuần tự. Redis nằm
ngoài transaction đó (`BID-2`).

Giá tối đa là bí mật: API và email chỉ cho người khác thấy nhiều nhất bằng giá
hiện hành. `bidderId` chỉ trả cho chính chủ và seller, người khác nhận `0`.

### 3.2 Kết thúc phiên

`AuctionCloser` quét MySQL mỗi giây (`auction.close-interval-ms`) để tìm phiên
`active` đã quá `ends_at`. Mỗi phiên được giành bằng một câu `UPDATE` có điều
kiện nên chỉ đóng đúng một lần dù chạy nhiều bản `products`, và phiên vừa được
gia hạn sẽ không bị đóng sớm. Phiên quá hạn trong lúc service tắt được đóng ngay
khi bật lại.

Người thắng lấy từ bảng `bids`: giá tối đa cao nhất, bằng nhau thì ai đặt trước
thắng, bỏ qua người bị cấm. Đổi trạng thái và tạo đơn nằm trong một transaction;
hội thoại và email chạy sau khi commit.

### 3.3 Mua ngay

`POST /api/bidder/products/{id}/buy-now` khoá sản phẩm, chuyển sang `ended`, đặt
giá bằng `buy_now_price` và tạo đơn hàng trong cùng transaction.

### 3.4 Thanh toán

1. SPA gọi `POST /api/create-payment-intent` với `orderId`. Gateway lấy số tiền
   từ đơn, loại tiền luôn là VND, và dùng lại PaymentIntent còn mở của đơn đó.
2. Trình duyệt xác nhận thẻ trực tiếp với Stripe.
3. SPA gọi `POST /api/confirm-payment`. Gateway hỏi Stripe và chỉ chuyển
   `payment_status = completed` khi thanh toán đã `succeeded`, đúng đơn, đúng
   người mua, đúng số tiền và loại tiền.

Chưa có webhook: nếu người mua đóng trình duyệt trước bước 3 thì đơn chỉ được ghi
nhận khi họ mở lại trang thanh toán (`PAY-1`, giai đoạn 1).

### 3.5 Trạng thái

| Đối tượng | Giá trị |
| --- | --- |
| Sản phẩm | `active`, `ended`, `banned`, `pending` |
| Đơn hàng | `pending`, `processing`, `shipped`, `delivered`, `cancelled` |
| Thanh toán | `pending`, `processing`, `completed`, `failed` (cột DB không có `processing`) |

Seller hiện có thể chuyển đơn sang bất kỳ trạng thái nào, theo bất kỳ thứ tự nào.

## 4. Dữ liệu

### MySQL

Schema: [mysqldb.sql](mysqldb.sql), sơ đồ: [dtb-design.png](dtb-design.png).
Chưa có công cụ migration. Riêng chat dùng `ddl-auto=update`, tức Hibernate tự
sửa schema khi khởi động.

| Nhóm | Bảng |
| --- | --- |
| Người dùng | `users`, `upgrade_requests`, `reviews` |
| Đấu giá | `categories`, `products`, `product_images`, `bids`, `product_bans`, `watchlists`, `questions` |
| Sau đấu giá | `orders`, `conversations`, `messages` |
| Thông báo | `notifications` |

`GET /api/bidder/banned-products` truy vấn bảng `banned_products`, bảng này không
có trong schema (`product_bans` mới là bảng thật), nên endpoint này sẽ lỗi.

### Redis

| Key | Kiểu | Nội dung | Hết hạn |
| --- | --- | --- | --- |
| `auction:{productId}:bids` | sorted set | userId, điểm là giá tối đa | không |
| `profile:{userId}:{productId}` | hash | email, tên, giá đã đặt | 15 ngày |
| `otp:{email}` | string | OTP xác minh email | 10 phút |
| `forgot_password:{email}` | string | OTP đặt lại mật khẩu | 10 phút |
| `<key OTP>:attempts` | hash | Số lần thử, tối đa 5 mỗi mã | 10 phút |
| `<key OTP>:sends:{giờ}` | hash | Số lần yêu cầu gửi lại, tối đa 5 mỗi giờ | 1 giờ |

`auction:*:bids` vẫn dùng để tính giá hiện hành, nên **không được xem Redis là
cache có thể xoá** khi còn phiên đang chạy (`BID-2`).

### RabbitMQ

Một queue `dev`, gửi thẳng không qua exchange, consumer auto-ack. Loại message
nằm ở trường `eventType`, xem `EventType.java`.

### Thời gian

`TimeUtils.now()` trả về `LocalDateTime` theo giờ `Asia/Ho_Chi_Minh`. Khi thêm
code, luôn dùng `TimeUtils`, không dùng `LocalDateTime.now()`.

## 5. Xác thực và phân quyền

- Access token: JWT HS256, chứa `sub` (userId), `email`, `role`. SPA lưu trong
  `localStorage`. Thời hạn 15 phút; SPA tự làm mới khi gặp 401.
- Refresh token: JWT 7 ngày trong cookie `refresh_token` (HttpOnly, Secure).
- Claim `type` phân biệt access và refresh, loại này không dùng thay loại kia được.
- `gateway`, `user` và `chat` phải dùng cùng `JWT_SECRET`.
- Chat: REST cần header `Authorization`, STOMP cần header đó ở frame CONNECT. Chỉ
  seller và người mua của đơn được đọc, nghe và gửi; danh tính lấy từ token.
- Mật khẩu: BCrypt, strength 10.

| Đường dẫn | Yêu cầu |
| --- | --- |
| `/api/auth/**`, `/api/guest/**`, `/api-docs/**`, `/swagger-ui/**` | công khai |
| `/api/bidder/**` | bidder, seller hoặc admin |
| `/api/seller/**` | seller hoặc admin |
| `/api/admin/**` | admin |
| còn lại, gồm thanh toán và `/actuator/**` | đã đăng nhập |

Service gRPC không tự xác thực mà tin `user_id` trong request. Chat không xác
thực. Vì vậy cổng 9090, 9091 và 8085 **không được mở ra ngoài** mạng nội bộ.

## 6. API

Swagger của gateway: `http://localhost:8080/swagger-ui.html`, của chat:
`http://localhost:8085/swagger-ui.html`.

| Nhóm | Endpoint tiêu biểu |
| --- | --- |
| Auth | `POST /api/auth/{register,login,refresh,logout,verify-otp,google,forgot-password,reset-password}` |
| Khách | `GET /api/guest/categories`, `/products/{top-ending,top-bids,top-price,by-category,search}` |
| Bidder | `GET /api/bidder/products/{id}`, `POST .../bids`, `POST .../buy-now`, `GET /api/bidder/{bids,orders,watchlist}` |
| Seller | `POST /api/seller/listings`, `POST /api/seller/products/{id}/reject-bidder`, `PATCH /api/seller/orders/{id}/status` |
| Admin | `/api/admin/{statistics,users,upgrade-requests,categories,products}` |
| Thanh toán | `POST /api/create-payment-intent`, `POST /api/confirm-payment` |
| Chat | `/api/chat/**`, STOMP `/ws-chat`, gửi tới `/app/chat.send`, nhận từ `/topic/chat.{orderId}` |

## 7. Cấu hình

Mẫu cho backend: [`backend/.env.example`](../backend/.env.example). Spring Boot
không tự đọc file `.env`, phải nạp vào môi trường của shell.

| Biến | Dùng bởi |
| --- | --- |
| `JWT_SECRET` | gateway, user, chat. **Bắt buộc**, tối thiểu 32 ký tự. Thiếu, quá ngắn hoặc dùng giá trị mẫu trong repo thì service không khởi động. Tạo bằng `openssl rand -hex 32` |
| `MYSQL_URL`, `MYSQL_USER`, `MYSQL_PASSWORD` | user, products, notification |
| `MYSQL_DATABASE` | notification |
| `CHAT_DB_HOST`, `CHAT_DB_PORT`, `CHAT_DB_USER`, `CHAT_DB_PASSWORD`, `CHAT_SERVICE_PORT` | chat |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | user, products |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | user, products, notification |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM_ADDRESS` | notification |
| `CLOUDINARY_*`, `STRIPE_SECRET_KEY`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | gateway |

Frontend đọc các biến sau **lúc build** từ `frontend/.env`. Chúng nằm trong
bundle nên không được chứa bí mật:

| Biến | Mặc định |
| --- | --- |
| `VITE_API_URL` | `http://localhost:8080` |
| `VITE_CHAT_API_URL` | `http://localhost:8085` |
| `VITE_CHAT_WS_URL` | `http://localhost:8085/ws-chat` |
| `VITE_GOOGLE_CLIENT_ID`, `VITE_RECAPTCHA_SITE_KEY`, `VITE_STRIPE_PUBLISHABLE_KEY` | không có giá trị dùng được |

## 8. Chạy ở local

Cần JDK 21, Maven 3.8+, Node 22, Docker.

```bash
# 1. Hạ tầng (schema được nạp tự động ở lần chạy đầu)
docker compose up -d

# 2. Dữ liệu mẫu. Script XOÁ dữ liệu hiện có, chỉ dùng cho local.
docker exec -i mysql mysql -uroot -proot123 mydb < docs/sample_data.sql

# 3. Queue thông báo: không service nào tự tạo queue này
curl -u admin:admin123 -X PUT -H 'content-type: application/json' \
  -d '{"durable": true}' http://localhost:15672/api/queues/%2F/dev

# 4. Backend
cd backend && mvn clean install -DskipTests
# mỗi lệnh một terminal, trong thư mục backend/, cùng một JWT_SECRET
export JWT_SECRET=<kết quả của: openssl rand -hex 32>
mvn -f user/pom.xml spring-boot:run
mvn -f products/pom.xml spring-boot:run
mvn -f notification/pom.xml spring-boot:run
mvn -f chat/pom.xml spring-boot:run
mvn -f gateway/pom.xml spring-boot:run

# 5. Frontend: http://localhost:5173
cd frontend && npm ci --legacy-peer-deps && npm run dev
```

Không dùng `--spring.profiles.active=dev` hay `prod` cho gateway: cả hai đang
làm ứng dụng dừng ngay khi khởi động (`OPS-1`).

## 9. Vận hành

| Tình huống | Cần làm |
| --- | --- |
| Khởi động lại `products` | Lịch kết thúc bị mất. Tìm phiên quá hạn: `SELECT id, ends_at FROM products WHERE status='active' AND ends_at < NOW();`. Các phiên này không tự kết thúc |
| Chạy nhiều bản `products` | Chưa hỗ trợ, mỗi bản giữ lịch riêng và có thể kết thúc phiên sai giờ |
| Mất dữ liệu Redis | Mất giá tối đa, phiên có thể kết thúc mà không có người thắng. Có thể dựng lại từ `bids`: bid **mới nhất** của mỗi bidder trên mỗi sản phẩm |
| Email không gửi | Kiểm tra queue `dev` tại `http://localhost:15672`. Message lỗi không được giữ lại |
| Xem log | Grafana `http://localhost:3000`, xem [LOKI_GRAFANA_GUIDE.md](LOKI_GRAFANA_GUIDE.md) |

CI và cách phát hành frontend: [`.github/CI.md`](../.github/CI.md).

## 10. Tài liệu khác

| Tài liệu | Ghi chú |
| --- | --- |
| [IMPROVEMENT_PLAN.md](IMPROVEMENT_PLAN.md) | Kế hoạch cải tiến |
| [COMMIT_RULES.md](COMMIT_RULES.md), [TRUNK_BASED_COMMIT_GUIDELINES.md](TRUNK_BASED_COMMIT_GUIDELINES.md) | Quy ước commit, được CI kiểm tra |
| [CODE_STANDARDS.md](../backend/CODE_STANDARDS.md), [API_GUIDELINES.md](../backend/API_GUIDELINES.md), [LOGGING_GUIDE.md](../backend/LOGGING_GUIDE.md) | Quy ước code backend |
| [ARCHITECTURE.md](../backend/ARCHITECTURE.md) | Có chỗ lệch với code: Rating không phải service riêng, notification không mở cổng gRPC, chat chạy cổng 8085 |
| [DEPLOYMENT.md](../backend/DEPLOYMENT.md) | Có chỗ lệch với code: chưa có thư mục `k8s/` và chưa dùng Flyway |
| [CHECKLIST.md](CHECKLIST.md) | Yêu cầu ban đầu, đường dẫn API không khớp bản hiện tại |
