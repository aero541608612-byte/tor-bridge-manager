#!/system/bin/sh
# Import bridge lines (base64 file, one bridge per line) into InviZible's
# bridges_custom.lst without deleting existing entries.
# Called by the app through root: sh import_bridges.sh <path-to-base64-file>

b64file="$1"
if [ -z "$b64file" ] || [ ! -f "$b64file" ]; then
  echo "usage: import_bridges.sh <base64-file>"
  exit 2
fi

D=/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/data/data/pan.alexander.tordnscrypt.stable
[ -d "$D" ] || D=/proc/1/root/data/user/0/pan.alexander.tordnscrypt.stable
[ -d "$D/app_data/tor" ] || { echo "InviZible data dir not found"; exit 4; }

C="$D/app_data/tor/bridges_custom.lst"
tmp="/data/local/tmp/tab_import.$$"
printf '%s' "$(cat "$b64file")" | base64 -d > "$tmp.lines" 2>/dev/null
if [ ! -s "$tmp.lines" ]; then
  echo "cannot decode bridge lines"
  rm -f "$tmp.lines"
  exit 3
fi

if [ -f "$C" ]; then
  awk 'NF && !seen[$0]++' "$C" "$tmp.lines" > "$tmp.merge" || { rm -f "$tmp.lines" "$tmp.merge"; exit 4; }
else
  awk 'NF && !seen[$0]++' "$tmp.lines" > "$tmp.merge" || { rm -f "$tmp.lines" "$tmp.merge"; exit 4; }
  : > "$C"
fi

cat "$tmp.merge" > "$C" || { rm -f "$tmp.lines" "$tmp.merge"; exit 5; }
restorecon "$C" 2>/dev/null
rm -f "$tmp.lines" "$tmp.merge"

echo "OK: $(wc -l < "$C" | tr -d ' ') lines in bridges_custom.lst"
exit 0
