"""The checks behind release-check.sh that need no game: everything that can be left out by accident.

Usage:
  python release-check.py static
  python release-check.py results <all results file> <oldest versions results file>
  python release-check.py jars <Builds folder> <unix time the build started>

Prints one line per problem and exits with 1 if there is any.
"""
import json
import re
import sys
import time
import io
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
# What this project is: the same script runs the gate for Ragdoll Deaths, Ragdoll Stuff and Frostfleee Library Modules.
NAME = "Frostfleee Library Modules"
PACKAGE = "com/frostfleee/lib"
MOD_ID = "frostfleeelib"
# The mixin list (in src/main/resources), or None for a project without mixins of its own.
MIXINS = 'frostfleeelib.mixins.json'
# The settings screen and the class holding the settings it shows, or None.
SETTINGS = None
# Whether every jar carries the library inside it.
NESTS_LIBRARY = False
LOADERS = {"fabric": "Fabric", "quilt": "Quilt", "neoforge": "NeoForge", "forge": "Forge"}
BANDS = ["mc1_21_0", "mc1_21_2", "mc1_21_5", "mc1_21_9", "mc1_21_11", "mc26_1", "mc26_2", "mc26_4"]
# 1.21 and 1.21.1 swap these entries of the mixin list while building (see the processResources filters).
SWAPPED_ON_1_21_0 = {"EntityRendererMixin": ["ModelBakeMixin", "ModelRootMixin", "AgeableListModelAccessor", "CubeAccessor", "SlimeSquishMixin"],
                     "LivingEntityRendererAccessor": ["LivingEntityRendererFlipAccessor"], "EntityRenderStateMixin": []}

problems = []


def problem(text):
    problems.append(text)
    print("PROBLEM:", text)


def read(name):
    return (ROOT / name).read_bytes().decode("utf-8").replace("\r\n", "\n")


def properties(name):
    return dict(line.split("=", 1) for line in read(name).splitlines() if "=" in line and not line.startswith("#"))


def version():
    return properties("gradle.properties")["mod_version"]


def build_groups():
    """Every jar build-all.sh makes, as (loader, label)."""
    groups = set()
    for line in read("build-all.sh").splitlines():
        line = line.strip()
        m = re.match(r"(?:legacy_)?fabric_like \$loader \$name (\S+) ", line)
        if m:
            groups |= {("fabric", m[1]), ("quilt", m[1])}
        m = re.match(r"(?:legacy_)?fabric_like (fabric|quilt) \S+ (\S+) ", line)
        if m:
            groups.add((m[1], m[2]))
        m = re.match(r"(?:legacy_)?(neoforge|forge) (\S+) ", line)
        if m:
            groups.add((m[1], m[2]))
    return groups


def test_groups():
    """Every run selftest-all.sh makes: (normal runs, runs on the oldest version of a group)."""
    normal, edges = set(), set()
    for line in read("selftest-all.sh").splitlines():
        m = re.match(r"\s*run (\$loader|fabric|quilt|neoforge|forge) (\S+) ", line)
        if not m:
            continue
        loaders = ["fabric", "quilt"] if m[1] == "$loader" else [m[1]]
        (edges if m[2].endswith("-edge") else normal).update((loader, m[2]) for loader in loaders)
    return normal, edges


def mixins():
    if not MIXINS:
        return []
    config = json.loads(read("src/main/resources/" + MIXINS))
    return config.get("mixins", []) + config["client"]


# Listed only while building for these bands (see the build files' filters).
ADDED_ON = {"mc1_21_0": ["GameRendererFovInvoker"], "mc1_21_2": ["GameRendererFovInvoker"], "mc1_21_5": ["GameRendererFovInvoker"]}


def mixins_for(band):
    names = list(ADDED_ON.get(band, []))
    for name in mixins():
        if band == "mc1_21_0" and name in SWAPPED_ON_1_21_0:
            names += SWAPPED_ON_1_21_0[name]
        else:
            names.append(name)
    return names


def static():
    v = version()
    for name in ("legacy/gradle.properties", "neoforge/gradle.properties", "forge/gradle.properties"):
        if properties(name).get("mod_version") != v:
            problem(f"{name} does not say version {v}")
    if f"## {v}\n" not in read("CHANGELOG.md"):
        problem(f"CHANGELOG.md has no section for {v}")
    if f"{NAME} v{v}" not in read("README.md"):
        problem(f"README.md does not name the {v} jars")
    for name in ("README.md",):
        for old in set(re.findall(re.escape(NAME) + r" v(\d+\.\d+\.\d+)", read(name))) - {v}:
            problem(f"{name} still names version {old}")
    modrinth = ROOT / "MODRINTH.md"
    if modrinth.exists():
        for old in set(re.findall(re.escape(NAME) + r" (\d+\.\d+\.\d+)", read("MODRINTH.md"))) - {v}:
            problem(f"MODRINTH.md still names version {old}")
    if f"New in {v}" not in read("TESTING.md"):
        problem(f"TESTING.md has no section for what is new in {v}")

    # Every jar has a test run, and every test run a jar.
    builds = build_groups()
    normal, edges = test_groups()
    for group in sorted(builds - normal):
        problem(f"no self-test run for the jar {group}")
    for group in sorted(normal - builds):
        problem(f"self-test run {group} has no jar")
    if len(builds) < 29:
        problem(f"only {len(builds)} jars in build-all.sh")
    if not edges:
        problem("no oldest-version runs in selftest-all.sh")

    # Every mixin in the list exists for every game version, and none is forgotten in the list.
    main = ROOT / "src/main/java" / PACKAGE / "mixin"
    for band in BANDS if MIXINS else []:
        own = ROOT / "src" / band / "java" / PACKAGE / "mixin"
        listed = mixins_for(band)
        for name in listed:
            if not (main / f"{name}.java").exists() and not (own / f"{name}.java").exists():
                problem(f"{band}: the mixin list names {name}, which does not exist")
        for file in own.glob("*.java"):
            if file.stem not in listed:
                problem(f"{band}: {file.stem} is not in the mixin list")

    # Every setting has its name and tooltip, in every language.
    lang = ROOT / "src/main/resources/assets" / MOD_ID / "lang"
    tables = {}
    for file in lang.glob("*.json"):
        try:
            tables[file.stem] = json.loads(file.read_bytes().decode("utf-8"))
        except ValueError as error:
            problem(f"{file.name} is not valid JSON: {error}")
    english = tables.get("en_us", {})
    for name, table in tables.items():
        for key in sorted(set(english) - set(table)):
            problem(f"{name}.json lacks {key}")
        for key in sorted(set(table) - set(english)):
            problem(f"{name}.json has {key}, which en_us.json does not")
    if SETTINGS:
        screen = read(SETTINGS[0])
        fields = read(SETTINGS[1])
        for setting in set(re.findall(r'(?:toggle|slider|percent)\("(\w+)"', screen)):
            for key in (f"{MOD_ID}.config.{setting}", f"{MOD_ID}.config.{setting}.tooltip"):
                if key not in english:
                    problem(f"en_us.json lacks {key}")
            if not re.search(rf"\b{setting}\s*=", fields):
                problem(f"the settings screen shows {setting}, which the settings class does not have")


def results(all_file, edge_file):
    normal, edges = test_groups()
    for path, wanted in ((all_file, normal), (edge_file, edges)):
        seen = {}
        for line in Path(path).read_text(encoding="utf-8", errors="replace").splitlines():
            m = re.match(r"(\w+) (\S+): (.*)", line)
            if m:
                seen[(m[1], m[2])] = m[3]
        for group in sorted(wanted):
            result = seen.get(group)
            if result is None:
                problem(f"{group[0]} {group[1]}: did not run")
            elif not result.startswith("RESULT PASS"):
                problem(f"{group[0]} {group[1]}: {result[:300]}")



# The library holds the table of Fabric API builds the Fabric and Quilt jars carry modules from.
LIBRARY_ROOT = ROOT if NAME == "Frostfleee Library Modules" else ROOT.parent / "Frostfleee Library Modules"


def fabric_api_groups():
    """The game versions of each jar group in nested-fabric-api.properties."""
    groups = []
    for line in (LIBRARY_ROOT / "nested-fabric-api.properties").read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.startswith("#"):
            groups.append({entry.strip().split("@")[0] for entry in line.split("=", 1)[1].split(",")})
    return groups


# The Fabric Loader version Quilt Loader passes itself off as (its quilt.mod.json "provides"), 0.30.2 and 0.31.0-beta.6.
QUILT_FABRIC_LOADER = (0, 19, 5)


def quilt_can_load(need):
    """Whether a Fabric Loader requirement (like ">=0.19.3") is met by the version Quilt Loader provides."""
    for part in (need if isinstance(need, list) else [need]):
        for term in str(part).split():
            if term.startswith(">="):
                wanted = tuple(int(n) for n in term[2:].split("-")[0].split(".") if n.isdigit())
                if wanted > QUILT_FABRIC_LOADER:
                    return False
    return True


def check_fabric_api(jar_name, loader, jar, names):
    """A Fabric or Quilt jar needs no Fabric API: it (or the library in it) carries the modules for each of its game
    versions (see the library's nested-fabric-api.gradle), the resource loader among them, every one listed and there."""
    meta_name = "fabric.mod.json" if loader == "fabric" else "quilt.mod.json"
    own = json.loads(jar.read(meta_name))
    depends = own.get("depends", {}) if loader == "fabric" else own["quilt_loader"].get("depends", [])
    if "fabric-api" in [d.get("id") if isinstance(d, dict) else d for d in depends]:
        problem(f"{jar_name} still asks for Fabric API")
    inner, where = jar, jar_name
    if NESTS_LIBRARY:
        nested = "META-INF/jars/frostfleee-library-modules.jar"
        if nested not in names:
            return
        inner, where = zipfile.ZipFile(io.BytesIO(jar.read(nested))), jar_name + " (its library)"
    meta = json.loads(inner.read(meta_name))
    listed = [j["file"] for j in meta.get("jars", [])] if loader == "fabric" else meta["quilt_loader"].get("jars", [])
    inner_names = set(inner.namelist())
    modules = {}
    for entry in listed:
        if not entry.startswith("META-INF/jars/fabric-"):
            continue
        if entry not in inner_names:
            problem(f"{where} lists {entry}, which is not in it")
            continue
        with zipfile.ZipFile(io.BytesIO(inner.read(entry))) as module:
            info = json.loads(module.read("fabric.mod.json"))
        games = info.get("depends", {}).get("minecraft", [])
        if loader == "quilt" and not quilt_can_load(info.get("depends", {}).get("fabricloader", "*")):
            problem(f"{where}: {entry} needs Fabric Loader {info['depends']['fabricloader']}, more than Quilt Loader "
                    f"passes itself off as ({'.'.join(map(str, QUILT_FABRIC_LOADER))}), so it does not load on Quilt")
        modules.setdefault(info["id"], set()).update([games] if isinstance(games, str) else games)
    if not modules:
        problem(f"{where} carries no Fabric API modules")
        return
    if not {"fabric-resource-loader-v0", "fabric-resource-loader-v1"} & modules.keys():
        problem(f"{where} lacks Fabric API's resource loader (no textures or translations of its own without it)")
    covered = set().union(*modules.values())
    if covered not in fabric_api_groups():
        problem(f"{where}: its Fabric API modules are for {sorted(covered)}, not a group of nested-fabric-api.properties")
    # What every game version needs (a module another one needs only on some versions, like 26.3's screen API, may vary).
    loaders = [m for m in ("fabric-resource-loader-v0", "fabric-resource-loader-v1") if m in modules]
    for module in ["fabric-api-base", "fabric-lifecycle-events-v1"] + loaders[:1]:
        if modules.get(module, set()) != covered:
            problem(f"{where}: {module} is carried for {sorted(modules.get(module, set()))} of {sorted(covered)}")


def jars(folder, started):
    v = version()
    folder = Path(folder)
    for loader, label in sorted(build_groups()):
        name = LOADERS[loader]
        path = folder / name / v / f"{NAME} v{v} - {name} {label}.jar"
        if not path.exists():
            problem(f"missing jar: {path.name}")
            continue
        if path.stat().st_mtime < started:
            problem(f"not rebuilt by this check: {path.name}")
        with zipfile.ZipFile(path) as jar:
            names = set(jar.namelist())
            if loader in ("fabric", "quilt"):
                check_fabric_api(path.name, loader, jar, names)
            band = "mc1_21_0" if label.startswith("1.21-") else "other"
            for mixin in mixins_for(band):
                if f"{PACKAGE}/mixin/{mixin}.class" not in names:
                    problem(f"{path.name} lacks the mixin {mixin}")
            meta = [n for n in ("fabric.mod.json", "quilt.mod.json", "META-INF/mods.toml", "META-INF/neoforge.mods.toml") if n in names]
            if not meta or not any(v.encode() in jar.read(n) for n in meta):
                problem(f"{path.name} does not say version {v} in its mod information")
            if NESTS_LIBRARY:
                nested = "META-INF/jars/frostfleee-library-modules.jar" if loader in ("fabric", "quilt") else "META-INF/jarjar/frostfleee-library-modules.jar"
                if nested not in names:
                    problem(f"{path.name} does not carry the library ({nested})")
                elif loader not in ("fabric", "quilt") and "META-INF/jarjar/metadata.json" not in names:
                    problem(f"{path.name} carries the library without META-INF/jarjar/metadata.json")
                elif loader in ("fabric", "quilt"):
                    listed = jar.read("fabric.mod.json" if loader == "fabric" else "quilt.mod.json").decode("utf-8")
                    if "frostfleee-library-modules.jar" not in listed:
                        problem(f"{path.name} carries the library but its mod information does not list it")
    for name in LOADERS.values():
        expected = sum(1 for loader, _ in build_groups() if LOADERS[loader] == name)
        found = len(list((folder / name / v).glob("*.jar")))
        if found != expected:
            problem(f"{name}: {found} jars in the {v} folder, expected {expected}")


if __name__ == "__main__":
    command = sys.argv[1]
    if command == "static":
        static()
    elif command == "results":
        results(sys.argv[2], sys.argv[3])
    elif command == "jars":
        jars(sys.argv[2], float(sys.argv[3]))
    else:
        raise SystemExit(__doc__)
    print(f"{command}: {'OK' if not problems else str(len(problems)) + ' problem(s)'} ({time.strftime('%H:%M:%S')})")
    sys.exit(1 if problems else 0)
