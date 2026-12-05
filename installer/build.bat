@echo off
rem Builds MarioClient.exe from MarioClient.cs with the C# compiler that comes
rem with Windows (.NET Framework 4). Nothing else needs to be installed.
setlocal
set CSC=%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe
if not exist "%CSC%" set CSC=%WINDIR%\Microsoft.NET\Framework\v4.0.30319\csc.exe
"%CSC%" /nologo /optimize /target:exe /out:"%~dp0MarioClient.exe" /r:System.IO.Compression.dll /r:System.IO.Compression.FileSystem.dll "%~dp0MarioClient.cs"
