package com.aidoc.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {
    private String id;
    private String username;
    
    private String password;
    
    private String fullName;
    private String email;
    private String role; // "ROLE_USER", "ROLE_ADMIN"
    private LocalDateTime createdAt;
}
