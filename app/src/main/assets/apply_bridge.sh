#!/system/bin/sh
# Apply one bridge line to InviZible's tor.conf and reload Tor.
# Called by the app through root: sh apply_bridge.sh <obfs4|webtunnel> <base64(line)>

type="$1"
b64="$2"

if [ -z "$type" ] || [ -z "$b64" ]; then
  echo "usage: apply_bridge.sh <type> <base64-line>"
  exit 2
fi
case "$type" in
  obfs4|webtunnel) ;;
  *) echo "unsupported bridge type: $type"; exit 2 ;;
esac

line=$(printf '%s' "$b64" | base64 -d 2>/dev/null)
if [ -z "$line" ]; then
  echo "cannot decode bridge line"
  exit 3
fi
case "$line" in
  "$type "*) ;;
  *) echo "bridge type mismatch"; exit 3 ;;
esac

D=/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/data/data/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/proc/1/root/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D/app_data/tor" ] || { echo "InviZible data dir not found"; exit 4; }

T="$D/app_data/tor/tor.conf"
[ -f "$T" ] || { echo "tor.conf not found"; exit 5; }

P=$(sed -n 's/.*name="ObfsBinaryPath">\([^<]*\)<.*/\1/p' \
      "$D/shared_prefs/TorPlusDNSCryptPref.xml" 2>/dev/null | head -n 1)
if [ -z "$P" ]; then
  P=$(grep -E '^ClientTransportPlugin (obfs4|webtunnel) exec ' "$T" 2>/dev/null | head -n 1 | sed -e 's/^ClientTransportPlugin [^ ]* exec //')
fi
if [ -z "$P" ]; then
  echo "plugin path not found"
  exit 6
fi

# backup last good config
cp "$T" /data/local/tmp/tor.conf.bridgepicker.bak 2>/dev/null

awk -v t="$type" '
  /^UseBridges / {next}
  /^Bridge / {next}
  /^ClientTransportPlugin / {next}
  {print}
' "$T" > /data/local/tmp/tor.conf.bridgepicker.new || exit 7

printf 'UseBridges 1\n' >> /data/local/tmp/tor.conf.bridgepicker.new
printf 'ClientTransportPlugin %s exec %s\n' "$type" "$P" >> /data/local/tmp/tor.conf.bridgepicker.new
printf 'Bridge %s\n' "$line" >> /data/local/tmp/tor.conf.bridgepicker.new

cat /data/local/tmp/tor.conf.bridgepicker.new > "$T" || exit 8
restorecon "$T" 2>/dev/null

# also make sure the applied bridge appears in InviZible's custom bridge list
C="$D/app_data/tor/bridges_custom.lst"
if [ -f "$C" ]; then
  grep -Fqx "$line" "$C" 2>/dev/null || printf '%s\n' "$line" >> "$C"
  restorecon "$C" 2>/dev/null
fi

pid=$(cat "$D/tor.pid" 2>/dev/null | tr -d ' \r\n')
if [ -z "$pid" ] || ! kill -0 "$pid" 2>/dev/null; then
  pid=$(pidof libtor.so 2>/dev/null | awk '{print $1; exit}')
fi
if [ -z "$pid" ]; then
  echo "tor is not running"
  exit 9
fi

kill -HUP "$pid" || exit 10
echo "OK: applied $type bridge, Tor reloaded"
exit 0
