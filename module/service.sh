#!/system/bin/sh
# KernelSU / Magisk service script: start the bridge daemon after boot.
export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH

MODDIR="${MODDIR:-${0%/*}}"
STATE=/data/adb/tor-autobridge

mkdir -p "$STATE" 2>/dev/null

# copy default config (only once)
if [ ! -f "$STATE/config.sh" ] && [ -f "$MODDIR/config.sample.sh" ]; then
  cp "$MODDIR/config.sample.sh" "$STATE/config.sh"
  chmod 700 "$STATE/config.sh"
fi

# NOTE: do not test /data/user/0 here. At late_start the app data dirs may not
# be visible yet; autobridge.sh itself falls back to /proc/1/root/...
nohup sh -c "sleep 60; exec sh '$MODDIR/autobridge.sh' daemon" \
  >> "$STATE/service.log" 2>&1 &

exit 0
