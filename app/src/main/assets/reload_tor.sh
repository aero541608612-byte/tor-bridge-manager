#!/system/bin/sh
# Send SIGHUP to InviZible's Tor process.
D=/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/data/data/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/proc/1/root/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || { echo "InviZible data dir not found"; exit 4; }
pid=$(cat "$D/tor.pid" 2>/dev/null | tr -d ' \r\n')
if [ -z "$pid" ] || ! kill -0 "$pid" 2>/dev/null; then
  pid=$(pidof libtor.so 2>/dev/null | awk '{print $1; exit}')
fi
if [ -z "$pid" ]; then
  echo "tor is not running"
  exit 9
fi
kill -HUP "$pid" || exit 10
echo "HUP sent to $pid"
exit 0
