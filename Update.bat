@echo off
setlocal EnableExtensions
title MarioClient updater
rem ---------------------------------------------------------------
rem  MarioClient updater: pulls the latest code, rebuilds, launches.
rem  Needs Java 21 (JDK) and Git. Apache Ant is downloaded
rem  automatically into tools\ if it is not installed.
rem ---------------------------------------------------------------
cd /d "%~dp0"

set ANT_VER=1.10.15
set ANT_DIR=%~dp0tools\apache-ant-%ANT_VER%
set ANT_URL=https://archive.apache.org/dist/ant/binaries/apache-ant-%ANT_VER%-bin.zip

rem --- Java --------------------------------------------------------
where java >nul 2>nul
if errorlevel 1 (
    echo Java was not found. Install the Java 21 JDK from https://adoptium.net
    echo and tick "Add to PATH" and "Set JAVA_HOME" in the installer.
    goto fail
)
where javac >nul 2>nul
if errorlevel 1 (
    echo Only a Java runtime was found, but building needs the JDK.
    echo Install the Java 21 JDK from https://adoptium.net
    goto fail
)

rem --- Update the code ---------------------------------------------
where git >nul 2>nul
if errorlevel 1 (
    echo Git was not found, so the code can't be updated. Install it from
    echo https://git-scm.com  -- continuing with the code you have.
) else if exist ".git" (
    echo Checking for updates...
    git pull --ff-only
    if errorlevel 1 (
        echo.
        echo Could not update automatically ^(local changes or no connection^).
        echo Continuing with the code you have.
    )
) else (
    echo This folder is not a git checkout, so it can't be updated.
)

rem --- Ant ---------------------------------------------------------
set ANT=
where ant >nul 2>nul
if not errorlevel 1 set ANT=ant
if not defined ANT if exist "%ANT_DIR%\bin\ant.bat" set ANT="%ANT_DIR%\bin\ant.bat"
if not defined ANT (
    echo Downloading Apache Ant %ANT_VER%...
    if not exist tools mkdir tools
    curl -L -f -o tools\ant.zip "%ANT_URL%"
    if errorlevel 1 (
        echo Download failed. Check your internet connection.
        goto fail
    )
    tar -xf tools\ant.zip -C tools
    if errorlevel 1 (
        echo Could not unpack Ant.
        goto fail
    )
    del tools\ant.zip
    set ANT="%ANT_DIR%\bin\ant.bat"
)

rem --- Build -------------------------------------------------------
echo Building...
call %ANT% -q
if errorlevel 1 (
    echo.
    if exist bin\hafen.jar (
        echo BUILD FAILED - launching the previous build instead.
        timeout /t 5 >nul
    ) else (
        echo BUILD FAILED and there is no previous build to launch.
        goto fail
    )
)

rem --- Launch ------------------------------------------------------
echo Starting MarioClient...
rem Output goes to client.log / client-error.log (javaw has no console).
rem Run a copy of the jar: rebuilding while the game runs replaces bin\hafen.jar,
rem and a running client that loads code from a replaced jar breaks (e.g. the X button).
copy /y bin\hafen.jar bin\hafen-run.jar >nul
start "" /min cmd /c "javaw -Xmx2g -Dsun.java2d.uiScale.enabled=false -jar bin\hafen-run.jar >client.log 2>client-error.log"
exit /b 0

:fail
echo.
pause
exit /b 1
