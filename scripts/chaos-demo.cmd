@echo off
rem Demo su co cho Grafana: can backend chay profile dev,chaos (xem README).
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0chaos-demo.ps1" %*
