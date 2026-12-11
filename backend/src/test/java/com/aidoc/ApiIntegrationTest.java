package com.aidoc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "gemini.api-key=",
        "app.frontend.auto-start=false",
        "storage.upload-dir=target/test-data/uploads",
        "storage.vector-dir=target/test-data/vectors"
})
class ApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String loginAndGetToken(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of("username", username, "password", password));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.get("token").asText();
    }

    @Test
    void authAndRoleEnforcement_workCorrectly() throws Exception {
        String studentToken = loginAndGetToken("sinhvien", "123456");
        String adminToken = loginAndGetToken("admin", "admin123");

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ROLE_USER"));

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ROLE_ADMIN"))
                // Tài khoản quản trị còn mật khẩu mặc định -> giao diện phải yêu cầu đổi
                .andExpect(jsonPath("$.passwordChangeRequired").value(true));
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + studentToken))
                .andExpect(jsonPath("$.passwordChangeRequired").value(false));

        // Non-admin cannot change runtime model or API key
        mockMvc.perform(post("/api/config/model")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"model\":\"gemini-3.5-flash-lite\"}"))
                .andExpect(status().isForbidden());

        // Admin can update model
        mockMvc.perform(post("/api/config/model")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"model\":\"gemini-3.8-flash\",\"thinkingLevel\":\"HIGH\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentModel").value("gemini-3.8-flash"));

        // Register validation returns clear Vietnamese error message via GlobalExceptionHandler
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ab\",\"password\":\"123\",\"fullName\":\"Nguyen Van A\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").isString())
                .andExpect(jsonPath("$.fieldErrors.username").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
    }

    @Test
    void adminEndpoints_requireAdminRole_andExposeSystemData() throws Exception {
        String studentToken = loginAndGetToken("sinhvien", "123456");
        String adminToken = loginAndGetToken("admin", "admin123");

        // Người dùng thường bị chặn khỏi API quản trị
        mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
        // Chưa đăng nhập
        mockMvc.perform(get("/api/admin/stats"))
                .andExpect(status().isUnauthorized());

        // Quản trị viên xem được thống kê, người dùng (không lộ mật khẩu) và danh sách tài liệu
        mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").isNumber())
                .andExpect(jsonPath("$.ai.model").isString());

        MvcResult usersRes = mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").exists())
                .andExpect(jsonPath("$[0].password").doesNotExist())
                .andReturn();

        mockMvc.perform(get("/api/admin/documents").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Không thể tự hạ quyền / tự xóa chính mình
        String adminId = null;
        for (JsonNode u : objectMapper.readTree(usersRes.getResponse().getContentAsString())) {
            if ("admin".equals(u.get("username").asText())) adminId = u.get("id").asText();
        }
        mockMvc.perform(put("/api/admin/users/" + adminId + "/role")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ROLE_USER\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/admin/users/" + adminId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // Tạo người dùng tạm, xóa bởi admin -> token cũ của người đó mất hiệu lực ngay
        String uname = "tmp" + System.currentTimeMillis() % 100000;
        MvcResult reg = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + uname + "\",\"password\":\"123456\",\"fullName\":\"Tam Thoi\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode regNode = objectMapper.readTree(reg.getResponse().getContentAsString());
        String tmpToken = regNode.get("token").asText();
        String tmpId = regNode.get("id").asText();

        mockMvc.perform(delete("/api/admin/users/" + tmpId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/documents").header("Authorization", "Bearer " + tmpToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void documentUploadValidationAndIsolation_andOfflineChat() throws Exception {
        String studentToken = loginAndGetToken("sinhvien", "123456");
        String adminToken = loginAndGetToken("admin", "admin123");

        // 1. Reject empty file
        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]);
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(emptyFile)
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest());

        // 2. Reject whitespace-only document (0 extractable chunks)
        MockMultipartFile blankFile = new MockMultipartFile("file", "blank.txt", "text/plain", "   \n  ".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(blankFile)
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest());

        // 3. Reject unsupported binary file
        MockMultipartFile zipFile = new MockMultipartFile("file", "test.zip", "application/zip", new byte[]{1, 2, 3});
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(zipFile)
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest());

        // 4. Upload valid document as student
        MockMultipartFile validFile = new MockMultipartFile(
                "file",
                "quy_dinh_test.txt",
                "text/plain",
                "Sinh vien can dat toi thieu 140 tin chi va GPA tu 2.0 tro len de tot nghiep.".getBytes(StandardCharsets.UTF_8)
        );
        MvcResult uploadRes = mockMvc.perform(multipart("/api/documents/upload")
                        .file(validFile)
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.chunkCount").value(1))
                .andReturn();
        String docId = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).get("id").asText();

        // 5. Admin account is management-only: cannot read documents, delete via user API, or chat
        mockMvc.perform(get("/api/documents/" + docId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/documents/" + docId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"tin chi\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/conversations")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        // 6. Chat validation: reject blank message
        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"   \"}"))
                .andExpect(status().isBadRequest());

        // 7. Student can query their document (offline retrieval mode in test)
        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"tin chi tot nghiep\",\"documentId\":\"" + docId + "\",\"mode\":\"qa\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contextFound").value(true))
                .andExpect(jsonPath("$.answer", containsString("140 tin chi")));

        // 8. Clean up uploaded test document
        mockMvc.perform(delete("/api/documents/" + docId)
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk());
    }

    @Test
    void userCanChangeOwnPassword() throws Exception {
        String username = "pw_" + System.nanoTime();
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "username", username, "password", "matkhau1", "fullName", "Test Password"))))
                .andExpect(status().isCreated());
        String token = loginAndGetToken(username, "matkhau1");

        mockMvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"sai-mat-khau\",\"newPassword\":\"matkhau2\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"matkhau1\",\"newPassword\":\"123\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"matkhau1\",\"newPassword\":\"matkhau2\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"matkhau1\",\"newPassword\":\"matkhau2\"}"))
                .andExpect(status().isOk());

        loginAndGetToken(username, "matkhau2");
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("username", username, "password", "matkhau1"))))
                .andExpect(status().isUnauthorized());
    }
}
