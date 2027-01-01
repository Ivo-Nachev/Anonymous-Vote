#!/bin/sh
cd "$(dirname "$0")" && javac -encoding UTF-8 -d out src/*.java || exit 1
trap 'kill 0' INT TERM EXIT
java -cp out Authority &
for p in 8001 8002 8003 8004; do java -cp out Node $p & done
echo "Отворете http://127.0.0.1:8001  (спиране: Ctrl+C)"
wait
