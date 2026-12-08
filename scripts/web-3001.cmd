@echo off
rem Run the React (Vite) frontend on port 3001, calling the backend on port 8081 (start "PerfumeApi (dev, 8081)" first).
cd /d "%~dp0..\frontend"
set API_URL=http://localhost:8081
set PORT=3001
set VITE_API_PUBLIC_URL=http://localhost:8081
if not exist node_modules\vite call npm install
call npx vite --port 3001
