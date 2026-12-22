"""Builds the test modpack. Run by .github/workflows/pack.yml.

  make_pack.py resolve            pick Fabric API for MINECRAFT from Modrinth -> pack/fabric-api.json
  make_pack.py build <drawcraft.jar> <soundmimic.jar>   write dist/DrawCraft-test.mrpack and dist/server-mods.zip
"""
import hashlib, json, pathlib, sys, urllib.parse, urllib.request, zipfile

MINECRAFT = "26.4"
LOADER = "0.20.1"
HERE = pathlib.Path(__file__).parent
META = HERE / "fabric-api.json"


def get(url):
    request = urllib.request.Request(url, headers={"User-Agent": "HiTrippy/Drawcraft pack builder"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def resolve():
    query = urllib.parse.urlencode({"game_versions": json.dumps([MINECRAFT]), "loaders": json.dumps(["fabric"])})
    versions = json.loads(get("https://api.modrinth.com/v2/project/fabric-api/version?" + query))
    newest = max(versions, key=lambda v: (v["version_type"] == "release", v["date_published"]))
    file = next((f for f in newest["files"] if f["primary"]), newest["files"][0])
    META.write_text(json.dumps({"version": newest["version_number"], **file}))
    print(newest["version_number"])


def build(mod_jar, sound_jar):
    api = json.loads(META.read_text())
    data = get(api["url"])
    if hashlib.sha512(data).hexdigest() != api["hashes"]["sha512"]:
        sys.exit("Fabric API download failed its checksum")
    jar = pathlib.Path(mod_jar)
    sound = pathlib.Path(sound_jar)
    dist = pathlib.Path("dist")
    dist.mkdir(exist_ok=True)
    index = {
        "formatVersion": 1,
        "game": "minecraft",
        "versionId": "test-1",
        "name": "DrawCraft test",
        "summary": "DrawCraft, Sound Mimic (by felixxx_luar, MIT) and Fabric API.",
        "files": [{
            "path": "mods/" + api["filename"],
            "hashes": api["hashes"],
            "env": {"client": "required", "server": "required"},
            "downloads": [api["url"]],
            "fileSize": api["size"],
        }],
        "dependencies": {"minecraft": MINECRAFT, "fabric-loader": LOADER},
    }
    with zipfile.ZipFile(dist / "DrawCraft-test.mrpack", "w", zipfile.ZIP_DEFLATED) as pack:
        pack.writestr("modrinth.index.json", json.dumps(index, indent=2))
        pack.write(jar, "overrides/mods/" + jar.name)
        pack.write(sound, "overrides/mods/" + sound.name)
    with zipfile.ZipFile(dist / "server-mods.zip", "w", zipfile.ZIP_DEFLATED) as server:
        server.writestr("mods/" + api["filename"], data)
        server.write(jar, "mods/" + jar.name)
        server.write(sound, "mods/" + sound.name)


if __name__ == "__main__":
    resolve() if sys.argv[1] == "resolve" else build(sys.argv[2], sys.argv[3])
