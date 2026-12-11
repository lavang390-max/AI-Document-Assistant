# ĐỒ ÁN CƠ SỞ 4: HỆ THỐNG HỎI ĐÁP TÀI LIỆU THÔNG MINH SỬ DỤNG TRÍ TUỆ NHÂN TẠO (AI DOCUMENT ASSISTANT)

> **Mô hình kiến trúc**: Client – Server  
> **Backend**: Java 17 / Spring Boot 3 + Spring Security JWT + Google Gemini AI (`gemini-3.8-flash` mức `HIGH`, dự phòng `gemini-3.5-flash-lite`) + Apache PDFBox / POI  
> **Frontend**: React + TypeScript + Vite + Tailwind CSS + Server-Sent Events (SSE) + Markdown GFM  
> **Cơ chế AI**: Retrieval-Augmented Generation (RAG) + Gemini Embeddings (`gemini-embedding-001`) + Cosine Similarity  

---

## 🎯 1. Năm Mục Tiêu Chính Của Hệ Thống

1. **Quản lý tài liệu cá nhân**: Cho phép người dùng đăng ký, đăng nhập, tải lên, xem tóm tắt tự động bằng AI, xem chi tiết các chunks và xóa tài liệu thuộc sở hữu của mình.
2. **Trích xuất nội dung đa định dạng**:
   - Đọc và bóc tách chính xác từ `PDF` (Apache PDFBox + **Gemini Multimodal OCR** song song cho trang PDF scan), `Word DOCX`, `PowerPoint PPTX` (theo slide, bảng & speaker notes), `Excel XLSX` (Apache POI), `CSV` và `TXT`/`MD`.
3. **Tìm kiếm ngữ nghĩa (Semantic Search)**:
   - Vector hóa hàng loạt bằng `:batchEmbedContents` song song (`gemini-embedding-001`, 3072 chiều), lưu bền vững xuống disk và kết hợp Cosine Similarity + keyword boost.
4. **Hỏi đáp thông minh bằng AI (RAG Q&A) & Hội thoại nhiều lượt**:
   - Hỗ trợ lịch sử hội thoại nhiều lượt (`conversationHistory`) và viết lại truy vấn nối tiếp (Query Rewriting).
   - 4 chế độ suy luận linh hoạt:
     - 🎯 **Hỏi đáp nội dung** (`qa`): Trả lời chính xác, mạch lạc dựa trên tài liệu.
     - 📝 **Tóm tắt tài liệu** (`summarize`): Bao quát nội dung toàn tài liệu, trích xuất luận điểm cốt lõi và số liệu.
     - 💡 **Giải thích chi tiết** (`explain`): Phân tích cặn kẽ khái niệm, quy trình và thuật ngữ chuyên môn.
     - ⚖️ **So sánh đối chiếu** (`compare`): Đối chiếu các phương án, tiêu chuẩn hoặc tài liệu theo bảng Markdown trực quan.
5. **Truy xuất nguồn minh bạch (Citations & Source Badges)**:
   - Hiển thị rõ ràng tên tài liệu, số trang / slide, số thứ tự đoạn và đoạn trích dẫn gốc làm căn cứ cho câu trả lời.
   - **Chống ảo giác (Anti-hallucination)**: Giúp người dùng xác minh tính chính xác, ngăn chặn hiện tượng AI tự suy diễn thông tin ngoài tài liệu.

---

## 🔒 2. Nguyên Tắc Thiết Kế Bảo Mật & Kiểm Soát Quyền Truy Cập

> **Nguyên tắc cốt lõi**: *"Mô hình AI không được phép tìm kiếm trên toàn bộ dữ liệu của hệ thống mà bỏ qua quyền truy cập do Server kiểm soát."*

- **Xác thực JWT Stateless**: Mọi request tới API tài liệu, chat và hội thoại đều được xác thực danh tính và phân quyền (`ROLE_USER` / `ROLE_ADMIN`) qua Bearer Token.
- **Cách ly dữ liệu người dùng (User Data Isolation)**:
  - Khi tìm kiếm ngữ cảnh cho câu hỏi RAG, bộ truy xuất (`VectorStoreService`) **chỉ tìm kiếm trên các vector chunks thuộc quyền sở hữu của chính người dùng đó** (`userId.equals(chunk.getUserId())`).
  - Lịch sử hội thoại (`ConversationService`) kiểm tra quyền sở hữu khi đọc, cập nhật và xóa — ngăn tuyệt đối người dùng khác xem hoặc ghi đè dữ liệu.
- **Bảo vệ API Key**:
  - `application.yml` không lưu cứng API Key (đọc từ biến môi trường `GEMINI_API_KEY` hoặc file cục bộ `backend/application-local.yml` được bỏ qua trong `.gitignore`).

---

## 🏛️ 3. Luồng Xử Lý Khi Đặt Câu Hỏi (Flowchart)

```mermaid
sequenceDiagram
    autonumber
    actor User as Người dùng
    participant Client as Web Client (React)
    participant Server as Server (Spring Boot)
    participant Sec as Spring Security (JWT)
    participant Retriever as Vector Retriever
    participant LLM as Google Gemini AI (RAG)

    User->>Client: 1. Nhập câu hỏi & chọn chế độ (Hỏi đáp / Tóm tắt / Giải thích / So sánh)
    Client->>Server: 2. Gửi câu hỏi + conversationHistory qua SSE (/api/chat/stream) kèm JWT
    Server->>Sec: 3. Kiểm tra danh tính & xác thực quyền truy cập
    Sec-->>Server: Xác thực thành công (userId, role)
    Server->>Retriever: 4. Query rewrite (nếu hỏi nối tiếp) -> Embed -> Tìm Top-K chunks theo userId
    Retriever-->>Server: Trả về các đoạn văn bản phù hợp & số trang/slide
    Server->>LLM: 5. Ghép prompt hệ thống, lịch sử chat & ngữ cảnh trích dẫn (thinkingLevel=HIGH)
    LLM-->>Server: 6. Stream tokens thời gian thực (tự dự phòng model nếu quá tải)
    Server-->>Client: 7. Stream JSON tokens & danh sách Citations (trang/slide, đoạn, file)
    Client-->>User: Hiển thị Markdown mượt mà và lưu vào lịch sử hội thoại
```

---

## 👥 4. Đăng Ký & Đăng Nhập Tài Khoản Cá Nhân

- Khi truy cập hệ thống lần đầu, người dùng thực hiện **Đăng ký tài khoản mới** (hoặc **Đăng nhập**) để mở không gian làm việc riêng biệt.
- Mỗi tài khoản có kho tài liệu, vector index và lịch sử hội thoại cách ly hoàn toàn qua xác thực JWT.

---

## 🛡️ Trang Quản Trị Hệ Thống (ROLE_ADMIN)

Đăng nhập bằng tài khoản quản trị (mặc định `admin` / `admin123`, hệ thống sẽ yêu cầu đổi mật khẩu mặc định ngay lần đăng nhập đầu) → mục **Quản Trị Hệ Thống** ở thanh bên. Tài khoản quản trị chỉ dùng để quản trị, không tải tài liệu hay hỏi đáp:
- **Tổng quan**: số người dùng, tài liệu, vector chunks, câu hỏi đã hỏi, dung lượng, biểu đồ tải lên 7 ngày, phân bố định dạng, sức khỏe chỉ mục vector (kèm nút lập chỉ mục lại).
- **Người dùng**: cấp/thu hồi quyền quản trị, đặt lại mật khẩu, xóa tài khoản (kèm toàn bộ tài liệu, vector, hội thoại). Không thể tự hạ quyền/tự xóa, và hệ thống luôn giữ ít nhất 1 quản trị viên.
- **Tài liệu**: xem metadata mọi tài liệu và xóa khi cần. Quản trị viên **không** đọc nội dung hay hỏi đáp trên tài liệu của người khác (giữ nguyên nguyên tắc cách ly dữ liệu).
- **Cấu hình AI**: đổi model Gemini (hệ thống gọi thử trước khi lưu, từ chối model không tồn tại/đã ngừng cung cấp), mức suy luận, API Key, kiểm tra kết nối (báo rõ model chính lỗi gì và model dự phòng nào đang trả lời). Thay đổi được lưu vào `backend/data/runtime-config.json` (đã .gitignore).

Cơ chế vận hành ổn định với Gemini:
- Model chính lỗi (quá tải 503/429, timeout, 404) → tự chuyển lần lượt sang `gemini-3.5-flash-lite`, `gemini-3.1-flash-lite`, `gemini-3.6-flash`, `gemini-3.5-flash`; model lỗi được tạm bỏ qua 3 phút (30 phút nếu 404) để người dùng không phải chờ lại. Giao diện chat hiển thị thông báo khi đang chuyển model.
- API Key được gửi qua header `x-goog-api-key` (không nằm trong URL nên không lộ ra log/thông báo lỗi).
- Mỗi người dùng tối đa 15 câu hỏi/phút (`app.chat.max-questions-per-minute`, 0 = không giới hạn).
- Các đoạn văn phải dùng vector TF-IDF dự phòng (khi Gemini Embedding lỗi) được tự động index lại bằng Gemini mỗi 15 phút (`app.embedding.auto-reindex`).
- Mọi tài khoản có thể tự đổi mật khẩu qua biểu tượng chìa khóa cạnh tên tài khoản (`PUT /api/auth/password`).

API tương ứng: `/api/admin/**` (chỉ `ROLE_ADMIN`). Vai trò được đọc lại từ kho người dùng mỗi request nên đổi quyền/xóa tài khoản có hiệu lực ngay.

---

## 🚀 5. Hướng Dẫn Cấu Hình & Khởi Động Dự Án

### Cấu hình Google Gemini API Key
- Tạo file `backend/application-local.yml` (được `.gitignore` bỏ qua khi đẩy Git):
  ```yaml
  gemini:
    api-key: YOUR_GEMINI_API_KEY
  ```
- Hoặc thiết lập biến môi trường hệ thống `GEMINI_API_KEY`.

### Cách 1: Chạy trực tiếp 1-Click trong IntelliJ IDEA (Khuyên dùng)
- Chọn cấu hình **`AiDocumentAssistantApplication`** và nhấn **Run** (nút tam giác xanh).
- Spring Boot sẽ khởi động Backend (`8080`, tích hợp sẵn giao diện tĩnh) đồng thời tự bật Vite Frontend (`5173`) và tự tắt cùng khi bấm Stop.

### Cách 2: Chạy bằng Script (`run-all.bat`)
Chạy file [run-all.bat](file:///d:/Do%20an%20co%20s%204/AI%20Document%20Assistant/run-all.bat) tại thư mục gốc của dự án.

### Địa chỉ truy cập
- **Frontend Web UI (Vite Dev)**: [http://localhost:5173](http://localhost:5173)
- **Web UI tích hợp trên Backend**: [http://localhost:8080](http://localhost:8080)
- **Swagger OpenAPI Documentation**: [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
