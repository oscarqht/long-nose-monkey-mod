#!/usr/bin/env python3
"""Launches an unmodified Minecraft Java 26.3 client (official client jar + its libraries/assets)
with a throwaway game directory, pre-accepting the server resource pack for one server entry.
Use/attack are bound to R/F so osascript keystrokes can interact; F1 hides the HUD, F2 screenshots.

usage: java-client.py <install-dir-with-libraries-and-assets> <client.jar> <game-dir> <host:port> [username]
"""
import json, os, platform, struct, subprocess, sys, uuid

install, client_jar, game_dir, server = sys.argv[1:5]
username = sys.argv[5] if len(sys.argv) > 5 else "LNMTester"
version = json.load(open(os.path.join(install, "versions/26.3/26.3.json")))

def nbt_string(name, value):
    b, v = name.encode(), value.encode()
    return b"\x08" + struct.pack(">H", len(b)) + b + struct.pack(">H", len(v)) + v

def nbt_byte(name, value):
    b = name.encode()
    return b"\x01" + struct.pack(">H", len(b)) + b + bytes([value])

os.makedirs(game_dir, exist_ok=True)
entry = nbt_string("ip", server) + nbt_string("name", "LNM sandbox") + nbt_byte("acceptTextures", 1) + b"\x00"
with open(os.path.join(game_dir, "servers.dat"), "wb") as f:  # uncompressed NBT: {servers: [entry]}
    f.write(b"\x0a\x00\x00" + b"\x09" + struct.pack(">H", 7) + b"servers" + b"\x0a" + struct.pack(">i", 1) + entry + b"\x00")
with open(os.path.join(game_dir, "options.txt"), "w") as f:
    f.write("\n".join([
        "pauseOnLostFocus:false", "renderDistance:8", "simulationDistance:6", "guiScale:2", "fov:0.0",
        "onboardAccessibility:false", "skipMultiplayerWarning:true", "joinedFirstServer:true", "tutorialStep:none",
        "narrator:0", "key_key.use:key.keyboard.r", "key_key.attack:key.keyboard.f", "fullscreen:false",
        "overrideWidth:1280", "overrideHeight:720", "soundCategory_master:0.0", "showSubtitles:true", ""]))

def allowed(lib):
    ok = True
    for rule in lib.get("rules", []):
        os_name = rule.get("os", {}).get("name")
        match = os_name is None or os_name == "osx"
        if match:
            ok = rule["action"] == "allow"
        elif rule["action"] == "allow" and os_name is not None:
            ok = ok and False if not any(r.get("os", {}).get("name") == "osx" for r in lib["rules"]) else ok
    return ok

cp = []
for lib in version["libraries"]:
    if not allowed(lib):
        continue
    art = lib.get("downloads", {}).get("artifact")
    if art:
        path = os.path.join(install, "libraries", art["path"])
        if "natives-macos" in path and platform.machine() == "arm64" and "arm64" not in path:
            continue
        if os.path.exists(path):
            cp.append(path)
cp.append(client_jar)
offline_uuid = uuid.UUID(bytes=__import__("hashlib").md5(("OfflinePlayer:" + username).encode()).digest(), version=3)
cmd = ["/opt/homebrew/opt/openjdk@25/bin/java", "-XstartOnFirstThread", "-Xmx2G", "-cp", ":".join(cp), version["mainClass"],
       "--username", username, "--uuid", str(offline_uuid).replace("-", ""), "--accessToken", "0", "--userType", "legacy",
       "--version", "26.3", "--gameDir", game_dir, "--assetsDir", os.path.join(install, "assets"),
       "--assetIndex", version["assetIndex"]["id"], "--width", "1280", "--height", "720", "--quickPlayMultiplayer", server]
log = open(os.path.join(game_dir, "client.log"), "w")
p = subprocess.Popen(cmd, stdout=log, stderr=subprocess.STDOUT, cwd=game_dir, start_new_session=True)
print("client pid", p.pid, "classpath entries", len(cp))
