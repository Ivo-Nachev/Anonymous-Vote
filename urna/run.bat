@echo off
cd /d "%~dp0"
javac -encoding UTF-8 -d out src\*.java || exit /b 1
start "Authority" java -cp out Authority
for %%p in (8001 8002 8003 8004) do start "Node %%p" java -cp out Node %%p
echo Open http://127.0.0.1:8001
