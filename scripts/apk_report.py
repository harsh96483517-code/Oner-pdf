#!/usr/bin/env python3
"""
APK size report: where the bytes go, plus a before/after comparison with the previous GitHub release.

  python3 scripts/apk_report.py path/to/app-release.apk [mapping.txt]

Writes apk-size-report.md, appends it to the GitHub job summary and exports APK_SIZE_MB for the release notes.
"""
import glob, json, os, re, shutil, subprocess, sys, urllib.request, zipfile

apk = sys.argv[1]
mapping = sys.argv[2] if len(sys.argv) > 2 else None
MB = 1024 * 1024
KB = 1024


def mb(n): return f"{n / MB:.2f} MB"


def category(name):
    if name.startswith("lib/"):
        return "Native libraries (.so)"
    if re.match(r"classes\d*\.dex$", name):
        return "Code (dex)"
    if name == "resources.arsc":
        return "Resource table (resources.arsc)"
    if name.startswith("res/"):
        return "Images (res/)" if re.search(r"\.(png|webp|jpe?g|gif)$", name) else "Other resources (xml)"
    if name.startswith("assets/"):
        low = name.lower()
        if "pdfbox" in low or "tom_roush" in low:
            return "Assets: PDFBox fonts, CMaps, glyph lists"
        if "sfcompose" in low or "symbol" in low:
            return "Assets: SF Symbols (icons)"
        return "Assets: other"
    if name.startswith("META-INF/"):
        return "Signature & metadata"
    return "Other"


z = zipfile.ZipFile(apk)
infos = [i for i in z.infolist() if not i.is_dir()]
size_on_disk = os.path.getsize(apk)

cats, abis = {}, {}
for i in infos:
    c = category(i.filename)
    a = cats.setdefault(c, [0, 0, 0])
    a[0] += i.compress_size; a[1] += i.file_size; a[2] += 1
    m = re.match(r"lib/([^/]+)/", i.filename)
    if m:
        b = abis.setdefault(m.group(1), [0, 0])
        b[0] += i.compress_size; b[1] += i.file_size

lines = []
add = lines.append
add(f"## APK size report: `{os.path.basename(apk)}`")
add("")
add(f"**APK file size: {mb(size_on_disk)}** ({len(infos)} files)")
add("")

# ---- before / after against the previous release
prev = None
repo = os.environ.get("GITHUB_REPOSITORY")
if repo:
    try:
        req = urllib.request.Request(f"https://api.github.com/repos/{repo}/releases?per_page=10",
                                     headers={"User-Agent": "harsh-pdf-ci", "Accept": "application/vnd.github+json"})
        if os.environ.get("GITHUB_TOKEN"):
            req.add_header("Authorization", "Bearer " + os.environ["GITHUB_TOKEN"])
        for rel in json.load(urllib.request.urlopen(req, timeout=30)):
            apks = [a for a in rel.get("assets", []) if a["name"].lower().endswith(".apk")]
            if apks:
                prev = (rel["tag_name"], apks[0]["size"]); break
    except Exception as e:
        add(f"_(previous release could not be read: {e})_\n")
if prev:
    delta = size_on_disk - prev[1]
    add(f"| | Previous release `{prev[0]}` | This build | Change |")
    add("|---|---|---|---|")
    add(f"| APK size | {mb(prev[1])} | {mb(size_on_disk)} | {'+' if delta > 0 else ''}{delta / MB:.2f} MB ({delta * 100 / prev[1]:+.1f}%) |")
    add("")
else:
    add("_No earlier release with an APK was found, so there is nothing to compare with yet._\n")

add("### Where the bytes are")
add("")
add("| Part of the APK | Files | Stored (compressed) | Uncompressed |")
add("|---|---:|---:|---:|")
for c, (cs, us, n) in sorted(cats.items(), key=lambda kv: -kv[1][0]):
    add(f"| {c} | {n} | {mb(cs)} | {mb(us)} |")
add("")
if abis:
    add("### Native libraries per CPU type")
    add("")
    for a, (cs, us) in sorted(abis.items()):
        add(f"- `{a}`: {mb(cs)} stored ({mb(us)} unpacked)")
    add("")

add("### 15 largest files")
add("")
add("| File | Stored | Uncompressed |")
add("|---|---:|---:|")
for i in sorted(infos, key=lambda i: -i.compress_size)[:15]:
    add(f"| `{i.filename}` | {i.compress_size / KB:.0f} KB | {i.file_size / KB:.0f} KB |")
add("")

# ---- code size per library family (apkanalyzer, when available)
tool = shutil.which("apkanalyzer") or next(iter(glob.glob(os.path.expandvars("$ANDROID_HOME/cmdline-tools/*/bin/apkanalyzer"))), None)
if tool:
    try:
        cmd = [tool, "dex", "packages", "--defined-only"]
        if mapping and os.path.isfile(mapping):
            cmd += ["--proguard-mappings", mapping]
        out = subprocess.run(cmd + [apk], capture_output=True, text=True, timeout=240).stdout
        groups = [("PDFBox-Android (PDF engine)", ("com.tom_roush", "org.apache", "com.gemalto")),
                  ("Glasmio (Liquid Glass)", ("io.github.neoruaa", "com.kyant", "top.yukonga")),
                  ("Jetpack Compose", ("androidx.compose",)), ("Other AndroidX", ("androidx",)),
                  ("Kotlin & coroutines", ("kotlin", "kotlinx")), ("HARSH PDF (this app)", ("com.harsh.pdf",))]
        sums = {}
        for ln in out.splitlines():
            p = ln.split()
            if len(p) >= 6 and p[0] == "P":
                name, size = p[-1], int(p[4]) if p[4].isdigit() else 0
                g = next((g for g, pre in groups if name.startswith(pre)), "Other / obfuscated")
                sums[g] = sums.get(g, 0) + size
        if sums:
            add("### Code (dex) by library, estimated")
            add("")
            add("| Library | Estimated size |")
            add("|---|---:|")
            for g, s in sorted(sums.items(), key=lambda kv: -kv[1]):
                add(f"| {g} | {s / KB:.0f} KB |")
            add("")
            if mapping:
                add("_Names are matched after de-obfuscation with mapping.txt._\n")
    except Exception as e:
        add(f"_(apkanalyzer breakdown skipped: {e})_\n")

if mapping and os.path.isfile(mapping):
    add(f"**R8 is active**: mapping.txt is {os.path.getsize(mapping) / KB:.0f} KB (kept as a build artifact to read crash traces).")
else:
    add("**R8 is not active in this build** (safe mode or fallback build).")

text = "\n".join(lines) + "\n"
open("apk-size-report.md", "w").write(text)
print(text)
if os.environ.get("GITHUB_STEP_SUMMARY"):
    open(os.environ["GITHUB_STEP_SUMMARY"], "a").write(text)
if os.environ.get("GITHUB_ENV"):
    open(os.environ["GITHUB_ENV"], "a").write(f"APK_SIZE_MB={size_on_disk / MB:.2f}\n")
