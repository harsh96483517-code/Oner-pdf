#!/usr/bin/env python3
"""
Pulls the newest Glasmio release (or a pinned one) into ./glasmio before the build.

  python3 scripts/update_glasmio.py latest        # newest GitHub release of NEORUAA/Glasmio
  python3 scripts/update_glasmio.py v0.1.7        # a specific release
  python3 scripts/update_glasmio.py bundled       # keep the copy that is checked in (no download)

Everything is prepared in a staging folder first and swapped in only when it all worked, so a failed update never leaves a
half-updated tree behind. The CI workflow treats a non-zero exit as "keep the bundled Glasmio".
"""
import json, os, re, shutil, sys, tempfile, urllib.request, zipfile

REPO = "NEORUAA/Glasmio"
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
GLASMIO = os.path.join(ROOT, "glasmio")
# Symbols that HARSH PDF needs as enum constants (GlasmioTabItem only takes the SfSymbol enum).
WANTED = [
    ("Folder", "folder"), ("FolderFilled", "folder.fill"),
    ("WrenchScrewdriver", "wrench.and.screwdriver"), ("WrenchScrewdriverFilled", "wrench.and.screwdriver.fill"),
    ("BooksVertical", "books.vertical"), ("BooksVerticalFilled", "books.vertical.fill"),
    ("ClockCirclePath", "clock.arrow.circlepath"), ("WandStars", "wand.and.stars"),
]
EXCLUDE_DIRS = {"build", ".gradle", "test", "androidTest"}


def http_get(url, accept=None):
    req = urllib.request.Request(url, headers={"User-Agent": "harsh-pdf-ci"})
    if accept:
        req.add_header("Accept", accept)
    token = os.environ.get("GITHUB_TOKEN")
    if token and "api.github.com" in url:
        req.add_header("Authorization", f"Bearer {token}")
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def resolve_tag(channel):
    if channel.lower() == "latest":
        data = json.loads(http_get(f"https://api.github.com/repos/{REPO}/releases/latest", "application/vnd.github+json"))
        return data["tag_name"]
    return channel if channel.startswith("v") else "v" + channel


def maven_has_kotlin(version):
    try:
        http_get(f"https://repo1.maven.org/maven2/org/jetbrains/kotlin/plugin/compose/"
                 f"org.jetbrains.kotlin.plugin.compose.gradle.plugin/{version}/"
                 f"org.jetbrains.kotlin.plugin.compose.gradle.plugin-{version}.pom")
        return True
    except Exception:
        return False


def copy_module(src, dst):
    shutil.copytree(src, dst, ignore=lambda d, names: [n for n in names if n in EXCLUDE_DIRS and
                                                     (n in ("build", ".gradle") or os.path.basename(d) == "src")])


def find_modules(upstream):
    """glasmio-scaffold and everything it (transitively) depends on."""
    need, todo = set(), ["glasmio-scaffold"]
    while todo:
        m = todo.pop()
        if m in need:
            continue
        gradle = os.path.join(upstream, m, "build.gradle.kts")
        if not os.path.isfile(gradle):
            raise RuntimeError(f"module {m} is missing in the new release")
        need.add(m)
        todo += re.findall(r'project\(":(glasmio-[\w-]+)"\)', open(gradle).read())
    return sorted(need)


def patch_symbols(icons_dir):
    enum_file = os.path.join(icons_dir, "src/main/java/io/github/neoruaa/glasmio/icons/SfSymbol.kt")
    catalog = open(os.path.join(os.path.dirname(enum_file), "SfSymbolCatalog.kt")).read()
    text = open(enum_file).read()
    header = re.search(r"enum class SfSymbol\(.*?\)\s*\{\n", text, re.S)
    if not header:
        raise RuntimeError("SfSymbol enum not found")
    lines = text.split("\n")
    head_line = text[:header.end()].count("\n")
    first = next(i for i in range(head_line, len(lines)) if re.match(r'\s*[A-Z]\w*\("', lines[i]))
    additions = []
    for enum_name, sf in WANTED:
        if f'"{sf}"' in text and re.search(r'\(\s*"' + re.escape(sf) + r'"\s*,', text):
            continue  # upstream already has it
        m = re.search(r'"' + re.escape(sf) + r'"\]\s*=\s*(0x[0-9A-Fa-f]+)', catalog)
        if not m:
            print(f"  warning: symbol {sf} not in the catalog, skipped")
            continue
        additions.append(f'    {enum_name}("{sf}", {m.group(1)}),')
        print(f"  patched SfSymbol.{enum_name}")
    lines[first + 1:first + 1] = ["    // HARSH PDF additions (code points taken from SfSymbolCatalog.kt)."] + additions if additions else []
    open(enum_file, "w").write("\n".join(lines))


def main():
    channel = sys.argv[1] if len(sys.argv) > 1 else "latest"
    if channel.lower() in ("bundled", "off", "none"):
        print("Glasmio: using the bundled copy (no update requested)")
        return
    tag = resolve_tag(channel)
    print(f"Glasmio: preparing {tag}")
    work = tempfile.mkdtemp(prefix="glasmio-")
    zpath = os.path.join(work, "src.zip")
    with open(zpath, "wb") as f:
        f.write(http_get(f"https://github.com/{REPO}/archive/refs/tags/{tag}.zip"))
    with zipfile.ZipFile(zpath) as z:
        z.extractall(os.path.join(work, "x"))
    up = next((os.path.join(dp) for dp, dn, _ in os.walk(os.path.join(work, "x")) if "glasmio-core" in dn), None)
    if not up:
        raise RuntimeError("downloaded archive has no glasmio-core module")

    stage = os.path.join(work, "stage")
    os.makedirs(stage)
    modules = find_modules(up)
    print("  modules:", ", ".join(modules))
    for m in modules:
        copy_module(os.path.join(up, m), os.path.join(stage, m))
    patch_symbols(os.path.join(stage, "glasmio-icons"))

    # ---- build facts from the new release
    root_kts = open(os.path.join(up, "build.gradle.kts")).read() if os.path.isfile(os.path.join(up, "build.gradle.kts")) else ""
    env = {"GLASMIO_TAG": tag}
    agp = re.search(r'id\("com\.android\.library"\)\s+version\s+"([^"]+)"', root_kts)
    if agp:
        env["ORG_GRADLE_PROJECT_agpVersion"] = agp.group(1)
    sdk = re.search(r'release\((\d+)\)\s*\{\s*minorApiLevel\s*=\s*(\d+)', root_kts)
    if sdk:
        env["ORG_GRADLE_PROJECT_compileSdkMajor"], env["ORG_GRADLE_PROJECT_compileSdkMinor"] = sdk.group(1), sdk.group(2)
        env["ANDROID_PLATFORM"] = f"android-{sdk.group(1)}" + (f".{sdk.group(2)}" if sdk.group(2) != "0" else "")
    glass = open(os.path.join(up, "glasmio-glass", "build.gradle.kts")).read()
    ndk = re.search(r'ndkVersion\s*=\s*"([^"]+)"', glass)
    cmake = re.search(r'cmake\s*\{[^}]*?version\s*=\s*"([^"]+)"', glass, re.S)
    if ndk:
        env["NDK_VERSION"] = ndk.group(1)
    if cmake:
        env["CMAKE_VERSION"] = cmake.group(1)
    kot = re.search(r'kotlin\.plugin\.compose"\)\s+version\s+"([^"]+)"', root_kts)
    if kot and maven_has_kotlin(kot.group(1)):
        env["ORG_GRADLE_PROJECT_kotlinVersion"] = kot.group(1)

    # ---- swap in
    if os.path.isdir(os.path.join(up, "scripts")):
        shutil.copytree(os.path.join(up, "scripts"), os.path.join(ROOT, "scripts"), dirs_exist_ok=True)  # keeps this script
    if os.path.isdir(os.path.join(up, "licenses")):
        shutil.rmtree(os.path.join(ROOT, "licenses"), ignore_errors=True)
        shutil.copytree(os.path.join(up, "licenses"), os.path.join(ROOT, "licenses"))
    for name in ("LICENSE", "THIRD_PARTY_NOTICES.md"):
        if os.path.isfile(os.path.join(up, name)):
            shutil.copy(os.path.join(up, name), os.path.join(ROOT, "GLASMIO-" + name))
    toml = os.path.join(up, "gradle", "libs.versions.toml")
    if os.path.isfile(toml):
        os.makedirs(os.path.join(ROOT, "gradle"), exist_ok=True)
        shutil.copy(toml, os.path.join(ROOT, "gradle", "libs.versions.toml"))
    wrapper = os.path.join(up, "gradle", "wrapper", "gradle-wrapper.properties")
    if os.path.isfile(wrapper):
        shutil.copy(wrapper, os.path.join(ROOT, "gradle", "wrapper", "gradle-wrapper.properties"))
    props_up = os.path.join(up, "gradle.properties")
    if os.path.isfile(props_up):
        mine_path = os.path.join(ROOT, "gradle.properties")
        mine = open(mine_path).read()
        have = {l.split("=", 1)[0].strip() for l in mine.splitlines() if "=" in l and not l.startswith("#")}
        add = [l for l in open(props_up).read().splitlines()
               if re.match(r'(android|kotlin)\.[\w.]+=', l) and l.split("=", 1)[0].strip() not in have]
        if add:
            open(mine_path, "a").write("\n# from Glasmio " + tag + "\n" + "\n".join(add) + "\n")

    old = GLASMIO + ".old"
    shutil.rmtree(old, ignore_errors=True)
    os.rename(GLASMIO, old)
    shutil.move(stage, GLASMIO)
    shutil.rmtree(old, ignore_errors=True)

    assets = os.path.join(ROOT, "app/src/main/assets")
    os.makedirs(assets, exist_ok=True)
    open(os.path.join(assets, "glasmio_version.txt"), "w").write(tag)

    gh_env = os.environ.get("GITHUB_ENV")
    for k, v in env.items():
        print(f"  {k}={v}")
        if gh_env:
            with open(gh_env, "a") as f:
                f.write(f"{k}={v}\n")
    print(f"Glasmio {tag} is ready")


if __name__ == "__main__":
    try:
        main()
    except Exception as e:  # the workflow then keeps the bundled copy
        print(f"Glasmio update failed: {e}")
        sys.exit(1)
