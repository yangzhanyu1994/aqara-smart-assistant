#!/usr/bin/env bash
# Select the in-app Simplified Chinese preference before the first process start.
# Debug and preview builds are debuggable, so run-as can write SharedPreferences.
# Application.onCreate reads AppLanguagePreference.Chinese (enum name "Chinese",
# language tag "zh") and applies it on top of the emulator system locale.
set -euo pipefail
package="${1:?package name required}"
prefs="$(mktemp)"
trap 'rm -f "$prefs"' EXIT
cat >"$prefs" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="app_language">Chinese</string>
</map>
EOF
payload="$(base64 -w0 "$prefs")"
# One adb shell string so the device shell keeps the pipe inside run-as.
# Splitting this into adb arguments lets the device shell redirect as shell,
# which cannot create the app's shared_prefs directory.
adb shell "run-as ${package} sh -c \"mkdir -p shared_prefs && printf '%s' '${payload}' | base64 -d > shared_prefs/aqara_v3_local_prefs.xml && grep -F app_language shared_prefs/aqara_v3_local_prefs.xml\""
echo "Seeded in-app Simplified Chinese preference for ${package}"
