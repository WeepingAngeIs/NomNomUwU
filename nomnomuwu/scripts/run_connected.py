#!/usr/bin/env python3
"""Supervise three disposable game JVMs on one standard GitHub-hosted runner."""
import hashlib
import json
import os
from pathlib import Path
import re
import signal
import socket
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / "run-connected"
SHARED = RUN / "shared"
PROCESSES = []
LOGS = []
SHARE_BETA6 = os.environ.get("NOM_SHARE_BETA6") == "true"
OPTOUT_BETA6 = os.environ.get("NOM_OPTOUT_BETA6") == "true"
REJOIN_BETA6 = os.environ.get("NOM_REJOIN_BETA6") == "true"
MILESTONE_BETA6 = os.environ.get("NOM_MILESTONE_BETA6") == "true"
FULL_PARTNER_BETA6 = os.environ.get("NOM_FULL_PARTNER_BETA6") == "true"
CONTAINER_BETA6 = os.environ.get("NOM_CONTAINER_SPLIT_BETA6") == "true"
EXACT_BETA6 = CONTAINER_BETA6 or SHARE_BETA6 or OPTOUT_BETA6 or REJOIN_BETA6 or MILESTONE_BETA6 or FULL_PARTNER_BETA6


def clean_env(display=None):
    keys = ("PATH", "JAVA_HOME", "NOMNOM_JAVA_HOME", "HOME", "LANG", "LC_ALL", "TZ",
            "GITHUB_SHA", "GITHUB_RUN_ID", "GITHUB_RUN_ATTEMPT", "GITHUB_REPOSITORY")
    result = {key: os.environ[key] for key in keys if key in os.environ}
    result.update(LIBGL_ALWAYS_SOFTWARE="true", ALSOFT_DRIVERS="null", LP_NUM_THREADS="2", MESA_GLTHREAD="false")
    if display:
        result["DISPLAY"] = display
    return result


def start(role, argv, env):
    log = (RUN / f"{role}-process.log").open("wb")
    LOGS.append(log)
    process = subprocess.Popen(argv, cwd=ROOT, stdin=subprocess.DEVNULL, stdout=log,
                               stderr=subprocess.STDOUT, env=env, start_new_session=True)
    PROCESSES.append((role, process))
    return process


def write_json(path, value):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(value, indent=2) + "\n")
    temporary.replace(path)


def read_json(path):
    if not path.is_file():
        return None
    return json.loads(path.read_text())


def terminate_all():
    for _, process in reversed(PROCESSES):
        if process.poll() is None:
            os.killpg(process.pid, signal.SIGTERM)
    deadline = time.monotonic() + 10
    for _, process in PROCESSES:
        if process.poll() is None:
            try:
                process.wait(timeout=max(0.1, deadline - time.monotonic()))
            except subprocess.TimeoutExpired:
                os.killpg(process.pid, signal.SIGKILL)
    for log in LOGS:
        log.close()


def selected_diagnostics():
    """Keep exception/assertion excerpts, with launcher paths and identities removed."""
    excerpts = {}
    for role in ("server", "a", "b"):
        source = RUN / f"{role}-process.log"
        if not source.is_file():
            continue
        lines = []
        for line in source.read_text(errors="replace").splitlines():
            if not (re.search(r"(?:[\w.$]+(?:Exception|Error):|NOMNOMUWU_CONNECTED_.*FAIL|LLVM ERROR|SIGSEGV|SIGABRT|"
                              r"fatal error|Out of memory|Native memory allocation|pthread_create|std::bad_alloc|"
                              r"Aborted|GLFW error|GLXBad|X Error|double free|corrupted size)", line, re.I)
                    or "at dev.anya.nomnomuwu.connected." in line):
                continue
            if any(value in line.lower() for value in ("token", "secret", "authorization", "session", "password")):
                continue
            line = re.sub(r"(?:/[A-Za-z0-9_.,@+%:=~-]+){2,}", "<runner-path>", line)
            line = re.sub(r"\b[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\b", "<fixture-id>", line)
            line = re.sub(r"\b(?:[0-9]{1,3}\.){3}[0-9]{1,3}(?::[0-9]+)?\b", "<loopback>", line)
            lines.append(line[:500])
            if len(lines) == 40:
                break
        excerpts[role] = lines
    fatal = []
    for source in sorted(set(ROOT.glob("hs_err_pid*.log")) | set(RUN.rglob("hs_err_pid*.log"))):
        for line in source.read_text(errors="replace").splitlines()[:80]:
            if not re.search(r"^#.*(?:fatal error|SIG[A-Z]+|JRE version|Java VM|Problematic frame|Native memory|^#\s+[CVv]\s)", line):
                continue
            if any(value in line.lower() for value in ("token", "secret", "authorization", "password", "command line")):
                continue
            line = re.sub(r"(?:/[A-Za-z0-9_.,@+%:=~-]+){2,}", "<runner-path>", line)
            fatal.append(line[:500])
            if len(fatal) >= 20:
                break
    if fatal:
        excerpts["native_fatal_headers"] = fatal[:20]
    write_json(SHARED / "selected-diagnostics.json", excerpts)


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("GITHUB_REPOSITORY") != "WeepingAngeIs/NomNomUwU":
        raise RuntimeError("Hosted-only supervisor refuses a local or unrelated launch")
    identity = read_json(ROOT / "build/connected-inputs/input-provenance.json")
    if (not identity or identity.get("repository") != "WeepingAngeIs/NomNomUwU"
            or identity.get("commit") != os.environ.get("GITHUB_SHA")
            or identity.get("run_id") != os.environ.get("GITHUB_RUN_ID")
            or identity.get("rebuilt") is not (not EXACT_BETA6)):
        raise RuntimeError("CANDIDATE_BUILD_PROVENANCE_MISMATCH")
    expected = identity["production_jar"]
    version = "0.1.0-beta.6" if EXACT_BETA6 else "0.1.0-beta.4"
    if expected["file"] != f"NomNomUwU-1.21.1-neoforge-{version}.jar":
        raise RuntimeError("CANDIDATE_NAME_MISMATCH")
    if sum((CONTAINER_BETA6, SHARE_BETA6, OPTOUT_BETA6, REJOIN_BETA6, MILESTONE_BETA6, FULL_PARTNER_BETA6)) > 1:
        raise RuntimeError("SELECT_ONE_NARROW_BETA6_SCENARIO")
    if CONTAINER_BETA6:
        from container_split_inputs import verify
        verify()
    elif FULL_PARTNER_BETA6:
        from full_partner_inputs import verify
        verify()
    elif MILESTONE_BETA6:
        from milestone_inputs import verify
        verify()
    elif REJOIN_BETA6:
        from rejoin_inputs import verify
        verify()
    elif OPTOUT_BETA6:
        from optout_inputs import verify
        verify()
    elif SHARE_BETA6:
        from meal_share_inputs import verify
        verify()
    jar = ROOT / ("build/connected-inputs" if EXACT_BETA6 else "build/libs") / expected["file"]
    sha = expected["sha256"]
    if jar.stat().st_size != expected["bytes"] or hashlib.sha256(jar.read_bytes()).hexdigest() != sha:
        raise RuntimeError("CANDIDATE_INPUT_JAR_MISMATCH")
    # Never remove or open a pre-existing world. Each Actions workspace is disposable.
    if (RUN / "server/fixture-world").exists() or (SHARED / "supervisor-result.json").exists():
        raise RuntimeError("Connected verification requires a fresh disposable run directory")
    SHARED.mkdir(parents=True, exist_ok=True)
    launches = read_json(ROOT / "build/connected-launches.json")
    for role in ("server", "a", "b"):
        (RUN / role).mkdir(parents=True, exist_ok=True)
        if not Path(launches[role]).is_file():
            raise RuntimeError("Prepared game launch script missing")
    (RUN / "server/eula.txt").write_text("eula=true\n")
    (RUN / "server/server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25565\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=fixture-world\nlevel-type=minecraft:flat\nlevel-seed=12345\n"
        "generate-structures=false\nmax-players=2\nview-distance=3\nsimulation-distance=3\n"
        "spawn-protection=0\ngamemode=survival\ndifficulty=normal\npvp=false\n"
        "enable-query=false\nenable-rcon=false\nwhite-list=false\n"
        "motd=Disposable NomNomUwU connected verification\n")
    for role in ("a", "b"):
        (RUN / role / "options.txt").write_text(
            "autoJump:false\nenableVsync:false\nmaxFps:30\nrenderDistance:4\nsimulationDistance:4\n"
            "guiScale:2\npauseOnLostFocus:false\nonboardAccessibility:false\ntutorialStep:none\n"
            "narrator:0\nfullscreen:false\nsoundCategory_master:0.0\nskipMultiplayerWarning:true\n")
    outcome = {"status": "failed", "process_scope": "one dedicated server and two independent graphical client JVMs",
               "network_scope": "runner loopback only", "production_rebuilt": not EXACT_BETA6,
               "tested_jar_sha256": sha, "emi_installed": False, "started_roles": []}
    try:
        server = start("server", ["bash", launches["server"]], clean_env())
        outcome["started_roles"].append("server")
        deadline = time.monotonic() + 180
        while time.monotonic() < deadline:
            if server.poll() is not None:
                raise RuntimeError("SERVER_EXITED_BEFORE_ACCEPTING_CLIENTS")
            try:
                with socket.create_connection(("127.0.0.1", 25565), timeout=0.5):
                    break
            except OSError:
                time.sleep(1)
        else:
            raise RuntimeError("SERVER_START_TIMEOUT")
        for role, display in (("a", ":91"), ("b", ":92")):
            start("xvfb-" + role, ["Xvfb", display, "-screen", "0", "1280x800x24", "-nolisten", "tcp"], clean_env())
        time.sleep(2)
        first = start("a", ["bash", launches["a"]], clean_env(":91"))
        outcome["started_roles"].append("a")
        deadline = time.monotonic() + 120
        while time.monotonic() < deadline:
            if first.poll() is not None:
                raise RuntimeError("CLIENT_A_STARTUP_EXIT")
            if read_json(SHARED / "joined-a.json"):
                break
            time.sleep(1)
        else:
            raise RuntimeError("CLIENT_A_JOIN_TIMEOUT")
        start("b", ["bash", launches["b"]], clean_env(":92"))
        outcome["started_roles"].append("b")
        outcome["startup_policy"] = "First client joins before second client starts; bounded CPU and Mesa workers"
        deadline = time.monotonic() + 600
        while time.monotonic() < deadline:
            server_result = read_json(SHARED / "server-result.json")
            if server_result and server_result.get("status") == "failed":
                raise RuntimeError("CONNECTED_SERVER_SCENARIO_FAILED")
            clients = [read_json(SHARED / f"client-{role}-result.json") for role in ("a", "b")]
            if any(value and value.get("status") == "failed" for value in clients):
                raise RuntimeError("CONNECTED_CLIENT_SCENARIO_FAILED")
            if server_result and server_result.get("status") == "passed" and all(value and value.get("status") == "passed" for value in clients):
                outcome["status"] = "passed"
                break
            for role, process in PROCESSES:
                if process.poll() is not None and role in ("a", "b"):
                    value = read_json(SHARED / f"client-{role}-result.json")
                    if not value or value.get("status") != "passed":
                        raise RuntimeError("CLIENT_PROCESS_EXITED_BEFORE_COMPLETION_" + role.upper())
            if server.poll() is not None and not (server_result and server_result.get("status") == "passed"):
                raise RuntimeError("SERVER_EXITED_BEFORE_SCENARIO_COMPLETION")
            time.sleep(1)
        else:
            raise RuntimeError("CONNECTED_SCENARIO_TIMEOUT")
        if hashlib.sha256(jar.read_bytes()).hexdigest() != sha:
            raise RuntimeError("PRODUCTION_JAR_CHANGED_DURING_RUN")
        outcome["production_bytes_unchanged_after_run"] = True
    except Exception as error:
        outcome["status"] = "failed"
        # Only our bounded codes leave the runner; raw game logs remain private to the job workspace.
        code = str(error)
        outcome["failure_code"] = code if code.replace("_", "").isalnum() and len(code) <= 100 else "SUPERVISOR_FAILURE"
    finally:
        terminate_all()
        selected_diagnostics()
        outcome["process_exit_codes"] = {role: process.poll() for role, process in PROCESSES}
        write_json(SHARED / "supervisor-result.json", outcome)
    print("NOMNOM_CONNECTED_SUPERVISOR " + outcome["status"])
    if outcome["status"] != "passed":
        print("NOMNOM_CONNECTED_FAILURE " + outcome.get("failure_code", "UNKNOWN"))
        raise SystemExit(1)


if __name__ == "__main__":
    main()
