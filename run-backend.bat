@echo off
chcp 65001 >nul
echo ========================================================
echo  KHOI DONG SPRING BOOT BACKEND - AI DOCUMENT ASSISTANT
echo ========================================================
echo Server URL: http://localhost:8080
echo Swagger UI: http://localhost:8080/swagger-ui.html
echo.

cd /d "%~dp0backend"
if not exist "target\ai-document-assistant-backend-1.0.0.jar" (
    echo Dang bien dich ung dung Backend...
    "C:\Program Files\NetBeans-23\netbeans\java\maven\bin\mvn.cmd" package -DskipTests
)

java -Dfile.encoding=UTF-8 -jar target\ai-document-assistant-backend-1.0.0.jar %*
pause
