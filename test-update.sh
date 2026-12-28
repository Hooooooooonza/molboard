#!/bin/bash
# Checks that the finished package (package.sh) can update itself: a small local server offers a made-up version 99.0.0,
# which is this one with another number. Works on Linux and in Git Bash on Windows; it opens windows.
set -e
cd "$(dirname "$0")"
python=$(command -v python3 || command -v python)
port=8792
work="$PWD/target/update test"
rm -rf "$work"
mkdir -p "$work/server/v99.0.0"
cp -r target/dist/MolBoard "$work/"
case "$(uname -s)" in
    Linux) windows=; app="$work/MolBoard/bin/MolBoard"; data="$work/data" ;;
    *) windows=1; app="$work/MolBoard/MolBoard.exe"; data="$(cygpath -m "$work/data")" ;;
esac

"$python" - target/molboard.jar "$work/server" <<'PY'
import hashlib, json, re, sys, zipfile
src, out = sys.argv[1], sys.argv[2]
jar = out + "/v99.0.0/molboard.jar"
with zipfile.ZipFile(src) as a, zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED, compresslevel=1) as b:
    for i in a.infolist():
        d = a.read(i)
        if i.filename == "META-INF/MANIFEST.MF":
            d, n = re.subn(rb"Implementation-Version: [0-9.]+", b"Implementation-Version: 99.0.0", d)
            assert n == 1
        b.writestr(i, d)
digest = hashlib.sha256(open(jar, "rb").read()).hexdigest()
json.dump({"tag_name": "v99.0.0", "assets": [{"name": "molboard.jar", "digest": "sha256:" + digest, "browser_download_url": "-"}]}, open(out + "/latest.json", "w"))
PY
"$python" -m http.server $port --bind 127.0.0.1 --directory "$work/server" >"$work/server.log" 2>&1 &
server=$!

# Command lines of the running programs that belong to this test.
running() {
    if [ -n "$windows" ]; then
        powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { \$_.Name -match '^(MolBoard|javaw?)\.exe$' } | ForEach-Object { \$_.Name + ' ' + \$_.CommandLine }" | tr -d '\r'
    else
        pgrep -af "update test/(MolBoard|data)" || true
    fi
}
updated() { running | grep -q -- "-jar .*molboard-99.0.0.jar"; }
installed() { running | grep -Ev -- "-jar .*molboard-[0-9]" | grep -q MolBoard; }
stop() {
    if [ -n "$windows" ]; then
        powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { \$_.Name -eq 'MolBoard.exe' -or (\$_.Name -match '^javaw?\.exe$' -and \$_.CommandLine -match 'update test') } | ForEach-Object { Stop-Process -Force -Id \$_.ProcessId -ErrorAction SilentlyContinue }"
    else
        pkill -f "update test/(MolBoard|data)" || true
    fi
    sleep 2
}
fail() {
    echo "FAILED: $1"
    running
    ls -la "$work/data" "$work/data/updates" || true
    cat "$work"/*.log || true
    stop
    kill $server
    exit 1
}
# Waits until a condition holds.
await() {
    for _ in $(seq 60); do
        if "$@"; then return 0; fi
        sleep 1
    done
    return 1
}
downloaded() { [ -f "$work/data/updates/molboard-99.0.0.jar" ]; }
opened() { [ -z "$(find "$work/data/updates" -name '*.wait')" ]; }
aside() { [ -f "$work/data/updates/molboard-100.0.0.jar.bad" ]; }

export MSYS_NO_PATHCONV=1
export JAVA_TOOL_OPTIONS="-Dmolboard.prefs=updatetest -Dmolboard.update.api=http://127.0.0.1:$port/latest.json -Dmolboard.update.files=http://127.0.0.1:$port/ \"-Dmolboard.data=$data\""

"$app" >"$work/1.log" 2>&1 &
await downloaded || fail "the new version was not downloaded"
installed || fail "the installed version does not run"
echo "1. downloaded in the background"
stop

"$app" >"$work/2.log" 2>&1 &
await updated || fail "the new version was not started"
await opened || fail "the new version did not open its window"
gone() { ! installed; }
await gone || fail "the installed version did not end"
sleep 5
updated || fail "the new version ended together with the installed one"
echo "2. the next start runs the new version, also after the installed one has ended"
stop

echo junk >"$work/data/updates/molboard-100.0.0.jar"
"$app" >"$work/3.log" 2>&1 &
await aside || fail "the damaged file was not put aside"
sleep 5
installed || fail "the installed version does not run instead of the damaged one"
echo "3. a damaged version is put aside and the installed one runs"
stop
kill $server
echo "The package can update itself."
