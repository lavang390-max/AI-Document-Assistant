package com.aidoc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class AiDocumentAssistantApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiDocumentAssistantApplication.class, args);
    }
}
