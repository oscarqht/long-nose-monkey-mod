#!/usr/bin/env bash
# sandbox-ctl.sh <sandbox-dir> start|stop|cmd "<console command>"|log [pattern]
set -uo pipefail
SB="$1"; ACTION="$2"; cd "$SB"
case "$ACTION" in
  start)
    touch console.in
    nohup sh -c 'tail -n0 -f console.in | /opt/homebrew/opt/openjdk@25/bin/java -Xms512M -Xmx2G -jar paper.jar nogui' >> server.log 2>&1 < /dev/null &
    echo "started" ;;
  stop)
    echo stop >> console.in
    for i in $(seq 1 30); do lsof -nP -iTCP:"$(grep server-port server.properties | cut -d= -f2)" -sTCP:LISTEN >/dev/null 2>&1 || break; sleep 1; done
    pkill -f "tail -n0 -f console.in" || true; echo "stopped" ;;
  cmd) echo "$3" >> console.in ;;
  log) grep -E "${3:-.}" server.log | tail -n "${4:-20}" | cut -c1-240 ;;
esac
