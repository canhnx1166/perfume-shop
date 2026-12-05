@echo off
rem Run Next.js frontend on port 3001, calling the backend on port 8081 (start "PerfumeApi (dev, 8081)" first).
cd /d "%~dp0..\frontend"
set API_URL=http://localhost:8081
set NEXT_PUBLIC_SITE_URL=http://localhost:3001
set NEXT_PUBLIC_API_PUBLIC_URL=http://localhost:8081
rem Separate build folder so this can run alongside the dev server on port 3000
set NEXT_DIST_DIR=.next-3001
if not exist node_modules call npm install
call npx next dev -p 3001
