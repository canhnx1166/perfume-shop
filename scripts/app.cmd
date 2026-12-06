@echo off
rem Bam dup (hoac goi "scripts\app.cmd up|down|ide|api|status|logs") de chay perfume-shop bang Docker.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0app.ps1" %*
if "%~1"=="" pause
