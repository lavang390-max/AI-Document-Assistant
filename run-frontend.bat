@echo off
chcp 65001 >nul
echo ========================================================
echo  KHOI DONG REACT FRONTEND - AI DOCUMENT ASSISTANT
echo ========================================================
echo Frontend URL: http://localhost:5173
echo.

cd /d "%~dp0frontend"
npm run dev
pause
