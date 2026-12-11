package com.aidoc.service;

import com.aidoc.model.AuthResponse;
import com.aidoc.model.LoginRequest;
import com.aidoc.model.RegisterRequest;
import com.aidoc.model.User;
import com.aidoc.security.JwtTokenProvider;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final ObjectMapper objectMapper;

    @Value("${storage.upload-dir:data/uploads}")
    private String baseStorageDir;

    private final Map<String, User> userMap = new ConcurrentHashMap<>();
    private Path usersFilePath;

    @PostConstruct
    public void init() {
        try {
            Path baseDir = Paths.get(baseStorageDir).toAbsolutePath().normalize().getParent();
            if (baseDir == null) {
                baseDir = Paths.get("data").toAbsolutePath();
            }
            if (!Files.exists(baseDir)) {
                Files.createDirectories(baseDir);
            }
            usersFilePath = baseDir.resolve("users.json");
            loadUsers();

            // Khởi tạo tài khoản mẫu nếu chưa có người dùng nào
            if (userMap.isEmpty()) {
                seedDefaultUsers();
            }
        } catch (Exception e) {
            log.error("Failed to initialize user service: {}", e.getMessage(), e);
        }
    }

    private void seedDefaultUsers() {
        User admin = User.builder()
                .id(UUID.randomUUID().toString())
                .username("admin")
                .password(passwordEncoder.encode("admin123"))
                .fullName("Quản Trị Viên")
                .email("admin@aidoc.edu.vn")
                .role("ROLE_ADMIN")
                .createdAt(LocalDateTime.now())
                .build();

        User student = User.builder()
                .id(UUID.randomUUID().toString())
                .username("sinhvien")
                .password(passwordEncoder.encode("123456"))
                .fullName("Nguyễn Văn Sinh Viên")
                .email("sinhvien@aidoc.edu.vn")
                .role("ROLE_USER")
                .createdAt(LocalDateTime.now())
                .build();

        userMap.put(admin.getUsername().toLowerCase(), admin);
        userMap.put(student.getUsername().toLowerCase(), student);
        saveUsers();
        log.info("Seeded default users: admin/admin123, sinhvien/123456");
    }

    public AuthResponse register(RegisterRequest req) {
        String usernameLower = req.getUsername().trim().toLowerCase();
        if (userMap.containsKey(usernameLower)) {
            throw new IllegalArgumentException("Tên đăng nhập '" + req.getUsername() + "' đã tồn tại");
        }

        User newUser = User.builder()
                .id(UUID.randomUUID().toString())
                .username(req.getUsername().trim())
                .password(passwordEncoder.encode(req.getPassword()))
                .fullName(req.getFullName().trim())
                .email(req.getEmail() != null ? req.getEmail().trim() : "")
                .role("ROLE_USER")
                .createdAt(LocalDateTime.now())
                .build();

        userMap.put(usernameLower, newUser);
        saveUsers();
        log.info("Registered new user: {}", newUser.getUsername());

        String token = tokenProvider.generateToken(newUser.getId(), newUser.getUsername(), newUser.getRole());
        return AuthResponse.builder()
                .token(token)
                .id(newUser.getId())
                .username(newUser.getUsername())
                .fullName(newUser.getFullName())
                .email(newUser.getEmail())
                .role(newUser.getRole())
                .build();
    }

    public AuthResponse login(LoginRequest req) {
        String usernameLower = req.getUsername().trim().toLowerCase();
        User user = userMap.get(usernameLower);

        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPassword())) {
            throw new IllegalArgumentException("Tên đăng nhập hoặc mật khẩu không chính xác");
        }

        String token = tokenProvider.generateToken(user.getId(), user.getUsername(), user.getRole());
        return AuthResponse.builder()
                .token(token)
                .id(user.getId())
                .username(user.getUsername())
                .fullName(user.getFullName())
                .email(user.getEmail())
                .role(user.getRole())
                .passwordChangeRequired(isPasswordChangeRequired(user))
                .build();
    }

    /** Mật khẩu mặc định được seed sẵn cho tài khoản quản trị (công khai trong README) -> bắt buộc đổi. */
    private static final String DEFAULT_ADMIN_PASSWORD = "admin123";

    public boolean isPasswordChangeRequired(User user) {
        return user != null && "ROLE_ADMIN".equals(user.getRole())
                && user.getPassword() != null
                && passwordEncoder.matches(DEFAULT_ADMIN_PASSWORD, user.getPassword());
    }

    /** Người dùng tự đổi mật khẩu của chính mình (phải nhập đúng mật khẩu hiện tại). */
    public synchronized void changeOwnPassword(String userId, String currentPassword, String newPassword) {
        User user = getUserById(userId);
        if (user == null) {
            throw new NoSuchElementException("Không tìm thấy người dùng");
        }
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new IllegalArgumentException("Mật khẩu hiện tại không chính xác");
        }
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("Mật khẩu mới tối thiểu 6 ký tự");
        }
        if (newPassword.equals(currentPassword)) {
            throw new IllegalArgumentException("Mật khẩu mới phải khác mật khẩu hiện tại");
        }
        if ("ROLE_ADMIN".equals(user.getRole()) && DEFAULT_ADMIN_PASSWORD.equals(newPassword)) {
            throw new IllegalArgumentException("Không được dùng lại mật khẩu mặc định cho tài khoản quản trị");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        saveUsers();
        log.info("User {} changed their password", user.getUsername());
    }

    public User getUserById(String id) {
        if (id == null) return null;
        return userMap.values().stream()
                .filter(u -> id.equals(u.getId()))
                .findFirst()
                .orElse(null);
    }

    public User getUserByUsername(String username) {
        if (username == null) return null;
        return userMap.get(username.trim().toLowerCase());
    }

    // ======================= QUẢN TRỊ NGƯỜI DÙNG (ADMIN) =======================

    public List<User> getAllUsers() {
        List<User> list = new ArrayList<>(userMap.values());
        list.sort(Comparator.comparing(User::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        return list;
    }

    public long countAdmins() {
        return userMap.values().stream().filter(u -> "ROLE_ADMIN".equals(u.getRole())).count();
    }

    public synchronized User updateRole(String actingUserId, String targetUserId, String role) {
        String normalized = role == null ? "" : role.trim().toUpperCase();
        if (!normalized.startsWith("ROLE_")) {
            normalized = "ROLE_" + normalized;
        }
        if (!"ROLE_ADMIN".equals(normalized) && !"ROLE_USER".equals(normalized)) {
            throw new IllegalArgumentException("Vai trò không hợp lệ. Chỉ chấp nhận ROLE_USER hoặc ROLE_ADMIN");
        }
        User target = getUserById(targetUserId);
        if (target == null) {
            throw new NoSuchElementException("Không tìm thấy người dùng");
        }
        if (target.getId().equals(actingUserId) && !"ROLE_ADMIN".equals(normalized)) {
            throw new IllegalArgumentException("Bạn không thể tự hạ quyền quản trị của chính mình");
        }
        if ("ROLE_ADMIN".equals(target.getRole()) && "ROLE_USER".equals(normalized) && countAdmins() <= 1) {
            throw new IllegalArgumentException("Hệ thống phải còn ít nhất một quản trị viên");
        }
        target.setRole(normalized);
        saveUsers();
        log.info("User {} role changed to {} by {}", target.getUsername(), normalized, actingUserId);
        return target;
    }

    public synchronized User deleteUser(String actingUserId, String targetUserId) {
        User target = getUserById(targetUserId);
        if (target == null) {
            throw new NoSuchElementException("Không tìm thấy người dùng");
        }
        if (target.getId().equals(actingUserId)) {
            throw new IllegalArgumentException("Bạn không thể tự xóa tài khoản đang đăng nhập");
        }
        if ("ROLE_ADMIN".equals(target.getRole()) && countAdmins() <= 1) {
            throw new IllegalArgumentException("Không thể xóa quản trị viên cuối cùng của hệ thống");
        }
        userMap.remove(target.getUsername().toLowerCase());
        saveUsers();
        log.info("User {} deleted by {}", target.getUsername(), actingUserId);
        return target;
    }

    public synchronized void resetPassword(String targetUserId, String newPassword) {
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("Mật khẩu mới tối thiểu 6 ký tự");
        }
        User target = getUserById(targetUserId);
        if (target == null) {
            throw new NoSuchElementException("Không tìm thấy người dùng");
        }
        target.setPassword(passwordEncoder.encode(newPassword));
        saveUsers();
        log.info("Password reset for user {}", target.getUsername());
    }

    private synchronized void saveUsers() {
        try {
            if (usersFilePath != null) {
                objectMapper.writerWithDefaultPrettyPrinter().writeValue(usersFilePath.toFile(), new ArrayList<>(userMap.values()));
            }
        } catch (IOException e) {
            log.error("Failed to save users: {}", e.getMessage(), e);
        }
    }

    private synchronized void loadUsers() {
        if (usersFilePath == null || !Files.exists(usersFilePath)) return;
        try {
            List<User> list = objectMapper.readValue(usersFilePath.toFile(), new TypeReference<List<User>>() {});
            boolean needResave = false;
            for (User u : list) {
                if (u.getPassword() == null || u.getPassword().trim().isEmpty()) {
                    if ("admin".equalsIgnoreCase(u.getUsername())) {
                        u.setPassword(passwordEncoder.encode("admin123"));
                    } else {
                        u.setPassword(passwordEncoder.encode("123456"));
                    }
                    needResave = true;
                }
                userMap.put(u.getUsername().toLowerCase(), u);
            }
            if (needResave) {
                saveUsers();
            }
            log.info("Loaded {} users from storage", list.size());
        } catch (IOException e) {
            log.warn("Failed to load users: {}", e.getMessage());
        }
    }
}
