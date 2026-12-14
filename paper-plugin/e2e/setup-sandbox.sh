#!/usr/bin/env bash
# Builds a throwaway Paper server for end-to-end checks of the plugin.
# Copies only server/plugin JARs from the live instance (never worlds, keys or credentials).
# Usage: setup-sandbox.sh <live-paper-dir> <sandbox-dir> <plugin-jar>
set -euo pipefail
LIVE="$1"; SB="$2"; JAR="$3"
JAVA_PORT="${JAVA_PORT:-25570}"; BEDROCK_PORT="${BEDROCK_PORT:-19133}"; PACK_PORT="${PACK_PORT:-25598}"
mkdir -p "$SB/plugins/Geyser-Spigot" "$SB/plugins/LongNoseMonkey" "$SB/cache"
cp "$LIVE/.mcai-paper/paper-26.3-277.jar" "$SB/paper.jar"
cp "$LIVE/cache/mojang_26.3.jar" "$SB/cache/"
rsync -a "$LIVE/libraries/" "$SB/libraries/"
cp "$LIVE/plugins/Geyser-Spigot.jar" "$LIVE/plugins/floodgate-spigot.jar" "$SB/plugins/"
cp "$JAR" "$SB/plugins/"
echo "eula=true" > "$SB/eula.txt"
cat > "$SB/server.properties" <<PROPS
server-port=$JAVA_PORT
online-mode=false
level-name=sandbox
difficulty=peaceful
gamemode=creative
spawn-protection=0
allow-flight=true
view-distance=8
simulation-distance=6
enforce-secure-profile=false
motd=Long-Nose Monkey sandbox
PROPS
# Geyser: same build and settings as live, except RakNet on a spare port (for the headless Bedrock
# client), custom content on (required by the plugin) and no Xbox login validation (offline test client).
sed -e "s/^  port: 19132/  port: $BEDROCK_PORT/" -e 's/^  transport: nethernet/  transport: both/' -e 's/^  webrtc-port: 0/  webrtc-port: 19134/' \
    -e 's/^  enable-custom-content: false/  enable-custom-content: true/' \
    -e 's/^    validate-bedrock-login: true/    validate-bedrock-login: false/' \
    -e 's/^log-player-ip-addresses: true/log-player-ip-addresses: false/' \
    "$LIVE/plugins/Geyser-Spigot/config.yml" > "$SB/plugins/Geyser-Spigot/config.yml"
grep -q 'saved-user-logins' "$SB/plugins/Geyser-Spigot/config.yml" && python3 - "$SB/plugins/Geyser-Spigot/config.yml" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
s = re.sub(r'(saved-user-logins:\n)((?:  - .*\n)*)', r'\1', s)  # never carry live user names over
open(p, 'w').write(s)
PY
cat > "$SB/plugins/LongNoseMonkey/config.yml" <<CFG
natural-spawning:
  enabled: true
  biomes: [minecraft:jungle, minecraft:sparse_jungle, minecraft:bamboo_jungle, minecraft:mangrove_swamp]
  group-min: 2
  group-max: 4
  new-chunk-chance: ${CHUNK_CHANCE:-0.02}
  periodic: {enabled: true, interval-ticks: 400, chance-per-player: 0.1, min-distance: 24, max-distance: 64, max-nearby: 6, nearby-radius: 48}
resource-pack:
  enabled: true
  required: true
  kick-on-decline: true
  port: $PACK_PORT
  bind-addresses: [tailscale, 127.0.0.1]
  public-host: tailscale
  send-to-loopback-players: false
  prompt: "The Long-Nose Monkey needs a small resource pack (models, sounds). Please accept it."
java-rig: {animation-interval-ticks: 2, view-distance: 64}
bedrock: {feed-by-attack: true}
CFG
echo "sandbox ready in $SB (java $JAVA_PORT, bedrock raknet $BEDROCK_PORT, pack http $PACK_PORT)"
