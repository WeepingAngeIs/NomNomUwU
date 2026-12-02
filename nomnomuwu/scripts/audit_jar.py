#!/usr/bin/env python3
"""Audit the hosted production artifact; no compilation, game launch, or deployment."""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import struct
import subprocess
import tomllib
import zipfile

MC = "1.21.1"
NEOFORGE = "21.1.249"
JAVA_RUNTIME = "21.0.13.1+2-LTS"
VERSION = "0.1.0-beta.6"
RANGES = {"minecraft": "[1.21.1]", "neoforge": "[21.1.249]", "loader": "[4,)", "java": "[21,22)"}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--verify-existing", action="store_true")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    jars = sorted(p for p in (root / "build/libs").glob("*.jar") if not p.name.endswith("-sources.jar"))
    require(len(jars) == 1, "Expected exactly one production JAR.")
    jar = jars[0]
    require(jar.name == f"NomNomUwU-1.21.1-neoforge-{VERSION}.jar", "Wrong production artifact name.")
    data = jar.read_bytes()
    with zipfile.ZipFile(jar) as archive:
        names = archive.namelist()
        require(archive.testzip() is None and len(names) == len(set(names)), "Invalid or duplicate JAR entries.")
        require(all(not PurePosixPath(n).is_absolute() and ".." not in PurePosixPath(n).parts for n in names), "Unsafe JAR entry.")
        require(not any("gametest" in n or "nomnomuwu_test" in n or n.endswith(".jar") for n in names), "Test fixture or nested JAR in production artifact.")
        metadata = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode("utf-8"))
        require(metadata["modLoader"] == "javafml" and metadata["loaderVersion"] == RANGES["loader"], "Unexpected language loader metadata.")
        require(len(metadata["mods"]) == 1 and metadata["mods"][0]["modId"] == "nomnomuwu"
                and metadata["mods"][0]["version"] == VERSION, "Unexpected mod identity.")
        dependencies = metadata["dependencies"]["nomnomuwu"]
        require(len(dependencies) == 2, "Unexpected dependency set.")
        for mod_id in ("minecraft", "neoforge"):
            selected = [d for d in dependencies if d["modId"] == mod_id]
            require(len(selected) == 1 and selected[0]["versionRange"] == RANGES[mod_id]
                    and selected[0]["type"] == "required" and selected[0]["side"] == "BOTH", "Wrong dependency range or side.")
        require(metadata["features"]["nomnomuwu"]["javaVersion"] == RANGES["java"], "Wrong Java feature range.")
        classes = [n for n in names if n.endswith(".class")]
        require(bool(classes), "No production classes.")
        require(all(archive.read(n)[:4] == b"\xca\xfe\xba\xbe" and struct.unpack(">H", archive.read(n)[6:8])[0] == 65
                    for n in classes), "Classes must target Java 21.")

    java_home = Path(os.environ["NOMNOM_JAVA_HOME"])
    properties = subprocess.run([str(java_home / "bin/java"), "-XshowSettings:properties", "-version"],
                                text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    values = dict(re.findall(r"^\s*(java\.(?:runtime\.version|vendor|version))\s*=\s*(.+)$",
                             properties.stderr, flags=re.MULTILINE))
    require(values.get("java.runtime.version") == JAVA_RUNTIME and values.get("java.version") == "21.0.13.1", "Hosted JVM differs from target.")
    javac = subprocess.run([str(java_home / "bin/javac"), "-version"], text=True, capture_output=True, check=True).stdout.strip()
    require(javac == "javac 21.0.13.1", "Hosted javac differs from target.")
    compiler = json.loads((root / "build/compiler-toolchain.json").read_text())
    require(compiler.get("java_language_version") == 21 and compiler.get("java_runtime_version") == JAVA_RUNTIME
            and compiler.get("neoforge") == NEOFORGE, "Actual compileJava toolchain or NeoForge dependency differs from target.")
    commit, run_id = os.environ["GITHUB_SHA"], os.environ["GITHUB_RUN_ID"]
    require(re.fullmatch(r"[0-9a-f]{40}", commit) and run_id.isdigit(), "Missing hosted source identity.")
    record = dict(file=jar.name, sha256=hashlib.sha256(data).hexdigest(), bytes=len(data), commit=commit,
                  run_id=run_id, minecraft=MC, neoforge=NEOFORGE, java=21, version=VERSION,
                  java_runtime_version=JAVA_RUNTIME, java_vendor=values["java.vendor"], javac_version=javac,
                  dependency_ranges=RANGES, class_count=len(classes), class_major_version=65,
                  compiler_toolchain=compiler, packaged_runtime_required=True)
    destination = root / "build/libs/provenance.json"
    if args.verify_existing:
        require(destination.is_file() and json.loads(destination.read_text()) == record,
                "Production artifact or compile/runtime identity changed during verification.")
    else:
        require(not destination.exists(), "Refusing to overwrite previous artifact provenance.")
        destination.write_text(json.dumps(record, indent=2) + "\n")
        with Path(os.environ["GITHUB_ENV"]).open("a") as environment:
            environment.write(f"NOMNOMUWU_EXPECTED_JAR_SHA256={record['sha256']}\n")
            environment.write(f"NOMNOMUWU_EXPECTED_JAR_BYTES={record['bytes']}\n")
    print(json.dumps(record, indent=2))


if __name__ == "__main__":
    main()
