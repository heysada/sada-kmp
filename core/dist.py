"""The published KMP core, from the repo's neutral one (ADR 034 §1).

The repo's core is neutral: Kotlin package `example.sdk.core`, coordinate `example.sdk:core`. A
coordinate is a Gradle property, but a package is in every source file, the Android namespace, the
JVM classes, the klibs' IR and the iOS binary, so the published build is made from a staged copy:
`stage` copies the project through scripts/sdk_stage.py (every dist's one rename), renames the
package to config/brands.json `sdk_core.android`, and writes `sdk_core`'s coordinate, framework and
repository into the copy's gradle.properties. scripts/sdk_swift_dist.py builds the one Apple kit, and
scripts/sdk_maven_dist.py every KMP SDK's Maven publication, from the same staged tree.

    uv run sdk/kmp/core/dist.py                        # brands.json names → build/dist/repo
    uv run sdk/kmp/core/dist.py --rename core=zz:core  # the gate's: made-up names (package zz.core)

The staged project carries what a published package does (scripts/sdk_package.py): this README.md,
the one LICENSE (written from scripts/sdk-LICENSE) and a CHANGELOG.md with a heading for
gradle.properties' `sdk.version`; staging fails on anything missing.

It publishes every target into a local Maven repository (`publishAllPublicationsToDistRepository`,
unsigned without a key; Maven Central is the public mirror's release workflow) and fails on any
source name left in what it wrote: jar, aar (and its classes.jar), klib, metadata and sources jars,
.module and .pom.
"""

from __future__ import annotations

import argparse
import importlib.util
import io
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SOURCE_PACKAGE = "example.sdk.core"
# What the neutral build names, in any spelling a build writes it: the package and group (dotted, as a
# path, as a module file name), its framework, and gradle.properties' neutral repository.
LEFT = re.compile(rb"example[./_]sdk|SdkCoreKit|example\.com/sdk-core")
# What the published build needs and the staged copy leaves out: the ABI dumps are the neutral
# build's (checkKotlinAbi runs on the source tree).
SKIP = ("core/api/",)
PACKAGE = re.compile(r"[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+")
_spec = importlib.util.spec_from_file_location("sdk_package", ROOT / "scripts/sdk_package.py")
PKG = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(PKG)
_spec = importlib.util.spec_from_file_location("sdk_stage", ROOT / "scripts/sdk_stage.py")
STAGE = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(STAGE)


def version() -> str:
    """The version being published: gradle.properties' `sdk.version`."""
    return re.search(r"^sdk\.version=(\S+)", (HERE / "gradle.properties").read_text(), re.MULTILINE)[1]


def names(rename: str | None = None) -> dict[str, str]:
    """The published names: brands.json `sdk_core`, or a made-up `group:artifact` (package group.artifact)."""
    core = json.loads((ROOT / "config/brands.json").read_text())["sdk_core"]
    if rename:
        group, artifact = rename.split(":")
        package, repository = f"{group}.{artifact}", f"https://{group}.invalid/{artifact}"
        swift = "".join(p.capitalize() for p in [*group.split("."), artifact])
    else:
        group, artifact = core["maven"].split(":")
        package, swift, repository = core["android"], core["spm"], core["repository"]["maven"]
    if not PACKAGE.fullmatch(package):
        sys.exit(f"{package!r} is not a Kotlin package")
    return {"group": group, "artifact": artifact, "package": package, "framework": f"{swift}Kit", "repository": repository}


def gradle_args(n: dict[str, str]) -> list[str]:
    return [f"-Psdk.{k}={n[k]}" for k in ("group", "artifact", "package", "framework", "repository")]


def stage(n: dict[str, str], out: Path) -> Path:
    """A copy of the core project with its Kotlin package renamed to n["package"], its
    gradle.properties naming the published build, and the files a published package carries;
    returns its root. The copy is scripts/sdk_stage.py's, every dist's one rename."""
    STAGE.stage(
        HERE,
        out,
        {SOURCE_PACKAGE: n["package"]},
        near={},
        properties={f"sdk.{k}": n[k] for k in ("group", "artifact", "package", "framework", "repository")},
        skip=SKIP,
    )
    PKG.write_license(out)
    missing = PKG.problems(out, version())
    if missing:
        sys.exit("the staged package is incomplete:\n  " + "\n  ".join(missing))
    return out


def leftovers(repo: Path) -> list[str]:
    """Each place in a published repository that still names the neutral build."""
    found: list[str] = []

    def scan(where: str, name: str, data: bytes) -> None:
        if LEFT.search(name.encode()) or LEFT.search(data):
            found.append(where)
        if name.endswith((".jar", ".aar", ".klib")):
            with zipfile.ZipFile(io.BytesIO(data)) as z:
                for entry in z.namelist():
                    scan(f"{where}!{entry}", entry, z.read(entry))

    for f in sorted(repo.rglob("*")):
        if f.is_file() and not f.name.endswith((".md5", ".sha1", ".sha256", ".sha512")):
            scan(str(f.relative_to(repo)), f.name, f.read_bytes())
    return found


def java_env() -> dict[str, str]:
    env = dict(os.environ)
    studio = Path("/Applications/Android Studio.app/Contents/jbr/Contents/Home")
    if "JAVA_HOME" not in env and studio.is_dir():
        env["JAVA_HOME"] = str(studio)
    sdk = Path.home() / "Library/Android/sdk"
    if "ANDROID_HOME" not in env and not (HERE / "local.properties").exists() and sdk.is_dir():
        env["ANDROID_HOME"] = str(sdk)
    return env


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--rename", help="core=group:artifact: ship under made-up names (the gate's pass)")
    ap.add_argument("--out", default=str(HERE / "build/dist"), help="where the staged project and repo go")
    ap.add_argument("--scan", metavar="REPO", help="only scan a published repository for source names")
    args = ap.parse_args()
    if args.scan:
        left = leftovers(Path(args.scan))
        print("\n".join(left) if left else "clean")
        return 1 if left else 0

    rename = None
    if args.rename:
        key, _, value = args.rename.partition("=")
        if key != "core" or not re.fullmatch(r"[a-z][a-z0-9_.]*:[a-z][a-z0-9_-]*", value):
            ap.error("--rename takes core=group:artifact")
        rename = value
    n = names(rename)
    out = Path(args.out).resolve()
    project = stage(n, out / "project")
    repo = out / "repo"
    shutil.rmtree(repo, ignore_errors=True)
    subprocess.run(
        [str(project / "gradlew"), "-p", str(project), "--quiet", *gradle_args(n),
         ":core:publishAllPublicationsToDistRepository"],
        check=True, env=java_env(),
    )
    shutil.copytree(project / "core/build/dist-repo", repo)
    left = leftovers(repo)
    if left:
        print("source names left in the published build:\n  " + "\n  ".join(left[:40]), file=sys.stderr)
        return 1
    published = sorted({p.parent.parent.name for p in repo.rglob("*.pom")})
    print(f"{repo}: {n['group']}:{n['artifact']} ({', '.join(published)}), package {n['package']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
