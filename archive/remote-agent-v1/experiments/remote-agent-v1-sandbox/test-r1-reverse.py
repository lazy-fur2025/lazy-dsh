#!/usr/bin/env python3
"""Test the disposable AVD's ADB mapping lifecycle without recording payloads."""
import argparse
import json
from pathlib import Path
import re
import socket
import subprocess
from concurrent.futures import ThreadPoolExecutor

BLOCK_SIZE = 32768


def adb_run(args, *words):
    return subprocess.run([*args, *words], check=True, capture_output=True, text=True, timeout=12).stdout.strip()


def exchange(listener):
    with listener.accept()[0] as peer:
        peer.settimeout(5)
        for octet in (0x31, 0x32, 0x33):
            data = bytearray()
            while len(data) < BLOCK_SIZE:
                part = peer.recv(BLOCK_SIZE - len(data))
                if not part:
                    raise RuntimeError("Premature read EOF from the disposable AVD")
                data.extend(part)
            if data != bytes([octet]) * BLOCK_SIZE:
                raise RuntimeError("Wrong synthetic test marker")
            peer.sendall(bytes(data))
    return 3


def main():
    argument = argparse.ArgumentParser()
    argument.add_argument("--connection", type=Path, required=True)
    argument.add_argument("--output", type=Path, required=True)
    args = argument.parse_args()
    lab = Path(__file__).resolve().parent
    connection = args.connection.resolve(strict=True)
    if not connection.is_relative_to((lab / ".local").resolve()):
        raise SystemExit("Use a disposable AVD record in the experiment")
    cfg = json.loads(connection.read_text(encoding="utf-8-sig"))
    if not re.fullmatch(r"emulator-55[5-9]\d|emulator-56[0-8]\d", cfg["serial"]) or not 15037 <= cfg["adbPort"] <= 15999:
        raise SystemExit("Expected disposable emulator identity")
    adb = [cfg["adb"], "-P", str(cfg["adbPort"]), "-s", cfg["serial"]]
    if adb_run(adb, "shell", "getprop", "ro.kernel.qemu") != "1":
        raise SystemExit("Expected emulator, no physical target")
    routes = adb_run(adb, "shell", "ip", "route", "show") + "\n" + adb_run(adb, "shell", "ip", "-6", "route", "show")
    if any(line.strip().startswith("default ") and " dev dummy0 " not in line and "linkdown" not in line.split()
           for line in routes.splitlines()):
        raise SystemExit("The test AVD must have no default route")
    empty = adb_run(adb, "reverse", "--list") == ""
    if not empty:
        raise SystemExit("The disposable AVD already has reverse mappings")

    result = {"Id": "C-reverse-stream", "Expected": "Two lifecycles, three 32 KiB blocks per direction per mapping, no remaining mapping",
              "Cycles": [], "Status": "FAIL"}
    try:
        for iteration in range(2):
            with socket.create_server(("127.0.0.1", 0), backlog=1) as listener:
                listener.settimeout(7)
                port = listener.getsockname()[1]
                mapping = f"tcp:{port}"
                adb_run(adb, "reverse", "--no-rebind", mapping, mapping)
                cycle = {"Iteration": iteration + 1, "Mapped": False, "BlocksEachWay": 0, "Removed": False}
                result["Cycles"].append(cycle)
                try:
                    cycle["Mapped"] = f"{mapping} {mapping}" in adb_run(adb, "reverse", "--list")
                    if not cycle["Mapped"]:
                        raise RuntimeError("Expected reverse rule missing")
                    # Only fixed repeated markers. The received data stays in memory
                    # and is checked, then discarded. No packets or TLS secrets are logged.
                    source = " ".join(f"head -c {BLOCK_SIZE} /dev/zero | tr '\\000' {digit};" for digit in "123")
                    command = f"( {source} sleep 1 ) | toybox nc -w 5 127.0.0.1 {port}"
                    with ThreadPoolExecutor(max_workers=1) as worker:
                        host = worker.submit(exchange, listener)
                        observed = adb_run(adb, "shell", command)
                        if observed != "".join(digit * BLOCK_SIZE for digit in "123"):
                            raise RuntimeError("Wrong synthetic reply in the disposable AVD")
                        cycle["BlocksEachWay"] = host.result(timeout=7)
                finally:
                    adb_run(adb, "reverse", "--remove", mapping)
                    cycle["Removed"] = adb_run(adb, "reverse", "--list") == ""
                if not cycle["Removed"]:
                    raise RuntimeError("Fixture mapping leaked beyond the trial")
        result["Status"] = "PASS"
    except (OSError, RuntimeError, subprocess.SubprocessError) as fault:
        result["Exception"] = type(fault).__name__
    finally:
        with args.output.open("x", encoding="utf8") as target:
            json.dump(result, target, indent=2)
            target.write("\n")
    print(result["Status"], result["Id"])
    return 0 if result["Status"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
