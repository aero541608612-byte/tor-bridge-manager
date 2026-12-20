#!/system/bin/sh
# Tor AutoBridge for InviZible Pro
# - fetch bridges from Tor Moat (bridges.torproject.org)
# - append new candidates to InviZible's bridges_custom.lst
# - when Tor is stuck (SOCKS dead), try candidates one by one and reload Tor
#
# Requires root (KernelSU / Magisk).
# Manual usage:
#   sh autobridge.sh status
#   sh autobridge.sh fetch          # fetch from Moat + sync custom list
#   sh autobridge.sh fetchonly     # fetch only (no InviZible files touched)
#   sh autobridge.sh heal           # try to heal a dead Tor (cooldown applies)
#   FORCE=1 sh autobridge.sh heal   # ignore cooldown
#   sh autobridge.sh daemon         # background loop (used by service.sh)
#   sh autobridge.sh stop
#
# Env overrides (for testing):
#   STATE_DIR=/data/local/tmp/tab  DATA_DIR=/tmp/fakedata  DRY_RUN=1

export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH

SCRIPT_DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
STATE_DIR="${STATE_DIR:-/data/adb/tor-autobridge}"
[ -f "$STATE_DIR/config.sh" ] && . "$STATE_DIR/config.sh"

REFRESH_HOURS="${REFRESH_HOURS:-12}"
CHECK_INTERVAL="${CHECK_INTERVAL:-600}"
BOOTSTRAP_TIMEOUT="${BOOTSTRAP_TIMEOUT:-120}"
HEAL_COOLDOWN="${HEAL_COOLDOWN:-1800}"
MAX_CANDIDATES="${MAX_CANDIDATES:-20}"
MAX_TRY="${MAX_TRY:-4}"
DRY_RUN="${DRY_RUN:-0}"
FORCE="${FORCE:-0}"
NO_RELOAD="${NO_RELOAD:-0}"
MOAT_COUNTRY="${MOAT_COUNTRY:-cn}"
PKG="pan.alexander.tordnscrypt.stable"

DATA_DIR="${DATA_DIR:-/data/user/0/$PKG}"
if [ ! -d "$DATA_DIR" ] && [ -d "/proc/1/root/data/user/0/$PKG" ]; then
  DATA_DIR="/proc/1/root/data/user/0/$PKG"
fi

CUSTOM="$DATA_DIR/app_data/tor/bridges_custom.lst"
TORCONF="$DATA_DIR/app_data/tor/tor.conf"
PREFS="$DATA_DIR/shared_prefs/TorPlusDNSCryptPref.xml"
TORLOG="$DATA_DIR/logs/Tor.log"
TORPID="$DATA_DIR/tor.pid"
CANDS="$STATE_DIR/candidates"

mkdir -p "$STATE_DIR" "$CANDS" 2>/dev/null

log() {
  _line="$(date '+%Y-%m-%d %H:%M:%S') $*"
  echo "$_line"
  echo "$_line" >> "$STATE_DIR/autobridge.log" 2>/dev/null
}

# keep log from growing forever
count_lines() {
  if [ -f "$1" ]; then
    wc -l < "$1" | tr -d ' '
  else
    echo 0
  fi
}

rotate_log() {
  if [ -f "$STATE_DIR/autobridge.log" ]; then
    _sz=$(wc -c < "$STATE_DIR/autobridge.log" 2>/dev/null | tr -d ' ')
    if [ -n "$_sz" ] && [ "$_sz" -gt 1048576 ]; then
      tail -n 2000 "$STATE_DIR/autobridge.log" > "$STATE_DIR/autobridge.log.tmp" 2>/dev/null && \
        cat "$STATE_DIR/autobridge.log.tmp" > "$STATE_DIR/autobridge.log"
      rm -f "$STATE_DIR/autobridge.log.tmp"
    fi
  fi
}

# 0 obfs4, 1 obfs3, 2 scramblesuit, 3 meek_lite, 4 snowflake,
# 5 conjure, 6 webtunnel, 7 dnstt, 8 vanilla
get_type() {
  _idx=$(sed -n 's/.*name="ownBridgesObfs">\([0-9][0-9]*\)<.*/\1/p' "$PREFS" 2>/dev/null | head -n 1)
  case "$_idx" in
    0) echo "obfs4" ;;
    6) echo "webtunnel" ;;
    *) echo "" ;;
  esac
}

get_type_index() {
  case "$1" in
    obfs4) echo 0 ;;
    webtunnel) echo 6 ;;
    *) echo "" ;;
  esac
}

is_own_bridges() {
  _v=$(sed -n 's/.*name="useOwnBridges" value="\([a-z]*\)".*/\1/p' "$PREFS" 2>/dev/null | head -n 1)
  [ "$_v" = "true" ]
}

tor_pid() {
  _p=""
  [ -f "$TORPID" ] && _p=$(tr -d ' \r\n' < "$TORPID" 2>/dev/null)
  if [ -n "$_p" ] && kill -0 "$_p" 2>/dev/null; then
    echo "$_p"
    return 0
  fi
  pidof libtor.so 2>/dev/null | awk '{print $1; exit}'
}

tor_healthy() {
  _p=$(tor_pid)
  [ -n "$_p" ] || return 1
  for _u in "https://example.com" "https://check.torproject.org/api/ip"; do
    _code=$(curl --socks5-hostname 127.0.0.1:9050 -s -o /dev/null --max-time 10 -w '%{http_code}' "$_u" 2>/dev/null)
    [ "$_code" = "200" ] && return 0
  done
  return 1
}

# ---- Moat fetch ----

fetch_candidates() {
  rotate_log
  _tmp="$STATE_DIR/moat.json"
  if ! curl -sS --max-time 25 -X POST -H 'Content-Type: application/vnd.api+json' \
      --data "{\"country\":\"$MOAT_COUNTRY\",\"transports\":[\"obfs4\",\"webtunnel\"]}" \
      "https://bridges.torproject.org/moat/circumvention/settings" > "$_tmp" 2>>"$STATE_DIR/fetch.err"; then
    log "fetch: curl failed: $(tail -n 1 "$STATE_DIR/fetch.err" 2>/dev/null)"
    return 1
  fi
  [ -s "$_tmp" ] || { log "fetch: empty response"; return 1; }

  # JSON may escape & < > / ; decode the few that matter for bridge strings
  sed -e 's#\\/#/#g' -e 's/\\u0026/\&/g' -e 's/\\u003c/</g' -e 's/\\u003e/>/g' "$_tmp" > "$STATE_DIR/moat.dec.json"

  _got=0
  for _t in obfs4 webtunnel; do
    grep -o "$_t [^\"]*" "$STATE_DIR/moat.dec.json" > "$STATE_DIR/new_$_t" 2>/dev/null
    if [ -s "$STATE_DIR/new_$_t" ]; then
      _got=1
      cat "$CANDS/$_t.txt" 2>/dev/null > "$STATE_DIR/tmp.merge"
      cat "$STATE_DIR/new_$_t" >> "$STATE_DIR/tmp.merge"
      awk 'NF && !seen[$0]++' "$STATE_DIR/tmp.merge" | tail -n "$MAX_CANDIDATES" > "$CANDS/$_t.txt"
    fi
  done
  if [ "$_got" != "1" ]; then
    log "fetch: no bridges in response: $(head -c 200 "$STATE_DIR/moat.dec.json" 2>/dev/null)"
    return 1
  fi
  date +%s > "$STATE_DIR/last_fetch"
  log "fetch ok: obfs4=$(count_lines "$CANDS/obfs4.txt") webtunnel=$(count_lines "$CANDS/webtunnel.txt")"
  return 0
}

# ---- keep InviZible custom bridge list up to date ----

sync_custom() {
  _type="$1"
  [ -n "$_type" ] || return 0
  is_own_bridges || return 0
  [ -f "$CANDS/$_type.txt" ] || return 0
  [ -f "$CUSTOM" ] || { log "sync: missing $CUSTOM"; return 1; }

  # preserve lines of other transport types
  awk -v t="$_type" 'index($0, t " ") == 1 {next} {print}' "$CUSTOM" > "$STATE_DIR/custom.other"
  # preserve old entries of this type too (keeps user-added ones)
  awk -v t="$_type" 'index($0, t " ") == 1 {print}' "$CUSTOM" > "$STATE_DIR/custom.old"
  cat "$STATE_DIR/custom.old" "$CANDS/$_type.txt" 2>/dev/null | awk 'NF && !seen[$0]++' | tail -n "$MAX_CANDIDATES" > "$STATE_DIR/custom.newtype"
  cat "$STATE_DIR/custom.other" "$STATE_DIR/custom.newtype" > "$STATE_DIR/custom.new"

  if [ "$DRY_RUN" = "1" ]; then
    log "DRY: would update custom list to $(wc -l < "$STATE_DIR/custom.new" | tr -d ' ') lines"
    return 0
  fi
  cat "$STATE_DIR/custom.new" > "$CUSTOM"
  restorecon "$CUSTOM" 2>/dev/null || true
  log "custom list updated ($(wc -l < "$CUSTOM" | tr -d ' ') lines)"
}

# ---- tor.conf rewrite ----

get_plugin_path() {
  _pl=$(grep -E '^ClientTransportPlugin (obfs4|webtunnel) exec ' "$TORCONF" 2>/dev/null | head -n 1 | sed -e 's/^ClientTransportPlugin [^ ]* exec //')
  if [ -z "$_pl" ]; then
    _pl=$(sed -n 's/.*name="ObfsBinaryPath">\([^<]*\)<.*/\1/p' "$PREFS" 2>/dev/null | head -n 1)
  fi
  if [ -z "$_pl" ]; then
    for _f in /data/app/*/pan.alexander.tordnscrypt.stable-*/lib/arm64/libobfs4proxy.so; do
      [ -f "$_f" ] && { _pl="$_f"; break; }
    done
  fi
  echo "$_pl"
}

reload_tor() {
  if [ "$NO_RELOAD" = "1" ]; then
    log "reload skipped (NO_RELOAD=1)"
    return 1
  fi
  _p=$(tor_pid)
  [ -n "$_p" ] || { log "reload: tor not running"; return 1; }
  if kill -HUP "$_p" 2>/dev/null; then
    return 0
  fi
  log "reload: kill -HUP failed"
  return 1
}

apply_bridge() {
  _type="$1"; _bridge="$2"
  _plugin=$(get_plugin_path)
  [ -n "$_plugin" ] || { log "apply: no obfs4proxy plugin path"; return 1; }
  [ -f "$TORCONF" ] || { log "apply: missing $TORCONF"; return 1; }

  awk -v t="$_type" '
    /^UseBridges / {next}
    /^Bridge / {next}
    /^ClientTransportPlugin / {next}
    {print}
  ' "$TORCONF" > "$STATE_DIR/tor.conf.new" || return 1

  printf 'UseBridges 1\n' >> "$STATE_DIR/tor.conf.new"
  printf 'ClientTransportPlugin %s exec %s\n' "$_type" "$_plugin" >> "$STATE_DIR/tor.conf.new"
  printf 'Bridge %s\n' "$_bridge" >> "$STATE_DIR/tor.conf.new"

  if [ "$DRY_RUN" = "1" ]; then
    log "DRY: would write tor.conf with $_type bridge: $_bridge"
    return 0
  fi
  cat "$STATE_DIR/tor.conf.new" > "$TORCONF" || return 1
  restorecon "$TORCONF" 2>/dev/null || true
  reload_tor
}

wait_up() {
  _n=0
  _limit=$((BOOTSTRAP_TIMEOUT / 15))
  [ "$_limit" -lt 1 ] && _limit=1
  while [ "$_n" -lt "$_limit" ]; do
    sleep 5
    if tor_healthy; then
      return 0
    fi
    _n=$((_n + 1))
  done
  return 1
}

# ---- heal: only called when Tor is up as a process but not passing traffic ----

heal() {
  if [ "$FORCE" != "1" ] && [ -f "$STATE_DIR/last_heal" ]; then
    _now=$(date +%s)
    _last=$(cat "$STATE_DIR/last_heal" 2>/dev/null)
    [ -n "$_last" ] || _last=0
    if [ $((_now - _last)) -lt "$HEAL_COOLDOWN" ]; then
      return 0
    fi
  fi
  date +%s > "$STATE_DIR/last_heal"

  if [ -z "$(tor_pid)" ]; then
    log "heal: tor process not running; cannot heal"
    return 1
  fi
  if tor_healthy; then
    return 0
  fi

  _type=$(get_type)
  if [ -z "$_type" ]; then
    log "heal: current bridge type is not obfs4/webtunnel; skipping"
    return 1
  fi
  if ! is_own_bridges; then
    log "heal: not using own bridges (useOwnBridges != true); skipping"
    return 1
  fi

  log "heal: tor not healthy; trying candidates"
  if [ "$DRY_RUN" != "1" ]; then
    cp "$TORCONF" "$STATE_DIR/tor.conf.bak" 2>/dev/null
  fi

  {
    grep '^Bridge ' "$TORCONF" 2>/dev/null | sed 's/^Bridge //'
    cat "$CANDS/$_type.txt" 2>/dev/null
  } | awk 'NF && !seen[$0]++' > "$STATE_DIR/try.list"

  _n=0
  while IFS= read -r _b; do
    [ -n "$_b" ] || continue
    _n=$((_n + 1))
    [ "$_n" -gt "$MAX_TRY" ] && break
    log "heal: try $_b"
    apply_bridge "$_type" "$_b" || continue
    if wait_up; then
      echo "$_b" > "$STATE_DIR/active_$_type"
      log "heal: OK with $_b"
      return 0
    fi
    log "heal: candidate failed"
  done < "$STATE_DIR/try.list"

  log "heal: all candidates failed; restoring previous tor.conf"
  if [ "$DRY_RUN" != "1" ] && [ -f "$STATE_DIR/tor.conf.bak" ]; then
    cat "$STATE_DIR/tor.conf.bak" > "$TORCONF"
    restorecon "$TORCONF" 2>/dev/null || true
    reload_tor
  fi
  return 1
}

# ---- status ----

status_cmd() {
  echo "data_dir=$DATA_DIR"
  echo "state_dir=$STATE_DIR"
  echo "type=$(get_type) (ownBridgesObfs=$(sed -n 's/.*name=\"ownBridgesObfs\">\([0-9]*\)<.*/\1/p' "$PREFS" 2>/dev/null))"
  echo "use_own_bridges=$(is_own_bridges && echo yes || echo no)"
  echo "tor_pid=$(tor_pid)"
  if tor_healthy; then echo "tor_health=READY"; else echo "tor_health=NOT_READY"; fi
  echo "candidates: obfs4=$(count_lines "$CANDS/obfs4.txt") webtunnel=$(count_lines "$CANDS/webtunnel.txt")"
  echo "last_fetch=$(cat "$STATE_DIR/last_fetch" 2>/dev/null)"
  echo "daemon_pid=$(cat "$STATE_DIR/daemon.pid" 2>/dev/null)"
  echo "current bridges:"
  grep '^Bridge ' "$TORCONF" 2>/dev/null | sed 's/^Bridge //'
}

# ---- daemon ----

daemon() {
  if [ -f "$STATE_DIR/daemon.pid" ]; then
    _old=$(cat "$STATE_DIR/daemon.pid" 2>/dev/null)
    if [ -n "$_old" ] && kill -0 "$_old" 2>/dev/null; then
      log "daemon already running (pid $_old)"
      return 0
    fi
  fi
  echo $$ > "$STATE_DIR/daemon.pid"
  trap 'rm -f "$STATE_DIR/daemon.pid"' EXIT
  trap 'exit 0' INT TERM
  log "daemon started (pid $$)"

  while :; do
    _now=$(date +%s)
    _last=$(cat "$STATE_DIR/last_fetch" 2>/dev/null); [ -n "$_last" ] || _last=0
    if [ $((_now - _last)) -ge $((REFRESH_HOURS * 3600)) ]; then
      if fetch_candidates; then
        _type=$(get_type)
        [ -n "$_type" ] && sync_custom "$_type"
      fi
    fi

    if [ -n "$(tor_pid)" ]; then
      if ! tor_healthy; then
        heal
      fi
    fi

    sleep "$CHECK_INTERVAL"
  done
}

# ---- entry ----

case "$1" in
  fetch)
    fetch_candidates && { _type=$(get_type); [ -n "$_type" ] && sync_custom "$_type"; }
    ;;
  fetchonly)
    fetch_candidates
    ;;
  heal)
    heal
    ;;
  apply)
    # apply <obfs4|webtunnel> "<bridge string>"
    if [ -n "$2" ] && [ -n "$3" ]; then
      apply_bridge "$2" "$3"
    else
      echo "usage: $0 apply <obfs4|webtunnel> \"<bridge string>\""
    fi
    ;;
  status)
    status_cmd
    ;;
  daemon)
    daemon
    ;;
  stop)
    if [ -f "$STATE_DIR/daemon.pid" ]; then
      _p=$(cat "$STATE_DIR/daemon.pid")
      kill "$_p" 2>/dev/null && log "daemon stopped (pid $_p)"
      rm -f "$STATE_DIR/daemon.pid"
    fi
    ;;
  *)
    echo "usage: $0 {status|fetch|fetchonly|heal|daemon|stop|apply <type> <bridge>}"
    ;;
esac
