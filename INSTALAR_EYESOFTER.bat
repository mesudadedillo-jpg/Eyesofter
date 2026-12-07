@echo off
setlocal EnableExtensions
cd /d "%~dp0"
title Instalar EYESOFTER

rem ------------------------------------------------------------------
rem  Instala EYESOFTER como programa: lo copia a
rem  %LOCALAPPDATA%\Programs\EYESOFTER, crea el acceso directo en el
rem  Escritorio y en el menu Inicio, y lo registra en Aplicaciones
rem  instaladas (para desinstalarlo desde ahi). No pide administrador.
rem
rem  Requisito: haber compilado antes con INSTALAR_REQUISITOS.bat.
rem  Despues de un git pull, vuelva a compilar y a ejecutar este .bat
rem  para actualizar la version instalada.
rem ------------------------------------------------------------------

powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\Instalar-EYESOFTER.ps1"
if %errorlevel% neq 0 (
    echo.
    echo [ERROR] La instalacion no termino. Revise los mensajes de arriba.
)
pause
