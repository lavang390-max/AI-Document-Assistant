package com.aidoc.config;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Slf4j
@Component
public class FrontendRunnerService {

    @Value("${app.frontend.auto-start:true}")
    private boolean autoStartFrontend;

    @Value("${app.frontend.port:5173}")
    private int frontendPort;

    @Value("${server.port:8080}")
    private int serverPort;

    private volatile Process frontendProcess;

    @EventListener(ApplicationReadyEvent.class)
    public void startFrontendIfNeeded() {
        boolean frontendRunning = isPortOpen("127.0.0.1", frontendPort);

        if (autoStartFrontend && !frontendRunning) {
            Path frontendDir = resolveFrontendDir();
            if (frontendDir != null && Files.exists(frontendDir.resolve("node_modules"))) {
                launchViteDevServer(frontendDir);
            } else if (frontendDir != null) {
                log.warn("Không thấy thư mục node_modules trong {}. Dùng giao diện tích hợp tại http://localhost:{}",
                        frontendDir, serverPort);
            }
        }

        Runtime.getRuntime().addShutdownHook(new Thread(this::stopFrontend));
        printReadyBanner();
    }

    private void launchViteDevServer(Path frontendDir) {
        try {
            boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
            ProcessBuilder pb = isWindows
                    ? new ProcessBuilder("cmd.exe", "/c", "npm.cmd", "run", "dev", "--", "--port", String.valueOf(frontendPort))
                    : new ProcessBuilder("npm", "run", "dev", "--", "--port", String.valueOf(frontendPort));

            pb.directory(frontendDir.toFile());
            pb.redirectErrorStream(true);
            frontendProcess = pb.start();

            Thread logThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(frontendProcess.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (!line.isBlank()) {
                            log.info("[Frontend] {}", line);
                        }
                    }
                } catch (Exception ignored) {}
            }, "frontend-vite-logger");
            logThread.setDaemon(true);
            logThread.start();

            log.info("Đã tự động khởi chạy Frontend Vite dev server từ {}", frontendDir);
        } catch (Exception e) {
            log.warn("Không thể tự khởi chạy Vite dev server ({}). Giao diện vẫn truy cập được tại http://localhost:{}",
                    e.getMessage(), serverPort);
        }
    }

    @PreDestroy
    public void stopFrontend() {
        Process proc = frontendProcess;
        if (proc != null && proc.isAlive()) {
            try {
                proc.descendants().forEach(ProcessHandle::destroyForcibly);
                proc.destroyForcibly();
                log.info("Đã dừng Frontend Vite dev server.");
            } catch (Exception ignored) {}
        }
    }

    private Path resolveFrontendDir() {
        Path[] candidates = new Path[]{
                Paths.get("../frontend").toAbsolutePath().normalize(),
                Paths.get("frontend").toAbsolutePath().normalize()
        };
        for (Path p : candidates) {
            if (Files.exists(p.resolve("package.json"))) {
                return p;
            }
        }
        return null;
    }

    private boolean isPortOpen(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 250);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void printReadyBanner() {
        File distIndex = new File("../frontend/dist/index.html");
        boolean hasDist = distIndex.exists() || new File("frontend/dist/index.html").exists();
        log.info("========================================================");
        log.info(" AI DOCUMENT ASSISTANT DA SAN SANG!");
        if (autoStartFrontend || isPortOpen("127.0.0.1", frontendPort)) {
            log.info(" - Giao dien Web (Vite):     http://localhost:{}", frontendPort);
        }
        if (hasDist) {
            log.info(" - Giao dien Web (Tich hop): http://localhost:{}", serverPort);
        }
        log.info(" - Swagger API Docs:         http://localhost:{}/swagger-ui.html", serverPort);
        log.info("========================================================");
    }
}

