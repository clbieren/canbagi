@echo off
title CanBagi Yerel Sunucu + AFAD Paneli
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\session\baslat_yerel.ps1"
if errorlevel 1 pause
