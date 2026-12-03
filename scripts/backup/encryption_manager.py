"""Backup encryption and decryption using age."""

from pathlib import Path
import subprocess


class EncryptionError(RuntimeError):
    """Raised when age encryption or decryption fails."""


def encrypt_file_with_age(input_path: Path, output_path: Path, recipient: str) -> Path:
    """Encrypt input_path to output_path using an age public key recipient."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = ["age", "-r", recipient, "-o", str(output_path), str(input_path)]
    result = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise EncryptionError(f"age encryption failed (exit {result.returncode}): {result.stderr.strip()}")
    if not output_path.exists() or output_path.stat().st_size == 0:
        raise EncryptionError("age produced an empty or missing encrypted file.")
    return output_path


def decrypt_file_with_age(encrypted_path: Path, output_path: Path, identity_file: Path) -> Path:
    """Decrypt encrypted_path to output_path using an age private identity file."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = ["age", "-d", "-i", str(identity_file), "-o", str(output_path), str(encrypted_path)]
    result = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise EncryptionError(f"age decryption failed (exit {result.returncode}): {result.stderr.strip()}")
    return output_path
