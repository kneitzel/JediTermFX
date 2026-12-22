"""Verify the packaged demo in a clean graphical test account."""
import os
from pathlib import Path
import platform
import secrets
import subprocess
import tempfile

base = Path(__file__).resolve().parents[1] / "jeditermfx-app/target/app"
launcher = base / {
    "Darwin": "JediTermFX.app/Contents/MacOS/JediTermFX",
    "Linux": "JediTermFX/bin/JediTermFX",
    "Windows": "JediTermFX/JediTermFX.exe",
}[platform.system()]
with tempfile.TemporaryDirectory() as work:
    token = secrets.token_hex(8)
    Path(work, ".jediterm-check").write_text(token)
    env = dict(os.environ, HOME=work, JEDITERM_CHECK_TOKEN=token)
    if os.name != "nt":
        env.update(SHELL="/bin/bash", HISTFILE=os.devnull)
    print(platform.platform(), platform.machine(), "PowerShell" if os.name == "nt" else "Bash", flush=True)
    subprocess.run([launcher, "--verify-terminal"], cwd=work, env=env, check=True, timeout=60)
    pid, rows, columns, new_rows, new_columns = map(int, Path(work, "result.txt").read_text().split())
    if pid <= 0 or rows == new_rows or columns == new_columns:
        raise SystemExit("Invalid fixture result")
    if os.name == "nt":
        subprocess.run(["powershell.exe", "-NoProfile", "-Command",
                        f"if (Get-Process -Id {pid} -ErrorAction SilentlyContinue) {{exit 1}} else {{exit 0}}"],
                       check=True, timeout=10)
    else:
        try:
            os.kill(pid, 0)
        except ProcessLookupError:
            pass
        else:
            raise SystemExit("Shell still running")
    print(f"PASS fixture cwd, FIRST {columns}x{rows}, SECOND {new_columns}x{new_rows}, shell {pid} exited")
