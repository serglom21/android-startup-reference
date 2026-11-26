#!/usr/bin/env python3
"""Cold-start one mode N times and print a summary of REF_* log lines."""

import argparse
import re
import statistics
import subprocess
import time
from pathlib import Path

PKG = "dev.sample.startupref"
ACTIVITY = f"{PKG}/.PathActivity"
TAG = "StartupRef"


def adb(*args, timeout=45, check=True):
    return subprocess.run(
        ["adb", *args],
        check=check,
        capture_output=True,
        text=True,
        timeout=timeout,
    )


def set_mode(mode: str):
    adb("shell", f"run-as {PKG} sh -c 'mkdir -p files && printf %s {mode} > files/mode'")


def run_once(mode: str, timeout: int) -> str:
    adb("shell", "am", "force-stop", PKG)
    time.sleep(0.5)
    set_mode(mode)
    adb("logcat", "-c")
    adb(
        "shell",
        "am",
        "start",
        "-n",
        ACTIVITY,
        "--es",
        "mode",
        mode,
    )
    deadline = time.time() + timeout
    chunks = []
    while time.time() < deadline:
        time.sleep(2)
        out = adb("logcat", "-d", "-s", f"{TAG}:I", timeout=40).stdout
        chunks.append(out)
        if "REF_DONE" in out:
            return out
    return chunks[-1] if chunks else ""


def nums(lines, key):
    values = []
    for line in lines:
        match = re.search(rf"{key}=([0-9.]+|none)", line)
        if match and match.group(1) != "none":
            values.append(float(match.group(1)))
    return values


def summary(name, values):
    if not values:
        return f"{name}: none"
    ordered = sorted(values)
    mid = ordered[len(ordered) // 2]
    if len(ordered) % 2 == 0:
        mid = (ordered[len(ordered) // 2 - 1] + ordered[len(ordered) // 2]) / 2
    return (
        f"{name}: n={len(values)} min={min(values):.4g} p50={mid:.4g} max={max(values):.4g}"
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mode", required=True)
    parser.add_argument("--runs", type=int, default=10)
    parser.add_argument("--timeout", type=int, default=100)
    parser.add_argument("--out", required=True)
    args = parser.parse_args()
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    adb("shell", "pm", "path", PKG)
    for i in range(1, args.runs + 1):
        print(f"run {i} {args.mode}", flush=True)
        text = run_once(args.mode, args.timeout)
        (out / f"run-{i:02d}.log").write_text(text)
        done = "REF_DONE" in text
        print(f"  done={done} bytes={len(text)}", flush=True)
    logs = [p.read_text() for p in sorted(out.glob("run-*.log"))]
    ui = []
    for text in logs:
        for line in text.splitlines():
            if "REF_TX" in line and " op=ui.load " in line:
                ui.append(line)
    print(summary("ui.load duration_s", nums(ui, "duration_s")))
    print(summary("ui.load spans", nums(ui, "spans")))
    print(summary("full_display_s", nums(ui, "full_display_s")))
    print(summary("initial_display_s", nums(ui, "initial_display_s")))
    wont = sum(text.count("REF_WONT_BE_BOUND") for text in logs)
    print(f"wont_be_bound_lines={wont}")


if __name__ == "__main__":
    main()
