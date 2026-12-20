#!/system/bin/sh
# Apply one or more bridges of the SAME type to InviZible tor.conf and reload Tor.
# usage: sh apply_bridges.sh <obfs4|webtunnel> <path-to-base64-file>
# The base64 file decodes to bridge lines (one per line).

type="$1"
b64file="$2"

if [ -z "$type" ] || [ -z "$b64file" ]; then
  echo "usage: apply_bridges.sh <type> <base64-file>"
  exit 2
fi
case "$type" in
  obfs4|webtunnel) ;;
  *) echo "unsupported bridge type: $type"; exit 2 ;;
esac
[ -f "$b64file" ] || { echo "base64 file not found"; exit 3; }

D=/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/data/data/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/proc/1/root/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D/app_data/tor" ] || { echo "InviZible data dir not found"; exit 4; }

T="$D/app_data/tor/tor.conf"
C="$D/app_data/tor/bridges_custom.lst"
[ -f "$T" ] || { echo "tor.conf not found"; exit 5; }

tmp="/data/local/tmp/tab_apply.$$"
printf '%s' "$(cat "$b64file")" | base64 -d > "$tmp.lines" 2>/dev/null
if [ ! -s "$tmp.lines" ]; then
  echo "cannot decode bridge lines"
  rm -f "$tmp.lines"
  exit 3
fi

awk -v t="$type" 'index($0, t " ") == 1' "$tmp.lines" | awk 'NF && !seen[$0]++' > "$tmp.valid"
if [ ! -s "$tmp.valid" ]; then
  echo "no valid $type bridge lines"
  rm -f "$tmp.lines" "$tmp.valid"
  exit 3
fi

P=$(sed -n 's/.*name="ObfsBinaryPath">\([^<]*\)<.*/\1/p' \
      "$D/shared_prefs/TorPlusDNSCryptPref.xml" 2>/dev/null | head -n 1)
if [ -z "$P" ]; then
  P=$(grep -E '^ClientTransportPlugin (obfs4|webtunnel) exec ' "$T" 2>/dev/null | head -n 1 | sed -e 's/^ClientTransportPlugin [^ ]* exec //')
fi
if [ -z "$P" ]; then
  echo "plugin path not found"
  rm -f "$tmp.lines" "$tmp.valid"
  exit 6
fi

cp "$T" /data/local/tmp/tor.conf.bridgepicker.bak 2>/dev/null

awk '/^UseBridges /{next} /^Bridge /{next} /^ClientTransportPlugin /{next} {print}' "$T" > "$tmp.new" || { rm -f "$tmp.lines" "$tmp.valid"; exit 7; }
printf 'UseBridges 1\n' >> "$tmp.new"
printf 'ClientTransportPlugin %s exec %s\n' "$type" "$P" >> "$tmp.new"
while IFS= read -r line; do
  [ -n "$line" ] || continue
  printf 'Bridge %s\n' "$line" >> "$tmp.new"
done < "$tmp.valid"

cat "$tmp.new" > "$T" || { rm -f "$tmp.lines" "$tmp.valid" "$tmp.new"; exit 8; }
restorecon "$T" 2>/dev/null

if [ -f "$C" ]; then
  awk 'NF && !seen[$0]++' "$C" "$tmp.valid" > "$tmp.merge" || { rm -f "$tmp.lines" "$tmp.valid" "$tmp.new" "$tmp.merge"; exit 9; }
else
  awk 'NF && !seen[$0]++' "$tmp.valid" > "$tmp.merge" || { rm -f "$tmp.lines" "$tmp.valid" "$tmp.new" "$tmp.merge"; exit 9; }
  : > "$C"
fi
cat "$tmp.merge" > "$C" || { rm -f "$tmp.lines" "$tmp.valid" "$tmp.new" "$tmp.merge"; exit 9; }
restorecon "$C" 2>/dev/null

n=$(wc -l < "$tmp.valid" | tr -d ' ')
rm -f "$tmp.lines" "$tmp.valid" "$tmp.new" "$tmp.merge"

pid=$(cat "$D/tor.pid" 2>/dev/null | tr -d ' \r\n')
if [ -z "$pid" ] || ! kill -0 "$pid" 2>/dev/null; then
  pid=$(pidof libtor.so 2>/dev/null | awk '{print $1; exit}')
fi
if [ -z "$pid" ]; then
  echo "tor is not running"
  exit 10
fi

kill -HUP "$pid" || exit 11
echo "OK: applied $n $type bridge(s), Tor reloaded"
exit 0
