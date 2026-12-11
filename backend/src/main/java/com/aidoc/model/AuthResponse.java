package com.aidoc.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthResponse {
    private String token;
    private String id;
    private String username;
    private String fullName;
    private String email;
    private String role;
    /** true khi tài khoản quản trị vẫn dùng mật khẩu mặc định -> giao diện yêu cầu đổi mật khẩu */
    private boolean passwordChangeRequired;
}
