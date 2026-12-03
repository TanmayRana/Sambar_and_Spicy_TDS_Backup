"""PostgreSQL native backup generation and validation using pg_dump and pg_restore."""

import hashlib
import os
import subprocess
from pathlib import Path


class DumpError(RuntimeError):
    """Raised when pg_dump or pg_restore validation fails."""


def compute_sha256(file_path: Path) -> str:
    h = hashlib.sha256()
    with open(file_path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def create_pg_dump(neon_direct_url: str, output_dump_path: Path) -> Path:
    """Run pg_dump in custom compressed format without owner/ACL."""
    output_dump_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [
        "pg_dump",
        "--format=custom",
        "--no-owner",
        "--no-acl",
        "--file",
        str(output_dump_path),
        neon_direct_url,
    ]
    env = os.environ.copy()
    result = subprocess.run(cmd, env=env, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise DumpError(f"pg_dump failed (exit {result.returncode}): {result.stderr.strip()}")
    if not output_dump_path.exists() or output_dump_path.stat().st_size == 0:
        raise DumpError("pg_dump produced an empty or missing dump file.")
    return output_dump_path


def validate_pg_dump(dump_path: Path) -> int:
    """Validate dump archive structure using pg_restore --list and return entry count."""
    cmd = ["pg_restore", "--list", str(dump_path)]
    result = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise DumpError(f"pg_restore --list failed (exit {result.returncode}): {result.stderr.strip()}")
    lines = [ln for ln in result.stdout.splitlines() if ln.strip() and not ln.strip().startswith(";")]
    if not lines:
        raise DumpError("pg_restore --list returned no archive entries.")
    return len(lines)
