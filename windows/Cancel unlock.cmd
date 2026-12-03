@echo off
rem Grow Up for Windows: stops a pending unlock
rem Asks for administrator rights, then runs GrowUp.ps1 -CancelUnlock
net session >nul 2>&1
if errorlevel 1 (
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)
set "GU=%ProgramData%\GrowUp\GrowUp.ps1"
if "-CancelUnlock"=="-Install" set "GU=%~dp0GrowUp.ps1"
if not exist "%GU%" set "GU=%~dp0GrowUp.ps1"
powershell -NoProfile -ExecutionPolicy Bypass -File "%GU%" -CancelUnlock
echo.
pause
