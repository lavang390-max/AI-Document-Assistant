@echo off
chcp 65001 >nul
echo ===================================================================
echo   KHOI DONG TOAN BO HE THONG AI DOCUMENT ASSISTANT (CLIENT-SERVER)
echo ===================================================================
echo 1. Backend Spring Boot: http://localhost:8080 (Swagger: /swagger-ui.html)
echo 2. Frontend React Vite:  http://localhost:5173
echo.
echo Dang khoi dong Backend va Frontend trong 2 cua so rieng biet...
echo.

start "Backend Spring Boot" cmd /k ""%~dp0run-backend.bat" --app.frontend.auto-start=false"
timeout /t 3 /nobreak >nul
start "Frontend React Client" cmd /k "%~dp0run-frontend.bat"

echo Da khoi dong ca 2 tien trinh!
pause
