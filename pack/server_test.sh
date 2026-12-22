# Sets up a Fabric server the way a player would and checks that DrawCraft starts on it.
# Writes eula=true: the repository owner agreed to the Minecraft EULA for this throwaway test server.
set -euo pipefail
INSTALLER=$(curl -fsS https://meta.fabricmc.net/v2/versions/installer | python3 -c 'import json,sys; print(next(v["version"] for v in json.load(sys.stdin) if v["stable"]))')
mkdir -p build/server-test && cd build/server-test
curl -fsSLo server.jar "https://meta.fabricmc.net/v2/versions/loader/26.4/0.20.1/$INSTALLER/server/jar"
unzip -oq ../../dist/server-mods.zip
echo "eula=true" > eula.txt
mkfifo console
java -Xmx2G -jar server.jar nogui < console > server.log 2>&1 &
SERVER=$!
exec 3> console
for _ in $(seq 1 90); do
  grep -qE 'Done \(|DrawCraft is disabled' server.log && break
  kill -0 $SERVER 2>/dev/null || break
  sleep 5
done
sleep 5
echo stop >&3 || true
timeout 60 tail --pid=$SERVER -f /dev/null || kill $SERVER
grep -E 'drawcraft|DrawCraft|Done \(|ERROR|Exception' server.log || true
grep -qi "soundmimic" server.log
grep -q 'DrawCraft ready' server.log
grep -q 'Done (' server.log
echo "SERVER TEST PASSED"
