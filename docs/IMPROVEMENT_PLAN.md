# Kế hoạch cải tiến hệ thống

Mục tiêu: đặt giá đúng và công bằng trong mọi tình huống, bịt các lỗ hổng đang
khai thác được, rồi mới nâng nền tảng lên mức enterprise.

> **Trạng thái:** giai đoạn 0 tới 3 đã làm xong trong code, trừ tự động triển khai. Các bảng ở mục 2 mô tả tình
> trạng **trước** khi vá, tại commit `0dfb489`; phần còn lại xem mục 6.
>
> **Lưu ý:** repo này đang công khai. Chỉ push file này cùng lúc hoặc sau khi bản
> vá giai đoạn 0 đã được triển khai.

- [1. Tóm tắt](#1-tóm-tắt)
- [2. Vấn đề đã tìm thấy](#2-vấn-đề-đã-tìm-thấy)
- [3. Thiết kế mới cho đặt giá](#3-thiết-kế-mới-cho-đặt-giá)
- [4. Bảo mật](#4-bảo-mật)
- [5. Nền tảng enterprise](#5-nền-tảng-enterprise)
- [6. Lộ trình](#6-lộ-trình)
- [7. Cần quyết định](#7-cần-quyết-định)

## 1. Tóm tắt

Ba việc phải làm trước mọi thứ khác:

1. **Thanh toán:** người mua có thể đánh dấu đơn đã trả tiền mà không trả, hoặc
   tự chọn số tiền phải trả (`PAY-1`, `PAY-2`).
2. **Tài khoản và dữ liệu cá nhân:** chat không có xác thực, email, điện thoại
   và địa chỉ của mọi người dùng xem được công khai, mật khẩu bị ghi vào log
   (`SEC-1`, `SEC-3`, `SEC-4`).
3. **Đặt giá:** khởi động lại service `products` là mọi phiên đang chạy không
   bao giờ kết thúc (`BID-1`).

Hướng chính cho đặt giá: **MySQL là nguồn sự thật duy nhất**, việc kết thúc
phiên do database điều khiển, mọi thông báo đi qua outbox. Redis chỉ còn là cache.
Không cần viết lại hệ thống hay thêm hạ tầng mới.

## 2. Vấn đề đã tìm thấy

Mức độ: **P0** đang khai thác được hoặc gây sai tiền, sai người thắng; **P1**
nghiêm trọng nhưng cần thêm điều kiện; **P2** nợ kỹ thuật cản trở vận hành.

Viết tắt: `BS` là `products/service/BidderService.java`, `SS` là
`products/service/SellerService.java`.

### Thanh toán

| Mã | Mức | Vấn đề | Vị trí |
| --- | --- | --- | --- |
| PAY-1 | P0 | `confirm-payment` không hỏi Stripe. Người mua tạo PaymentIntent, không trả tiền, gọi endpoint này là đơn thành `completed`. Không có webhook. `retrievePaymentIntent` đã có nhưng chưa được gọi | `PaymentController:243`, `BS:1559` |
| PAY-2 | P0 | Có `orderId` nhưng client gửi kèm `amount` thì hệ thống dùng số của client. `currency` cũng do client chọn | `PaymentController:122` |
| PAY-3 | P0 | Giao diện hiển thị VND nhưng mặc định thu bằng `usd`, và số tiền luôn nhân 100 trong khi VND của Stripe không có đơn vị lẻ | `StripeService:44`, `StripePaymentForm.jsx:26` |

### Đặt giá

| Mã | Mức | Vấn đề | Vị trí |
| --- | --- | --- | --- |
| BID-1 | P0 | Lịch kết thúc chỉ nằm trong RAM và không được nạp lại khi khởi động. Chạy hai bản `products` thì bản giữ lịch cũ kết thúc phiên dù phiên đã được gia hạn, vì lúc kết thúc không kiểm tra lại `ends_at` | `AuctionService`, `BS:459` |
| BID-2 | P0 | Người thắng được chọn từ Redis, không phải MySQL. Mất Redis là mất người thắng. Transaction MySQL rollback thì điểm đã ghi vào Redis vẫn còn, tạo ra bid ma | `BS:291-293`, `BS:467` |
| BID-3 | P0 | Kết thúc phiên không có transaction: `@Transactional` không có tác dụng khi gọi nội bộ, lại tự `subscribe()`. Lỗi giữa chừng để lại phiên `ended` không có đơn. `orders` không có ràng buộc duy nhất theo sản phẩm nên có thể sinh hai đơn | `BS:458-537` |
| BID-4 | P0 | Lộ giá tối đa đang giấu, qua ba đường: lịch sử bid, top bidders và email báo bị vượt giá. Đối thủ biết chính xác cần đặt bao nhiêu | `BS:221`, `BS:1132`, `BS:612` |
| BID-5 | P0 | Không chặn seller tự đặt giá hàng của mình. Người bị seller cấm vẫn đặt giá tiếp được và đẩy giá lên | `BS:250-290` |
| BID-6 | P1 | Tính giá sai: (a) người đang dẫn đầu tự nâng mức tối đa thì tự đẩy giá mình lên; (b) họ cũng có thể vô tình hạ mức tối đa của mình; (c) hai mức bằng nhau thì người thắng phụ thuộc thứ tự chuỗi userId trong Redis, không phải ai đặt trước; (d) cấm một bidder khiến giá của người còn lại **tăng** thêm một bước | `BS:306`, `BS:293`, `SS:578` |
| BID-7 | P1 | Kết quả trả về luôn báo `isHighestBidder = true` và `currentPrice` bằng số vừa nhập, kể cả khi đã bị tự động vượt giá | `BS:375` |
| BID-8 | P1 | Không có idempotency key: mạng chập chờn rồi gửi lại có thể thành hai bid. Không có giới hạn trên để chặn gõ nhầm số 0 | `BidderController:462` |
| BID-9 | P1 | Tiền dùng `double` từ API tới gRPC, chỉ là `DECIMAL` trong MySQL | proto, `BS`, `SS` |
| BID-10 | P1 | Email gửi trước khi transaction commit; consumer auto-ack và bỏ qua lỗi nên thông báo có thể sai hoặc mất | `BS:629`, `ReactiveRabbitConsumerImpl:43` |
| BID-11 | P2 | Mua ngay không kiểm tra uy tín, danh sách cấm hay chính chủ | `BS:385` |

### Bảo mật

| Mã | Mức | Vấn đề | Vị trí |
| --- | --- | --- | --- |
| SEC-1 | P0 | Chat không xác thực. Ai cũng đọc được mọi hội thoại theo `orderId` và gửi tin dưới danh nghĩa seller | `ChatController`, `WebSocketConfig` |
| SEC-2 | P0 | Thiếu `JWT_SECRET` thì service vẫn chạy bằng khoá mặc định nằm trong repo công khai, khi đó ai cũng tự ký được token admin. Access token sống 25 giờ dù chú thích ghi 15 phút. Token không phân loại access hay refresh, không thu hồi được khi đăng xuất hoặc đổi mật khẩu | `user/application.properties:23`, `JwtUtils` |
| SEC-3 | P0 | `GET /api/auth/profile/{userId}` công khai, trả email, điện thoại, địa chỉ. Kết hợp với `bidderId` trong lịch sử bid thì việc che tên bidder mất tác dụng | `AuthController:471`, `:856` |
| SEC-4 | P0 | Log nguyên văn request đổi mật khẩu, OTP và Google token rồi đẩy sang Loki | `AuthGrpcService:201`, `:225`, `:343` |
| SEC-5 | P0 | Đăng ký trả OTP ngay trong response nên xác minh email vô nghĩa. OTP không giới hạn số lần thử, kể cả OTP đặt lại mật khẩu, và rate limit cho phép 100 request/giây mỗi IP. OTP sinh bằng `Random` | `AuthController:109`, `AuthService:103`, `:210`, `:315` |
| SEC-6 | P0 | Mô tả sản phẩm hiển thị bằng `dangerouslySetInnerHTML`, không lọc ở cả hai phía. Seller cài được script lấy access token trong `localStorage` của người xem | `ProductDetailPage.jsx:1203` |
| SEC-7 | P1 | gRPC không mã hoá, không xác thực, tin `user_id` trong request. Ai vào được mạng nội bộ có thể đặt giá thay người khác | `gateway/grpc/*Client.java` |
| SEC-8 | P1 | Rate limit nằm trong RAM từng bản gateway và chỉ theo IP. Service dùng tài khoản `root` của MySQL, chung một database | `RateLimitInterceptor` |
| SEC-9 | P2 | Dữ liệu mẫu có một địa chỉ email trông như thật ở tài khoản admin, mọi tài khoản chung một mật khẩu | `docs/sample_data.sql` |

### Vận hành

| Mã | Mức | Vấn đề |
| --- | --- | --- |
| OPS-1 | P1 | Gateway không khởi động được với profile `prod` hoặc `dev` (`InvalidConfigDataPropertyException`), do khai báo `spring.profiles.active` trong file của chính profile đó. Đã chạy thử và xác nhận |
| OPS-2 | P1 | CORS của gateway và chat ghi cứng localhost, `CORS_ALLOWED_ORIGINS` không có tác dụng. Địa chỉ gRPC và Redis của gateway, link trong email cũng là localhost |
| OPS-3 | P1 | `HEALTHCHECK` trong Dockerfile luôn thất bại: gateway đòi đăng nhập cho `/actuator`, các service khác không có endpoint này |
| OPS-4 | P1 | Không có migration; chat tự sửa schema bằng `ddl-auto=update`. Bảng `banned_products` được truy vấn nhưng không tồn tại |
| OPS-5 | P1 | Không có test nào cho đặt giá, kết thúc phiên hay thanh toán |
| OPS-6 | P1 | Nhánh `main` không được bảo vệ, có thể push thẳng dù CI đỏ |
| OPS-7 | P2 | `npm audit` báo 8 lỗ hổng trong dependency chạy thật (1 critical, 5 high). ESLint còn 35 lỗi nên chưa chặn được. `xlsx` không có bản vá trên npm nhưng chỉ dùng để xuất file nên rủi ro thấp |

## 3. Thiết kế mới cho đặt giá

### 3.1 Các điều luôn phải đúng

Đây là tiêu chí nghiệm thu, mỗi dòng cần có test tự động:

1. Người thắng là người có giá tối đa cao nhất trong số người hợp lệ. Bằng nhau
   thì ai đặt trước thắng.
2. Giá hiện hành không bao giờ vượt giá tối đa của người dẫn đầu.
3. Giá không giảm, trừ khi một bidder bị cấm hoặc bid bị huỷ có ghi nhận.
4. Mỗi phiên kết thúc đúng một lần và có nhiều nhất một đơn còn hiệu lực.
5. Bid nhận được sau `ends_at` luôn bị từ chối.
6. Gửi lại cùng một request không tạo thêm bid.
7. Giá tối đa chỉ chính chủ xem được cho tới khi phiên kết thúc.
8. Mất Redis, RabbitMQ hoặc khởi động lại service không làm đổi kết quả.

### 3.2 Dữ liệu

```sql
-- Giá tối đa hiện tại của từng người, thay cho sorted set trong Redis
CREATE TABLE proxy_bids (
  product_id    INT           NOT NULL,
  bidder_id     INT           NOT NULL,
  max_amount    DECIMAL(18,2) NOT NULL,
  placed_bid_id INT           NOT NULL,  -- bid đã đặt mức này, dùng để phân xử khi bằng nhau
  PRIMARY KEY (product_id, bidder_id),
  KEY idx_rank (product_id, max_amount DESC, placed_bid_id),
  FOREIGN KEY (product_id) REFERENCES products (id),
  FOREIGN KEY (bidder_id) REFERENCES users (id)
);

-- bids là sổ chỉ ghi thêm. amount là giá tối đa (riêng tư), price_after là giá công khai
ALTER TABLE bids
  ADD COLUMN price_after     DECIMAL(18,2) NULL,
  ADD COLUMN idempotency_key CHAR(36) NULL,
  ADD UNIQUE KEY uq_bid_request (bidder_id, idempotency_key);

ALTER TABLE products
  ADD COLUMN highest_bidder_id INT NULL,
  ADD KEY idx_due (status, ends_at);

-- Kiểm tra và xử lý đơn trùng trước khi thêm
ALTER TABLE orders ADD UNIQUE KEY uq_order_product (product_id);

CREATE TABLE outbox_events (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id     CHAR(36)    NOT NULL UNIQUE,
  event_type   VARCHAR(64) NOT NULL,
  payload      JSON        NOT NULL,
  created_at   TIMESTAMP(3) DEFAULT CURRENT_TIMESTAMP(3),
  published_at TIMESTAMP(3) NULL,
  KEY idx_unpublished (published_at, id)
);
```

### 3.3 Đặt giá

Toàn bộ nằm trong một transaction MySQL, không gọi Redis hay RabbitMQ ở trong:

```text
1. SELECT product FOR UPDATE
2. Đã có (bidder, idempotency_key)?  -> trả lại kết quả cũ
3. Kiểm tra: active, starts_at <= NOW(3) < ends_at theo giờ database,
   không phải seller, không bị cấm, đủ uy tín
4. Kiểm tra số tiền:
     người đang dẫn đầu -> phải lớn hơn mức tối đa cũ của chính họ
     người khác         -> >= giá tối thiểu tiếp theo
5. INSERT bids, UPSERT proxy_bids
6. Lấy top 2 trong proxy_bids: ORDER BY max_amount DESC, placed_bid_id ASC
7. Tính giá:
     một người               -> giữ giá khởi điểm của phiên
     người dẫn đầu tự nâng   -> giữ nguyên giá
     còn lại                 -> min(max thứ hai + bước giá, max cao nhất)
8. UPDATE products (current_price, highest_bidder_id, bids_count, ends_at)
9. INSERT outbox_events: PRICE_CHANGED, OUTBID (chỉ khi người dẫn đầu thực sự đổi)
10. COMMIT, trả về giá thật và có đang dẫn đầu hay không
```

Tách bước 6 và 7 thành một hàm thuần `PriceCalculator`, không phụ thuộc
database, để đặt giá và cấm bidder dùng chung một công thức và test được nhanh.

Cấm bidder cũng phải khoá sản phẩm, xoá dòng trong `proxy_bids` rồi tính lại
bằng chính hàm này.

### 3.4 Kết thúc phiên

Bỏ lịch trong RAM. Mỗi bản `products` quét định kỳ, ví dụ mỗi giây:

```sql
SELECT id FROM products
WHERE status = 'active' AND ends_at <= NOW(3)
ORDER BY ends_at LIMIT 20
FOR UPDATE SKIP LOCKED;
```

Trong cùng transaction: chuyển trạng thái, chọn người thắng từ `proxy_bids`, tạo
đơn, ghi outbox.

- `SKIP LOCKED` cho phép chạy nhiều bản mà không giẫm chân nhau.
- Một bid đang gia hạn giữ khoá dòng, nên phiên vừa được gia hạn không thể bị
  kết thúc nhầm.
- Phiên quá hạn trong lúc service tắt được xử lý ngay khi service chạy lại.

Bid hợp lệ hay không do `ends_at` quyết định, nên phiên đóng trễ một giây cũng
không nhận thêm bid.

### 3.5 Thông báo

- Một tiến trình đọc `outbox_events` chưa gửi, đẩy sang RabbitMQ có publisher
  confirm rồi đánh dấu đã gửi.
- Consumer ack thủ công, thử lại có giới hạn, sau đó đưa vào dead-letter queue.
- Consumer bỏ qua `event_id` đã xử lý, vì outbox có thể gửi trùng.
- Email báo bị vượt giá chỉ ghi **giá hiện hành**.
- Service tự khai báo exchange và queue, đổi tên `dev` thành tên có nghĩa.

Sau khi ổn định, dùng chính sự kiện `PRICE_CHANGED` để đẩy giá qua WebSocket,
thay cho việc trang chi tiết hỏi lại mỗi 5 giây.

### 3.6 Chống gian lận và nhầm lẫn

| Biện pháp | Chi tiết |
| --- | --- |
| Giới hạn tốc độ | Theo user và theo sản phẩm, dùng chung qua Redis |
| Chặn gõ nhầm | Số tiền cao bất thường so với giá hiện tại phải xác nhận lại, kiểm tra ở server |
| Trần cứng | Từ chối số không hữu hạn, quá 2 chữ số thập phân hoặc vượt trần hệ thống |
| Theo dõi đẩy giá | Báo admin các cặp seller và bidder hay đặt giá cùng nhau nhưng hiếm khi thắng |
| Nhật ký kiểm toán | Mọi bid, lần cấm, gia hạn, kết thúc: ai, lúc nào, từ đâu, giá trước và sau |

### 3.7 Kiểm thử bắt buộc

Dùng Testcontainers với MySQL thật, vì khoá dòng không mô phỏng được bằng mock:

- 100 bid đồng thời trên một sản phẩm: kiểm tra các điều ở mục 3.1.
- Bid và kết thúc phiên xảy ra cùng lúc, lặp lại nhiều lần.
- Hai bộ quét chạy song song: mỗi phiên đúng một đơn.
- Tắt service giữa lúc kết thúc phiên rồi bật lại.
- Xoá sạch Redis khi phiên đang chạy.
- Property-based test cho `PriceCalculator`.

### 3.8 Chuyển đổi an toàn

1. Thêm bảng và cột mới, chưa dùng tới.
2. Ghi song song vào `proxy_bids`; nạp dữ liệu cũ từ bid mới nhất của mỗi bidder.
3. Tính giá theo cả hai cách, ghi log chỗ lệch. Lệch do `BID-6` là bình thường.
4. Chuyển sang đọc từ MySQL bằng cờ cấu hình.
5. Gỡ `auction:*:bids`.

## 4. Bảo mật

| Hạng mục | Cần làm | Xử lý |
| --- | --- | --- |
| Thanh toán | Số tiền và loại tiền luôn lấy từ đơn hàng. Chỉ webhook có kiểm tra chữ ký mới được đánh dấu đã trả, sau khi khớp số tiền, loại tiền, `orderId`. Xử lý trùng theo Stripe event id | PAY-1, 2, 3 |
| Chat | Kiểm tra JWT ở REST và ở STOMP CONNECT, kiểm tra người dùng thuộc đơn hàng ở SUBSCRIBE và SEND. Danh tính lấy từ token, không lấy từ request. Đưa chat ra sau gateway | SEC-1 |
| Token | Không có secret thì dừng khởi động. Access token 15 phút. Thêm `typ`, `iss`, `aud`, `jti`. Refresh token lưu dạng hash, xoay vòng, phát hiện dùng lại, thu hồi khi đăng xuất hoặc đổi mật khẩu. Sau đó chuyển RS256 để gateway chỉ giữ khoá công khai | SEC-2 |
| Dữ liệu cá nhân | Tách hồ sơ công khai (tên hiển thị, uy tín) khỏi hồ sơ riêng. API công khai không trả `bidderId` thật | SEC-3 |
| Log | Bỏ log nguyên request, chỉ log trường được phép. Xoá log cũ trong Loki và yêu cầu người dùng đã đổi mật khẩu đổi lại nếu hệ thống từng chạy thật | SEC-4 |
| OTP | Không trả OTP trong response. Tối đa 5 lần thử mỗi mã, giới hạn gửi lại, dùng `SecureRandom`, lưu dạng hash. Quên mật khẩu trả cùng một thông báo dù email có tồn tại hay không | SEC-5 |
| XSS | Lọc HTML theo danh sách cho phép ở server khi lưu và DOMPurify khi hiển thị. Bật CSP ở nơi phục vụ frontend. Giữ access token trong bộ nhớ thay vì `localStorage` | SEC-6 |
| Nội bộ | mTLS hoặc token nội bộ cho gRPC. Truyền danh tính qua metadata đã ký | SEC-7 |
| Hạ tầng | Rate limit dùng chung qua Redis. Mỗi service một tài khoản MySQL tối thiểu quyền. Secret lấy từ secret manager | SEC-8 |
| Tài khoản đặc quyền | Bắt buộc MFA cho admin, sau đó seller. Ghi nhật ký thao tác admin | mới |

## 5. Nền tảng enterprise

| Mảng | Đích đến |
| --- | --- |
| Cấu hình | Sửa OPS-1 và OPS-2. Mọi địa chỉ lấy từ môi trường. Khởi động thất bại nếu thiếu cấu hình bắt buộc |
| Schema | Flyway cho toàn bộ schema, `ddl-auto=validate`. Mỗi bảng có một service sở hữu, bắt đầu bằng việc `products` thôi ghi vào bảng của chat |
| Quan sát | Metrics và health cho mọi service. Trace xuyên REST, gRPC, RabbitMQ. Cảnh báo cho: phiên quá hạn chưa đóng, outbox tồn đọng, dead-letter khác 0, thời gian chờ khoá khi đặt giá |
| Độ tin cậy | Timeout cho mọi lời gọi gRPC, circuit breaker, mọi service chạy được từ hai bản. Sao lưu MySQL và diễn tập khôi phục |
| Triển khai | Image riêng từng service, health check đúng, staging giống production, rollback theo phiên bản |
| Đơn hàng | Máy trạng thái rõ ràng, chỉ giao hàng sau khi đã thanh toán |

### CI/CD

Đã làm trong lần thay đổi này: tách phần build frontend thành workflow dùng
chung, thêm quy trình gắn tag và phát hành frontend, xem
[`.github/CI.md`](../.github/CI.md). Các bước tiếp theo:

| Thứ tự | Việc | Điều kiện |
| --- | --- | --- |
| 1 | Bảo vệ `main`, bắt buộc check `CI status`. Bảo vệ tag `frontend-v*` bằng ruleset | làm được ngay |
| 2 | Quét secret, CodeQL, Dependabot, ghim action theo SHA | làm được ngay |
| 3 | ESLint thành cổng chặn, thêm Vitest và Playwright cho đăng nhập, đặt giá, thanh toán | sửa xong 35 lỗi |
| 4 | Testcontainers và ngưỡng coverage cho `products` | có test ở mục 3.7 |
| 5 | Gắn tag cho từng service backend theo cùng cách với frontend, build image, SBOM, ký image | OPS-1, OPS-3 |
| 6 | Tự triển khai staging, production cần người duyệt, rollback bằng cách chọn lại tag | có môi trường chạy |

## 6. Lộ trình

Cỡ việc: S là một PR nhỏ, M là vài PR, L là một chuỗi PR cần chuyển đổi dữ liệu.

### Giai đoạn 0: chặn lỗ hổng

**Đã làm xong**, mỗi mục có test hồi quy.

| Việc | Mã | Cỡ |
| --- | --- | --- |
| Lấy tiền từ đơn hàng, kiểm tra với Stripe trong `confirm-payment` (webhook ở giai đoạn 1) | PAY-1, 2 | S |
| Thống nhất loại tiền | PAY-3 | S |
| Xác thực chat | SEC-1 | M |
| Bỏ dữ liệu cá nhân khỏi hồ sơ công khai | SEC-3 | S |
| Bỏ log nhạy cảm, bỏ OTP khỏi response, giới hạn số lần thử | SEC-4, 5 | S |
| Bắt buộc `JWT_SECRET`, access token 15 phút | SEC-2 | S |
| Lọc HTML mô tả sản phẩm | SEC-6 | S |
| Chặn seller và người bị cấm đặt giá, ẩn giá tối đa | BID-4, 5, 11 | S |
| Bộ quét kết thúc phiên dựa vào MySQL, thay cho lịch trong RAM (làm luôn phần của giai đoạn 1) | BID-1, 3 | M |

Làm thêm vì phát hiện khi thử: email OTP đăng ký luôn bị bỏ vì thiếu `userName`;
gateway trả 403 thay vì 401 khi token hết hạn; frontend không đọc được phản hồi
bọc trong `data`; kết quả đặt giá báo sai giá và người dẫn đầu (`BID-7`).

Còn lại từ các mã trên: thu hồi token và xoay vòng refresh token (SEC-2, giai
đoạn 2), webhook (PAY-1), ràng buộc duy nhất trên `orders` (BID-3).

### Giai đoạn 1: đặt giá đúng

**Đã làm xong**, test ở mục 3.7 chạy trên MySQL và RabbitMQ thật trong CI. Những
chỗ khác với thiết kế ở mục 3:

- Thời gian lấy từ đồng hồ của service (`TimeUtils`), không phải `NOW(3)`, vì
  `ends_at` đang lưu theo giờ Việt Nam. Các máy chạy `products` phải đồng bộ giờ.
- Tiền là `BigDecimal` trong mọi phép tính, nhưng vẫn là `double` trên gRPC. Với
  VND và trần 1 tỷ thì không mất chính xác.
- Chuyển thẳng sang `proxy_bids`, không chạy song song hai cách tính như mục 3.8.
  Dữ liệu cũ được nạp trong migration `V2`.
- Chưa tự huỷ đơn khi người thắng không trả tiền: cần quyết định ở mục 7.

| Việc | Mã | Cỡ |
| --- | --- | --- |
| Đưa Flyway vào, chốt schema gốc | OPS-4 | M |
| Bộ test đồng thời, viết trước khi sửa | OPS-5 | M |
| `PriceCalculator` và `proxy_bids` | BID-2, 6, 7 | L |
| Ràng buộc duy nhất cho đơn hàng | BID-3 | S |
| Idempotency và kiểu tiền thập phân xuyên suốt | BID-8, 9 | M |
| Outbox, ack thủ công, dead-letter | BID-10 | M |
| Stripe webhook | PAY-1 | M |

**Xong khi:** toàn bộ test ở mục 3.7 xanh trong CI và `products` chạy được hai bản.

### Giai đoạn 2: sẵn sàng production

**Đã làm xong phần code.** Tiêu chí "triển khai staging từ tag" còn chờ một máy chủ.
Thay cho nó, CI dựng cả hệ thống từ image đúng như production rồi chạy trọn một
phiên đấu giá ([`smoke-test.sh`](../backend/deploy/smoke-test.sh)).

| Việc | Mã | Kết quả |
| --- | --- | --- |
| Cấu hình và health check | OPS-1, 2, 3 | Mọi địa chỉ lấy từ môi trường, profile `prod` không có mặc định, mỗi service có cổng quản lý riêng |
| Refresh token | SEC-2 | Lưu hash, xoay vòng, phát hiện dùng lại, thu hồi khi đăng xuất và đổi mật khẩu |
| gRPC | SEC-7 | Token nội bộ, deadline cho mọi lời gọi, chờ kết nối lại khi service khởi động lại |
| Rate limit | SEC-8 | Dùng chung qua Redis, theo tài khoản hoặc IP |
| Tài khoản DB | SEC-8 | Mỗi service một tài khoản. Không tài khoản nào sửa được `bids`, chỉ `user` đọc được hash mật khẩu |
| Metrics và cảnh báo | | Prometheus cho cả năm service, 7 cảnh báo có test |
| CI bước 1 tới 5 | OPS-3, 5, 6, 7 | Bảo vệ `main`, quét secret và lỗ hổng, Vitest, Playwright, coverage 80% cho code đấu giá, phát hành image kèm SBOM |

Khác với thiết kế ban đầu:

- Backend dùng **một** phiên bản `backend-v*` cho cả năm service, không phải mỗi
  service một tag, vì chúng chung hợp đồng gRPC và schema.
- Image có SBOM và provenance nhưng chưa ký bằng khoá riêng.

Chưa làm: mTLS, trace xuyên service, circuit breaker, ký token bằng RS256, chuyển
access token khỏi `localStorage`, đưa chat ra sau gateway, máy trạng thái đơn hàng.
Cần thêm từ bên ngoài: máy chủ staging, nơi nhận cảnh báo, nơi cất bản sao lưu.

Phát hiện thêm: frontend gọi `/api/{bidder,seller}/profile/ratings/{received,given,pending}`
nhưng backend chưa bao giờ có các đường dẫn này, nên phần đánh giá trong trang hồ
sơ luôn trống.

### Giai đoạn 3: mở rộng

**Đã làm xong phần code, trừ tự động triển khai**: việc đó cần một máy chủ.

| Việc | Kết quả |
| --- | --- |
| Đẩy giá theo thời gian thực | Outbox, RabbitMQ, gateway, server-sent events. Thay cho việc hỏi lại mỗi 5 giây |
| Phát hiện đẩy giá | Báo cáo cho admin: bidder bám một seller mà hiếm khi thắng. Không tự khoá ai |
| MFA | TOTP và mã khôi phục cho mọi tài khoản, bắt buộc với admin ở production, bật cho seller bằng `MFA_REQUIRED_ROLES` |
| Tách sở hữu dữ liệu | `products` không còn ghi vào bảng của chat và mất luôn quyền đó trong MySQL |
| Kiểm thử tải | `smoke-test.sh load`, kết quả ở [SYSTEM.md](SYSTEM.md#kiểm-tra-tải-và-diễn-tập-sự-cố) |
| Diễn tập sự cố, sao lưu | `smoke-test.sh drill` chạy trong CI, `backup.sh` để sao lưu và khôi phục |

Chưa làm: `products` và `notification` vẫn đọc thẳng bảng `users`, các service vẫn chung
một database. Báo cáo đẩy giá chưa so địa chỉ IP hay thiết bị, vì hệ thống không lưu chúng.

Phát hiện và sửa thêm: đăng nhập Google thất bại vẫn trả 200, trang sản phẩm lỗi khi sản
phẩm không có giá mua ngay (`NULL`), tham số ngoài giới hạn trả 500.

### Rà soát bổ sung

Rà lại toàn bộ code sau giai đoạn 3, tháng 12/2026. **Đã sửa**, có test:

| Mức | Vấn đề | Cách sửa |
| --- | --- | --- |
| P0 | Đánh giá không cần giao dịch, trong khi uy tín quyết định ai được đặt giá | Chỉ hai bên của đơn hàng được đánh giá |
| P0 | Đơn đã huỷ vẫn trả tiền được, đơn đã trả vẫn huỷ được | Trạng thái một chiều, khoá dòng đơn hàng, huỷ PaymentIntent |
| P1 | reCAPTCHA chỉ kiểm tra ở trình duyệt | Gateway hỏi Google |
| P1 | Ô reCAPTCHA có lúc không hiện vì script bị nạp hai lần, khi đó không đăng nhập được | Bỏ thẻ script thừa |
| P1 | `user` ngừng một lúc là mọi người bị đăng xuất | 503 thay cho 401, SPA chỉ bỏ phiên khi gặp 401 |
| P1 | Đăng nhập Google vào tài khoản chưa xác minh vẫn giữ mật khẩu của người đăng ký trước | Thay mật khẩu |
| P1 | Seller trả lời được câu hỏi trên sản phẩm của người khác | Kiểm tra chủ sản phẩm |
| P1 | Lỗi nội bộ hiện nguyên văn cho người dùng | `ClientMessage`, `GrpcErrorHandler.publicMessage` |
| P1 | Hai tab có thể tạo hai PaymentIntent | Idempotency key của Stripe |
| P1 | Loại ảnh tải lên lấy từ trình duyệt | Cloudinary kiểm tra nội dung |
| P2 | Service ngừng làm request dồn ứ ở gateway; Stripe và Google không có timeout phù hợp | Báo lỗi ngay sau 10 giây, đặt timeout |
| P2 | Container không giới hạn bộ nhớ và log | `SERVICE_MEMORY`, xoay vòng log |
| P2 | Không có CSP; cookie không có SameSite; thời gian đăng nhập lộ email nào có tài khoản | Đã thêm |

Chưa làm: hoàn tiền, access token ngoài `localStorage`, giới hạn tốc độ tin nhắn chat, mTLS,
tracing, RS256. Thư viện `xlsx` chưa có bản vá trên npm, chỉ dùng để xuất file.

## 7. Cần quyết định

| Câu hỏi | Đề xuất | Ảnh hưởng |
| --- | --- | --- |
| Loại tiền chính thức? | Đã áp dụng VND, đúng với giao diện hiện tại | PAY-3, cách lưu tiền |
| Bid đầu tiên tối thiểu là giá khởi điểm hay giá khởi điểm cộng một bước? | Đã áp dụng giá khởi điểm | Công thức ở mục 3.3 |
| Hiện giá tối đa sau khi phiên kết thúc? | Không, chỉ hiện giá thắng | BID-4 |
| Người thắng không trả tiền thì sao? | Huỷ đơn sau thời hạn, seller chọn mời người thứ hai hoặc đăng lại | Khi đó ràng buộc duy nhất trên `orders` phải tính theo đơn còn hiệu lực |
| Bidder chưa có đánh giá được đặt giá không? | Được, trừ khi seller tắt | Hiện luôn cho phép |
