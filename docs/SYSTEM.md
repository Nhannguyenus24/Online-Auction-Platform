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
    MQ[["RabbitMQ<br/>auction.events"]]
    EXT["Stripe, Cloudinary,<br/>Google OAuth"]
    SMTP["SMTP"]

    SPA -->|HTTPS| GW
    SPA -->|"HTTP + WebSocket,<br/>không qua gateway"| CHAT
    GW -->|gRPC| USER
    GW -->|gRPC| PROD
    GW --> EXT
    GW --> REDIS
    USER --> DB & REDIS
    PROD --> DB
    USER --> MQ
    PROD --> MQ
    MQ --> NOTI
    NOTI --> DB & SMTP
    MQ -->|đơn hàng mới| CHAT
    MQ -->|giá mới| GW
    CHAT --> DB
```

Tất cả service dùng chung một database `mydb`, nhưng mỗi bảng chỉ do một service ghi,
trừ `notifications` và `upgrade_requests`. `products` và `notification` vẫn đọc bảng `users`. Trong bộ cài production, mỗi
service có tài khoản MySQL riêng, chỉ có quyền nó cần
([`db-accounts.sh`](../backend/deploy/db-accounts.sh)); ví dụ không tài khoản nào
sửa hay xoá được bảng `bids`.

| Lớp | Công nghệ |
| --- | --- |
| Backend | Java 21, Spring Boot 4.2, Maven multi-module, Reactor, R2DBC (chat dùng JPA) |
| Giao tiếp | REST, gRPC (protobuf), STOMP/SockJS, RabbitMQ |
| Lưu trữ | MySQL 8.0, Redis 7 |
| Frontend | React 19, Vite 8, MUI 9, React Router 7, axios |
| Quan sát | Loki + Grafana cho log, Actuator + Prometheus cho metrics và cảnh báo |

## 2. Các service

| Service | Cổng | Trách nhiệm |
| --- | --- | --- |
| `gateway` | 8080 HTTP | Điểm vào REST duy nhất (trừ chat). Xác thực JWT, phân quyền theo role, rate limit, CORS, upload ảnh Cloudinary, tạo Stripe PaymentIntent, xác minh Google ID token |
| `user` | 9090 gRPC | Đăng ký, OTP, đăng nhập, phát JWT, hồ sơ, đánh giá, quản trị người dùng |
| `products` | 9091 gRPC | Danh mục, sản phẩm, đấu giá, buy-now, kết thúc phiên, đơn hàng, watchlist, hỏi đáp |
| `chat` | 8085 HTTP/WS | Hội thoại seller và bidder theo đơn hàng |
| `notification` | chỉ cổng quản lý | Đọc queue `notification.mail`, gửi email theo template Thymeleaf |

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

Số tiền bidder nhập là **giá tối đa**, không phải giá hiện hành. MySQL giữ giá
tối đa của từng người trong `proxy_bids`; `PriceCalculator` tính ra giá hiện hành.
Đặt giá không cần Redis hay RabbitMQ.

```mermaid
sequenceDiagram
    participant B as Bidder
    participant G as gateway
    participant P as products
    participant M as MySQL
    participant Q as RabbitMQ
    B->>G: POST /api/bidder/products/{id}/bids + Idempotency-Key
    G->>P: gRPC placeBid(productId, userId, max, key)
    rect rgb(240, 240, 240)
    Note over P,M: Một transaction
    P->>M: SELECT ... FOR UPDATE (khoá phiên)
    P->>M: Key đã dùng? Trả lại kết quả cũ
    P->>P: Kiểm tra trạng thái, thời gian, giá, tư cách người đặt
    P->>M: Ghi bids, proxy_bids, products, outbox_events
    end
    P-->>G: Kết quả
    P->>Q: OutboxRelay gửi event, mỗi giây một lượt
```

Quy tắc (`AuctionService.placeBid`):

| Quy tắc | Giá trị |
| --- | --- |
| Giá tối thiểu | Chưa ai đặt: giá khởi điểm. Đã có người: `current_price + step_price`. API trả sẵn trong `nextMinBid` |
| Người đang dẫn đầu | Chỉ được **nâng** giá tối đa của mình, giá hiện hành không đổi |
| Giá hiện hành | `min(max thứ hai + bước giá, max cao nhất)`, không bao giờ giảm khi có bid mới |
| Hai giá tối đa bằng nhau | Người đặt trước thắng |
| Người đặt | Không phải seller của sản phẩm, không bị seller cấm (áp dụng cả mua ngay) |
| Uy tín | Có đánh giá thì phải đạt từ 80% tích cực; chưa có đánh giá thì được phép |
| Trần | `auction.max-bid-amount`, mặc định 1 tỷ |
| Giá bất thường | Gấp hơn `auction.confirm-multiple` lần (mặc định 10) thì trả 409, client hỏi lại rồi gửi `confirmed: true` |
| Gửi lại | Cùng `Idempotency-Key` (UUID) chỉ tính một lần; cùng key khác số tiền bị từ chối |
| Gia hạn | Còn ít hơn `auto_extend_seconds` (mặc định 600) thì `ends_at = now + auto_extend_seconds` |

Seller cấm một bidder thì giá tối đa của người đó bị xoá, người dẫn đầu và giá
được tính lại trong cùng transaction.

Giá tối đa là bí mật: API và email chỉ cho người khác thấy nhiều nhất bằng giá
hiện hành. `bidderId` chỉ trả cho chính chủ và seller, người khác nhận `0`.

**Giá trực tiếp.** Mỗi lần giá, số bid hoặc giờ kết thúc đổi, `products` gửi event
`price.changed` qua outbox. Mỗi gateway có queue riêng nên bản nào cũng nhận được, rồi
đẩy tới trình duyệt qua `GET /api/guest/products/{id}/live` (server-sent events). Event
là công khai, nên không chứa tên, id người dùng hay giá tối đa. Trình duyệt mất kết nối
thì tự nối lại và hỏi lại giá. Mỗi gateway giữ tối đa 5000 kết nối, 30 mỗi địa chỉ
(`live-prices.*`).

### 3.2 Kết thúc phiên

`AuctionCloser` quét MySQL mỗi giây (`auction.close-interval-ms`) để tìm phiên
`active` đã quá `ends_at`. Mỗi phiên được khoá rồi kiểm tra lại, nên chỉ đóng
đúng một lần dù chạy nhiều bản `products`, và phiên vừa được gia hạn sẽ không bị
đóng sớm. Phiên quá hạn trong lúc service tắt được đóng ngay khi bật lại.

Người thắng là người có giá tối đa cao nhất trong `proxy_bids`. Đổi trạng thái,
tạo đơn và ghi event vào outbox nằm trong một transaction: lỗi giữa chừng thì
không có gì được ghi, lượt quét sau làm lại. Chat mở hội thoại khi nhận event
`order.created`. Mỗi sản phẩm chỉ có
tối đa một đơn chưa huỷ (`uq_orders_live_product`).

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

Nếu người mua đóng trình duyệt trước bước 3, Stripe báo cho
`POST /api/webhooks/stripe` (event `payment_intent.succeeded`). Endpoint kiểm tra
chữ ký bằng `STRIPE_WEBHOOK_SECRET` rồi áp dụng cùng các điều kiện như trên. Chưa
đặt biến này thì endpoint trả 503 và không ghi nhận gì.

### 3.5 Trạng thái

| Đối tượng | Giá trị |
| --- | --- |
| Sản phẩm | `active`, `ended`, `banned`, `pending` |
| Đơn hàng | `pending`, `processing`, `shipped`, `delivered`, `cancelled` |
| Thanh toán | `pending`, `processing`, `completed`, `failed` (cột DB không có `processing`) |

Đơn hàng chỉ đi theo một chiều (`OrderFlow`): `pending` → `processing` → `shipped` →
`delivered`. Seller huỷ được đơn `pending` hoặc `processing` **chưa trả tiền**; khi đó
PaymentIntent còn mở cũng bị huỷ ở Stripe. Chỉ giao được đơn đã trả tiền. Hệ thống chưa có
hoàn tiền: đơn đã trả thì phải hoàn tiền thủ công trong Stripe.

Hai bên của một đơn hàng, và chỉ họ, được đánh giá nhau cho sản phẩm đó, kể cả khi đơn bị
huỷ.

## 4. Dữ liệu

### MySQL

Schema là các file Flyway trong
[`products/src/main/resources/db/migration`](../backend/products/src/main/resources/db/migration),
do `products` chạy khi khởi động. Muốn đổi schema thì thêm file `V<số>__<tên>.sql`,
không sửa file đã có. Chat chỉ kiểm tra schema (`ddl-auto=validate`), nên
`products` phải chạy trước. Sơ đồ [dtb-design.png](dtb-design.png) là bản ban đầu.

Database cũ, tạo từ `mysqldb.sql`, được nhận là phiên bản 1 và nâng cấp tiếp.
**Sao lưu trước khi nâng cấp.** `V3` sẽ dừng nếu một sản phẩm đang có hai đơn
chưa huỷ; câu truy vấn để tìm nằm ngay trong file.

| Nhóm | Bảng |
| --- | --- |
| Người dùng | `users`, `refresh_tokens` (chỉ lưu id của token), `user_mfa` (mã hoá), `mfa_recovery_codes` (chỉ lưu hash), `upgrade_requests`, `reviews` |
| Đấu giá | `categories`, `products`, `product_images`, `bids` (chỉ thêm), `proxy_bids`, `product_bans`, `watchlists`, `questions` |
| Sau đấu giá | `orders`, `conversations`, `messages` |
| Thông báo | `notifications`, `outbox_events`, `processed_events` |

### Redis

| Key | Kiểu | Nội dung | Hết hạn |
| --- | --- | --- | --- |
| `otp:{email}` | string | OTP xác minh email | 10 phút |
| `forgot_password:{email}` | string | OTP đặt lại mật khẩu | 10 phút |
| `<key OTP>:attempts` | hash | Số lần thử, tối đa 5 mỗi mã | 10 phút |
| `<key OTP>:sends:{giờ}` | hash | Số lần yêu cầu gửi lại, tối đa 5 mỗi giờ | 1 giờ |
| `mfa:attempts:{userId}:{15 phút}` | hash | Số lần thử mã đăng nhập hai bước, tối đa 5 | 15 phút |
| `ratelimit:*` | string | Bộ đếm request của gateway | 1 phút |
| `captcha:{hash}` | string | reCAPTCHA đã giải, để bước nhập mã đăng nhập không phải giải lại, tối đa 5 lần | 5 phút |

Chỉ `user` và `gateway` dùng Redis. Các key `auction:*` và `profile:*` của bản cũ không còn
được đọc, có thể xoá.

### RabbitMQ

`lib_rabbitmq` tự khai báo khi khởi động (`RabbitTopology`):

| Tên | Loại | Vai trò |
| --- | --- | --- |
| `auction.events` | topic exchange | Nơi nhận mọi event |
| `notification.mail` | queue | Email cần gửi, routing key `mail.*` |
| `notification.mail.dead` | queue | Message vẫn lỗi sau khi thử lại, chờ xử lý tay |
| `chat.orders` | queue | Đơn hàng mới, routing key `order.created`. Chat mở hội thoại |
| `chat.orders.dead` | queue | Như trên, chờ xử lý tay |
| tên tự sinh | queue | Mỗi gateway một queue cho `price.changed`, tự xoá khi gateway tắt |

`products` ghi event vào `outbox_events` cùng transaction với thay đổi, rồi
`OutboxRelay` gửi và chờ broker xác nhận. Broker tắt thì event nằm lại trong bảng.
`notification` ack thủ công và bỏ qua `event_id` đã có trong `processed_events`.
Một email có thể bị gửi hai lần nếu service chết đúng lúc vừa gửi xong, nhưng
không bị mất. Email OTP do `user` gửi thẳng vào exchange, không qua outbox.

### Thời gian

`TimeUtils.now()` trả về `LocalDateTime` theo giờ `Asia/Ho_Chi_Minh`. Khi thêm
code, luôn dùng `TimeUtils`, không dùng `LocalDateTime.now()`.

## 5. Xác thực và phân quyền

- Access token: JWT HS256, chứa `sub` (userId), `email`, `role`. SPA lưu trong
  `localStorage`. Thời hạn 15 phút; SPA tự làm mới khi gặp 401.
- Refresh token: JWT 7 ngày trong cookie `refresh_token` (HttpOnly, Secure,
  SameSite=Strict: frontend và API phải chung tên miền gốc). Mỗi
  lần làm mới sinh token mới và token cũ hết hiệu lực. Dùng lại token cũ sau 30
  giây bị coi là token bị đánh cắp: cả phiên đăng nhập đó bị huỷ. Đăng xuất huỷ
  phiên hiện tại; đổi hoặc đặt lại mật khẩu huỷ mọi phiên. Access token đã phát
  vẫn dùng được tới khi hết 15 phút.
- Đăng nhập hai bước (tuỳ chọn, bật ở trang `/security`): sau mật khẩu hoặc Google, nhập
  mã từ ứng dụng xác thực (TOTP) hoặc mã khôi phục. Mỗi mã dùng một lần, tối đa 5 lần thử
  trong 15 phút. Bật hoặc tắt đều huỷ mọi phiên. Access token có claim `mfa`; role nằm
  trong `MFA_REQUIRED_ROLES` mà thiếu claim này thì chỉ có quyền như bidder.
- Claim `type` phân biệt access và refresh, loại này không dùng thay loại kia được.
- `gateway`, `user` và `chat` phải dùng cùng `JWT_SECRET`.
- Chat: REST cần header `Authorization`, STOMP cần header đó ở frame CONNECT. Chỉ
  seller và người mua của đơn được đọc, nghe và gửi; danh tính lấy từ token.
- Mật khẩu: BCrypt, strength 10, từ 8 tới 72 ký tự.
- Đăng ký và đăng nhập bằng mật khẩu cần reCAPTCHA, gateway hỏi lại Google. Google không trả
  lời thì vẫn cho qua, còn giới hạn tốc độ. Chưa đặt `RECAPTCHA_SECRET_KEY` thì không kiểm tra.
- Làm mới token trả 401 chỉ khi phiên đã hết. Service lỗi thì trả 503 và SPA giữ phiên.

| Đường dẫn | Yêu cầu |
| --- | --- |
| `/api/auth/**`, `/api/guest/**`, `/api-docs/**`, `/swagger-ui/**` | công khai |
| `/api/bidder/**` | bidder, seller hoặc admin |
| `/api/seller/**` | seller hoặc admin |
| `/api/admin/**` | admin |
| `POST /api/webhooks/stripe` | chữ ký của Stripe |
| `/api/auth/mfa/**` | đã đăng nhập |
| còn lại, gồm thanh toán và `/actuator/**` | đã đăng nhập |

Service gRPC tin `user_id` trong request, nhưng chỉ nhận request có header
`x-internal-token` đúng bằng `GRPC_INTERNAL_TOKEN`. gRPC không mã hoá, nên cổng
9090, 9091 và các cổng quản lý vẫn **không được mở ra ngoài** mạng nội bộ.

### Giới hạn tốc độ

Gateway đếm theo phút trong Redis, chung cho mọi bản gateway. Mất Redis thì mỗi
bản tự đếm. Vượt giới hạn trả 429 kèm `Retry-After`.

| Nhóm | Mỗi phút | Đếm theo |
| --- | --- | --- |
| Đăng nhập, đăng ký, OTP, mật khẩu | 20 | địa chỉ IP |
| Đặt giá, mua ngay | 30 | tài khoản |
| Còn lại | 600 | tài khoản, hoặc IP nếu chưa đăng nhập |

Đổi bằng `rate-limit.{credentials,bidding,default}-per-minute`. Gateway chỉ tin
`X-Forwarded-For` khi request đến từ mạng nội bộ, và chỉ lấy địa chỉ cuối cùng.

## 6. API

Swagger của gateway: `http://localhost:8080/swagger-ui.html`, của chat:
`http://localhost:8085/swagger-ui.html`.

| Nhóm | Endpoint tiêu biểu |
| --- | --- |
| Đăng nhập hai bước | `GET /api/auth/mfa`, `POST /api/auth/mfa/{setup,enable,disable}` |
| Auth | `POST /api/auth/{register,login,refresh,logout,verify-otp,google,forgot-password,reset-password}` |
| Khách | `GET /api/guest/categories`, `/products/{top-ending,top-bids,top-price,by-category,search}`, `/products/{id}/live` (SSE) |
| Bidder | `GET /api/bidder/products/{id}`, `POST .../bids`, `POST .../buy-now`, `GET /api/bidder/{bids,orders,watchlist}` |
| Seller | `POST /api/seller/listings`, `POST /api/seller/products/{id}/reject-bidder`, `PATCH /api/seller/orders/{id}/status` |
| Admin | `/api/admin/{statistics,users,upgrade-requests,categories,products,suspicious-bidders}` |
| Thanh toán | `POST /api/create-payment-intent`, `POST /api/confirm-payment`, `POST /api/webhooks/stripe` |
| Chat | `/api/chat/**`, STOMP `/ws-chat`, gửi tới `/app/chat.send`, nhận từ `/topic/chat.{orderId}` |

## 7. Cấu hình

Mẫu cho backend: [`backend/.env.example`](../backend/.env.example). Spring Boot
không tự đọc file `.env`, phải nạp vào môi trường của shell.

| Biến | Dùng bởi |
| --- | --- |
| `JWT_SECRET` | gateway, user, chat. **Bắt buộc**, tối thiểu 32 ký tự. Thiếu, quá ngắn hoặc dùng giá trị mẫu trong repo thì service không khởi động. Tạo bằng `openssl rand -hex 32` |
| `GRPC_INTERNAL_TOKEN` | gateway, user, products. **Bắt buộc**, cùng một giá trị, tối thiểu 32 ký tự |
| `MFA_ENCRYPTION_KEY` | user. 64 ký tự hex. Thiếu thì không ai bật được đăng nhập hai bước; bắt buộc ở production. **Mất hoặc đổi khoá là khoá mọi tài khoản đã bật** |
| `MFA_REQUIRED_ROLES` | gateway. Role phải đăng nhập hai bước, cách nhau bằng dấu phẩy. Mặc định trống, ở production là `admin` |
| `MYSQL_URL`, `MYSQL_USER`, `MYSQL_PASSWORD` | user, products, notification |
| `MYSQL_JDBC_URL` | products, để chạy Flyway. Phải trỏ cùng database với `MYSQL_URL` |
| `CHAT_DB_HOST`, `CHAT_DB_PORT`, `CHAT_DB_NAME`, `CHAT_DB_USER`, `CHAT_DB_PASSWORD`, `CHAT_SERVICE_PORT` | chat |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | user, gateway |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | mọi service |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM_ADDRESS` | notification |
| `FRONTEND_URL` | notification, địa chỉ của link trong email |
| `USER_SERVICE_HOST`, `PRODUCT_SERVICE_HOST` | gateway, địa chỉ của hai service gRPC |
| `GATEWAY_URL` | gateway, địa chỉ công khai của chính nó |
| `CORS_ALLOWED_ORIGINS` | gateway, chat. Các origin được gọi, cách nhau bằng dấu phẩy |
| `MANAGEMENT_PORT`, `LOKI_URL` | mọi service |
| `STRIPE_WEBHOOK_SECRET` | gateway. Thiếu thì webhook trả 503 |
| `RECAPTCHA_SECRET_KEY` | gateway. Trống thì không kiểm tra reCAPTCHA; ở production biến này phải có mặt, dù để trống |
| `CLOUDINARY_*`, `STRIPE_SECRET_KEY`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | gateway |

Mặc định ở trên là cho máy cá nhân. Với `SPRING_PROFILES_ACTIVE=prod`, địa chỉ và
mật khẩu không có mặc định: thiếu biến nào thì service dừng ngay khi khởi động.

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
# 1. Hạ tầng
docker compose up -d

# 2. Backend. Chạy products trước vì service này tạo schema
cd backend && mvn clean install -DskipTests
# mỗi lệnh một terminal, trong thư mục backend/, cùng hai giá trị sau
export JWT_SECRET=<kết quả của: openssl rand -hex 32>
export GRPC_INTERNAL_TOKEN=<một kết quả khác của lệnh đó>
mvn -f products/pom.xml spring-boot:run
mvn -f user/pom.xml spring-boot:run
mvn -f notification/pom.xml spring-boot:run
mvn -f chat/pom.xml spring-boot:run
mvn -f gateway/pom.xml spring-boot:run

# 3. Dữ liệu mẫu, sau khi products đã chạy. Script XOÁ dữ liệu hiện có, chỉ dùng cho local.
docker exec -i mysql mysql -uroot -proot123 mydb < docs/sample_data.sql

# 4. Frontend: http://localhost:5173
cd frontend && npm ci --legacy-peer-deps && npm run dev
```

Muốn chạy đúng như production từ image, hoặc kiểm tra cả hệ thống bằng một lệnh:
`backend/deploy/smoke-test.sh`. Xem [DEPLOYMENT.md](../backend/DEPLOYMENT.md).

Bản build có Content Security Policy ([`frontend/csp.js`](../frontend/csp.js)), lấy địa chỉ API
và chat từ các biến trên. Thêm script hoặc API của bên thứ ba thì phải khai báo ở đó, nếu
không trình duyệt sẽ chặn.

## 9. Vận hành

| Tình huống | Cần làm |
| --- | --- |
| Nghi seller tự đẩy giá | Trang admin "Suspicious bidders": người bid nhiều phiên của một seller nhưng hiếm khi thắng. Chỉ là dấu hiệu, cần kiểm tra thêm |
| Sao lưu, khôi phục, mất điện thoại xác thực | Xem [DEPLOYMENT.md](../backend/DEPLOYMENT.md) |
| Mất RabbitMQ | Đặt giá và đóng phiên vẫn chạy. Email, hội thoại và giá trực tiếp có lại khi RabbitMQ chạy lại |
| Hội thoại không mở | Xem `chat.orders.dead` tại `http://localhost:15672` |
| Khởi động lại `products` | An toàn, phiên quá hạn được đóng ngay khi bật lại |
| Chạy nhiều bản `products` | Hỗ trợ: đóng phiên và gửi outbox đều dùng khoá trong MySQL |
| `user` hoặc `products` ngừng | Request chờ tối đa 10 giây; ngừng lâu hơn thì gateway báo lỗi ngay và tự nối lại khi service chạy lại |
| Mất dữ liệu Redis | Chỉ mất OTP đang chờ và bộ đếm, người dùng yêu cầu mã mới |
| Email không gửi | Xem `notification.mail` và `notification.mail.dead` tại `http://localhost:15672`. Event chưa gửi tới broker: `SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL;` |
| Xem log | Grafana `http://localhost:3000`, xem [LOKI_GRAFANA_GUIDE.md](LOKI_GRAFANA_GUIDE.md) |

### Health và metrics

Mỗi service có một cổng quản lý riêng: `/actuator/health/{liveness,readiness}` và
`/actuator/prometheus`, không cần đăng nhập. Trong image, cổng này luôn là 8081.

| Service | gateway | user | products | notification | chat |
| --- | --- | --- | --- | --- | --- |
| Cổng khi chạy local | 8081 | 9190 | 9191 | 9192 | 8086 |

Cảnh báo nằm ở [`alerts.yml`](../monitoring/prometheus/alerts.yml), có test chạy
trong CI. Quan trọng nhất: `auction_overdue` (phiên đã hết giờ chưa đóng),
`outbox_oldest_age_seconds` (event kẹt), số message trong `notification.mail.dead`
và thời gian đặt giá `auction_bid_seconds`. Chưa có nơi nhận cảnh báo.

### Kiểm tra tải và diễn tập sự cố

`backend/deploy/smoke-test.sh drill` chạy trong CI: tắt RabbitMQ và Redis, giết `products`
lúc phiên kết thúc, giết MySQL ngay sau 20 bid, rồi xoá dữ liệu và khôi phục từ bản sao
lưu. Không bid nào đã nhận bị mất và mỗi phiên chỉ có một đơn.

`backend/deploy/smoke-test.sh load`: 300 người xem và đặt giá trên 5 phiên, 2/3 dồn vào
một phiên, trong 80 giây. Kết quả ngày 25/12/2026 trên **một máy cá nhân** chạy mọi thứ:
khoảng 85 lượt đặt giá mỗi giây, không lỗi, p95 là 7 ms, p99 là 11 ms, và mọi bid đã nhận
đều có trong MySQL. Con số này không thay cho đo trên máy chủ thật, và chưa đo số người
xem giá trực tiếp.

CI và cách phát hành frontend, backend: [`.github/CI.md`](../.github/CI.md).

## 10. Tài liệu khác

| Tài liệu | Ghi chú |
| --- | --- |
| [IMPROVEMENT_PLAN.md](IMPROVEMENT_PLAN.md) | Kế hoạch cải tiến |
| [COMMIT_RULES.md](COMMIT_RULES.md), [TRUNK_BASED_COMMIT_GUIDELINES.md](TRUNK_BASED_COMMIT_GUIDELINES.md) | Quy ước commit, được CI kiểm tra |
| [CODE_STANDARDS.md](../backend/CODE_STANDARDS.md), [API_GUIDELINES.md](../backend/API_GUIDELINES.md), [LOGGING_GUIDE.md](../backend/LOGGING_GUIDE.md) | Quy ước code backend |
| [ARCHITECTURE.md](../backend/ARCHITECTURE.md) | Có chỗ lệch với code: Rating không phải service riêng, notification không mở cổng gRPC, chat chạy cổng 8085 |
| [DEPLOYMENT.md](../backend/DEPLOYMENT.md) | Chạy bản phát hành trên server, nâng cấp, rollback |
| [CHECKLIST.md](CHECKLIST.md) | Yêu cầu ban đầu, đường dẫn API không khớp bản hiện tại |
