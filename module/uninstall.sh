#!/system/bin/sh
# stop daemon when the module is removed
STATE=/data/adb/tor-autobridge
if [ -f "$STATE/daemon.pid" ]; then
  p=$(cat "$STATE/daemon.pid" 2>/dev/null)
  [ -n "$p" ] && kill "$p" 2>/dev/null
  rm -f "$STATE/daemon.pid"
fi
exit 0
