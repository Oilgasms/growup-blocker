@echo off
rem Grow Up for Windows: shows whether the block is on
rem Asks for administrator rights, then runs GrowUp.ps1 -Status
net session >nul 2>&1
if errorlevel 1 (
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)
set "GU=%ProgramData%\GrowUp\GrowUp.ps1"
if "-Status"=="-Install" set "GU=%~dp0GrowUp.ps1"
if not exist "%GU%" set "GU=%~dp0GrowUp.ps1"
powershell -NoProfile -ExecutionPolicy Bypass -File "%GU%" -Status
echo.
pause
