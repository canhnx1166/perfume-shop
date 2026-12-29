@echo off
rem Chay perfume-shop tren Kubernetes (minikube): scripts\k8s.cmd up|build|down|status|logs
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0k8s.ps1" %*
if "%~1"=="" pause
