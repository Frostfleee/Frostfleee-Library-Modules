"""Checks that every release jar only calls JOML methods that the oldest game version it is for has.

A jar for several game versions is compiled against the newest of them, and the game ships its own JOML, which grows
between versions: a method that only the newest JOML has compiles fine and then fails on the oldest version with
NoSuchMethodError. The in-game self-test of the oldest version builds the mod from source against that version, so it
cannot see this; this check reads the built jars (and the library jar nested in them) instead.

Usage: python -I joml-check.py <Builds folder> <version>
"""
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

GRADLE = pathlib.Path.home() / ".gradle" / "caches"


def oldest_game_version(label):
    """The first game version a jar label covers: "26.2-26.3" -> 26.2, "26.1.x" -> 26.1, "1.21.5" -> 1.21.5."""
    first = label.split("-")[0]
    return first[:-2] if first.endswith(".x") else first


# Game versions no build of this machine set up (Loom's cache only has the ones some jar was built against, and is
# rebuilt now and then) are read from Mojang instead, and kept here.
OWN_CACHE = GRADLE / "joml-check"
MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"


def fetch(url, sha1=None):
    """The bytes at a URL, checked against their SHA-1 when it is known."""
    import hashlib
    import urllib.request
    req = urllib.request.Request(url, headers={"User-Agent": "joml-check"})
    with urllib.request.urlopen(req, timeout=60) as response:
        data = response.read()
    if sha1 and hashlib.sha1(data).hexdigest() != sha1:
        raise RuntimeError(f"{url}: SHA-1 does not match")
    return data


def version_file(game):
    """The game's version file: Loom's copy, else the one kept here, else Mojang's (then kept here)."""
    loom = GRADLE / "fabric-loom" / game / "mojang_minecraft_info.json"
    if loom.is_file():
        return loom.read_text(encoding="utf-8", errors="replace")
    own = OWN_CACHE / (game + ".json")
    if not own.is_file():
        import json
        try:
            manifest = json.loads(fetch(MANIFEST))
            entry = next((v for v in manifest["versions"] if v["id"] == game), None)
            if entry is None:
                return None
            data = fetch(entry["url"], entry.get("sha1"))
        except Exception as e:
            print(f"(could not read Minecraft {game}'s version file from Mojang: {e})")
            return None
        OWN_CACHE.mkdir(parents=True, exist_ok=True)
        own.write_bytes(data)
    return own.read_text(encoding="utf-8", errors="replace")


def joml_of(game):
    text = version_file(game)
    m = re.search(r"org\.joml:joml:([0-9.]+)", text) if text else None
    return m.group(1) if m else None


def joml_jar(version, game):
    for jar in (GRADLE / "modules-2" / "files-2.1" / "org.joml" / "joml" / version).glob("*/joml-" + version + ".jar"):
        return str(jar)
    own = OWN_CACHE / ("joml-" + version + ".jar")
    if own.is_file():
        return str(own)
    # The game's own copy, from where its version file says the game downloads it.
    import json
    try:
        library = next(l for l in json.loads(version_file(game))["libraries"] if l["name"] == "org.joml:joml:" + version)
        artifact = library["downloads"]["artifact"]
        data = fetch(artifact["url"], artifact.get("sha1"))
    except Exception as e:
        print(f"(could not download JOML {version} for Minecraft {game}: {e})")
        return None
    OWN_CACHE.mkdir(parents=True, exist_ok=True)
    own.write_bytes(data)
    return str(own)


def unpack(jar, out):
    with zipfile.ZipFile(jar) as z:
        for name in z.namelist():
            if name.endswith(".class"):
                target = os.path.join(out, name)
                os.makedirs(os.path.dirname(target), exist_ok=True)
                with open(target, "wb") as f:
                    f.write(z.read(name))
            elif name.endswith(".jar") and "frostfleee" in name.lower():
                nested = os.path.join(out, "_nested_" + os.path.basename(name))
                with open(nested, "wb") as f:
                    f.write(z.read(name))
                unpack(nested, out)


def calls(folder):
    files = [os.path.join(r, f) for r, _, fs in os.walk(folder) for f in fs if f.endswith(".class")]
    found = set()
    for i in range(0, len(files), 150):
        out = subprocess.run(["javap", "-v", "-p"] + files[i:i + 150], capture_output=True, text=True, errors="replace").stdout
        for m in re.finditer(r"(?:Methodref|InterfaceMethodref)\s+#\d+\.#\d+\s+//\s+(org/joml/[\w/$]+)\.(\"?[\w<>$]+\"?):(\([^)]*\)\S+)", out):
            found.add((m.group(1), m.group(2).strip('"'), m.group(3)))
    return found


class Joml:
    def __init__(self, jar):
        self.jar = jar
        self.classes = {}

    def _read(self, cls):
        if cls not in self.classes:
            out = subprocess.run(["javap", "-s", "-p", "-cp", self.jar, cls.replace("/", ".")], capture_output=True, text=True, errors="replace").stdout
            methods, parents, last = set(), [], None
            simple = cls.split("/")[-1].split("$")[-1]
            for line in out.splitlines():
                line = line.strip()
                header = re.match(r".*\b(?:class|interface)\s+[\w.$]+(?:<[^{]*>)?\s*(.*)\{", line)
                if header and not parents:
                    for kind in ("extends", "implements"):
                        m = re.search(kind + r"\s+([\w.$<>, ]+?)(?:\s+implements|\s*$)", header.group(1))
                        if m:
                            parents += [p.split("<")[0].strip().replace(".", "/") for p in m.group(1).split(",") if p.strip().startswith("org.joml")]
                if line.startswith("descriptor:"):
                    if last:
                        methods.add((last, line.split(":", 1)[1].strip()))
                    last = None
                else:
                    m = re.search(r"([\w<>$]+)\(", line)
                    last = m.group(1) if m else None
                    if last == simple or (last and last.endswith("." + simple)):
                        last = "<init>"
            self.classes[cls] = (bool(out.strip()), methods, parents)
        return self.classes[cls]

    def has(self, cls, name, desc, seen=None):
        seen = seen or set()
        if cls in seen:
            return False
        seen.add(cls)
        exists, methods, parents = self._read(cls)
        if not exists:
            return False
        if (name, desc) in methods:
            return True
        return any(self.has(p, name, desc, seen) for p in parents)


def main():
    builds, version = pathlib.Path(sys.argv[1]), sys.argv[2]
    problems, checked = [], 0
    jomls = {}
    for jar in sorted(builds.glob("*/" + version + "/*.jar")):
        label = jar.stem.split(" - ", 1)[1].split(" ", 1)[1]
        game = oldest_game_version(label)
        jv = joml_of(game)
        path = joml_jar(jv, game) if jv else None
        if not path:
            problems.append(f"{jar.name}: no JOML found for Minecraft {game} (its version file or JOML jar is neither in the Gradle cache nor readable from Mojang)")
            continue
        joml = jomls.setdefault(path, Joml(path))
        tmp = tempfile.mkdtemp()
        try:
            unpack(str(jar), tmp)
            for cls, name, desc in sorted(calls(tmp)):
                if not joml.has(cls, name, desc):
                    problems.append(f"{jar.name}: calls {cls.replace('/', '.')}.{name}{desc}, which JOML {jv} (Minecraft {game}) does not have")
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
        checked += 1
    for p in problems:
        print("PROBLEM:", p)
    if checked == 0:
        print("PROBLEM: no jars found in", builds)
        return 1
    print(f"JOML: {checked} jars checked against the oldest game version each is for, {len(problems)} problem(s)")
    return 1 if problems or checked == 0 else 0


if __name__ == "__main__":
    sys.exit(main())
