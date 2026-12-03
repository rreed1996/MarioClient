@echo off
rem MarioClient Scheduler: runs scenarios and bots on a schedule, logging the
rem client in with your login tokens. Keeps running in the system tray when
rem its window is closed. Add --minimized to start it in the tray.
cd /d "%~dp0"
set J=javaw
if exist "..\runtime\jdk\bin\javaw.exe" set J=..\runtime\jdk\bin\javaw.exe
if exist "runtime\jdk\bin\javaw.exe" set J=runtime\jdk\bin\javaw.exe
if not exist "bin\hafen.jar" (
    echo The client isn't built yet: run MarioClient.exe or Update.bat first.
    pause
    exit /b 1
)
rem Run from a copy, so updates can still rebuild bin\hafen.jar while it runs.
copy /y bin\hafen.jar bin\hafen-sched.jar >nul 2>nul
start "" "%J%" -cp bin\hafen-sched.jar haven.sched.SchedulerApp %*
