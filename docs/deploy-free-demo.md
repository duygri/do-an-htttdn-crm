# Một luồng triển khai: local → Docker → Render

Code local và production dùng chung cấu hình an toàn trong `deploy/application.yml`, migration Flyway và Dockerfile. Profile `prod` chỉ thêm cookie Secure, reverse proxy và CORS theo PUBLIC_ORIGIN. File cấu hình riêng ở backend/src/main/resources/application.yml không được đóng gói và không bị ghi đè.

## Chạy local

Cần Java 21, Maven, Node 22 và PostgreSQL. Đặt DB_URL (JDBC), DB_USERNAME, DB_PASSWORD và JWT_SECRET tối thiểu 32 byte trong môi trường/IDE. Không có bí mật dự phòng; Spring Boot không tự đọc .env. Dùng khóa đã lưu an toàn, không tạo khóa mới mỗi lần khởi động.

- Backend: `cd backend`, `mvn spring-boot:run` (8080, hoặc SERVER_PORT).
- Frontend: `cd frontend`, `npm ci`, rồi chạy `npm run dev:user` (5173), `npm run dev:admin` (5174), `npm run dev:manager` (5175) ở các terminal riêng.
- Các Vite proxy /api và /healthz tới 8080; đổi VITE_BACKEND_URL nếu backend chạy cổng khác. VITE_API_BASE_URL chỉ cần khi cố ý dùng API ngoài. Không cần VITE_SAME_ORIGIN cho build/deploy.
- Database mới rỗng: Flyway tạo schema, không tạo khách hàng, tài khoản hoặc dữ liệu seed. Database cũ: làm đúng bước chuyển đổi bên dưới trước khi chạy backend mới.

## Database và Flyway

Nguồn schema duy nhất cho database mới là `backend/src/main/resources/db/migration/V1__baseline.sql`. SQL cũ ở database/ chỉ là tài liệu lịch sử; không chạy lại schema hoặc tất cả migration trên database có dữ liệu.

Mỗi thay đổi mới thêm một file V2__...sql, V3__...sql... trong cùng thư mục. Không sửa migration đã phát hành. Flyway kiểm tra checksum và chạy trước Hibernate validate; không dùng ddl-auto update. Không tự repair hoặc clean. Chỉ có thêm bảng kỹ thuật flyway_schema_history.

### Chuyển database hiện tại (một lần)

1. Ghi nhận commit Live, sao lưu riêng và thử khôi phục bản sao; không commit backup hoặc thông tin kết nối.
2. Kiểm tra schema đã tương ứng với bản trước Flyway (`c93a789`), bao gồm hạng khách hàng và biến thể. Nếu chưa đủ, hoàn tất nâng cấp bằng bản cũ đã kiểm chứng trước. Không baseline một schema thiếu.
3. Thử chuyển trên bản sao. Database có dữ liệu mặc định sẽ bị từ chối nếu chưa có lịch sử Flyway; đây là cơ chế bảo vệ, không phải lỗi cần bỏ qua.
4. Chỉ khi đã kiểm tra, đặt FLYWAY_ADOPT_EXISTING=true cho lần deploy chuyển đổi. Database được đánh dấu baseline phiên bản 1; V1 không chạy lại trên dữ liệu cũ.
5. Xác nhận Live, dữ liệu và flyway_schema_history; gỡ cờ hoặc đặt false, khởi động lại và xác nhận không có migration chạy lại. Sau này giữ mặc định false.

## Deploy đúng dịch vụ đang dùng

Website: https://anhlonshop.onrender.com ; Admin /admin/login ; Manager /manager/login. Không tạo lại dịch vụ cũ, không đổi tên miền hoặc nâng gói.

Dockerfile là cách đóng gói production duy nhất. Nó build React, đóng frontend và backend vào một jar rồi chạy Java 21 bằng user không có quyền root. Render cấp PORT; image kích hoạt profile prod. Khóa và kết nối Neon SSL vẫn lấy từ Environment của dịch vụ, không từ repo.

Biến bắt buộc: DB_URL (Neon JDBC với sslmode=require), DB_USERNAME, DB_PASSWORD, JWT_SECRET, PUBLIC_ORIGIN=https://anhlonshop.onrender.com. Giữ nguyên cấu hình Brevo/Cloudinary và các cờ vận hành hiện có. PayOS chỉ hoạt động khi được cấu hình PAYOS_CLIENT_ID, PAYOS_API_KEY, PAYOS_CHECKSUM_KEY; không thêm khóa thật để thử. Tự hủy PayOS và khôi phục mật khẩu development mặc định tắt.

Database mới có thể bật BOOTSTRAP_ADMIN_ENABLED và nhập BOOTSTRAP_ADMIN_EMAIL/BOOTSTRAP_ADMIN_PASSWORD riêng (ít nhất 16 ký tự, tối đa 72 byte UTF-8). Sau khi tạo được Admin, tắt cờ và gỡ mật khẩu bootstrap. Không có mật khẩu mặc định, không reset tài khoản hiện có.

Quy trình cập nhật: chạy test → push cùng nhánh dịch vụ theo dõi → chờ CI qua → Deploy latest commit → xác nhận đúng commit Live và /healthz. Với thay đổi schema, chuẩn bị backup và kiểm tra tương thích trước. Không tự rollback/xóa bảng hoặc lịch sử; chỉ quay lại ứng dụng tương thích nếu cần.

## Kiểm tra

- Backend: `mvn test -q`; frontend: `npm test`, `npm run build`.
- CI thêm PostgreSQL thực cho Flyway: database mới, baseline rõ ràng, checksum sai, migration lỗi rollback và từ chối database không xác định.
- `bash scripts/check-image.sh` cần Docker: build đúng image, chạy với PostgreSQL riêng, kiểm tra trang ba portal/API và restart giữ dữ liệu. Script chỉ xóa các container/network thử do nó tạo.
- Kiểm tra URL trực tiếp/refresh, phiên riêng ba portal, cookie HTTPS, ảnh đính kèm và các luồng CRM với dữ liệu giả. Không đặt đơn hoặc gửi email thật để test production.

Render Free có thể ngủ; worker nhắc việc/email không bảo đảm chạy đúng giờ khi máy chủ ngủ. Không thay nhà cung cấp hoặc mua gói để che giới hạn này.

## Kết quả xác minh — 01/12/2026

- Frontend: 430 test qua và build qua, không cần VITE_SAME_ORIGIN.
- Backend local: 487 test, không lỗi/thất bại; 15 test theo môi trường bỏ qua. Năm test Flyway được chạy riêng trên PostgreSQL 18.4 và đều qua; không có dữ liệu thật.
- CI của bản runtime `9247c9b`: backend, frontend, docs, Docker smoke và gate đều success: https://github.com/duygri/do-an-htttdn-crm/actions/runs/46598160880 . Docker smoke dùng PostgreSQL 17, build đúng Dockerfile, kiểm tra API/SPA/auth và giữ dữ liệu sau restart.
- Ba Vite 5173/5174/5175 cùng proxy /healthz và /api/products tới backend QA thành công. Cookie của ba vai trò giữ path riêng, local không Secure; profile prod có Secure/HttpOnly. Jar mới chỉ chứa một SQL migration V1.
- Code local được đồng bộ từ nhánh deploy; cấu hình bí mật local và seed riêng không bị đổi hoặc đóng gói. Không tạo đơn, chuyển tiền hay gửi email thật để thử.
- Chuyển Flyway trên Neon và deploy anhlonshop phải được kiểm tra riêng sau khi đăng nhập dashboard và hoàn thành sao lưu/preflight; kết quả trên không thay thế bước này.
