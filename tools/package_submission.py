"""Creates dist/CS202_MarketLab_Barlas_Sen.zip from the last commit.

Run from anywhere: python tools/package_submission.py
Only committed files are packed, so the zip is exactly what is in git.
"""
import io
import re
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TARGET = ROOT / "dist" / "CS202_MarketLab_Barlas_Sen.zip"
FOLDER = "MarketLab/"
CONTENTS = ["README.md", "LICENSE", "marketlab_postgres.sql", "seed.sql", "db.properties", "run.bat", "run.sh",
            "lib", "src", "tests/java", "docs/screenshots"]
ALLOWED = {".java", ".sql", ".md", ".png", ".jar", ".bat", ".sh", ".properties", ""}


def git(*arguments):
    return subprocess.run(["git", *arguments], cwd=ROOT, check=True, capture_output=True).stdout


def problems(archive):
    names = [name for name in archive.namelist() if not name.endswith("/")]
    texts = {name: archive.read(name).decode("utf-8") for name in names if not name.endswith((".png", ".jar"))}
    for name in names:
        if Path(name).suffix not in ALLOWED:
            yield f"{name} doesn't belong in the zip"
    if len(re.findall(r"^CREATE TABLE ", texts[FOLDER + "marketlab_postgres.sql"], re.M)) != 79:
        yield "the DDL doesn't have 79 tables"
    if not any(name.startswith(FOLDER + "lib/postgresql-") for name in names):
        yield "the JDBC driver is missing"
    if "password=" in texts[FOLDER + "db.properties"].replace(" ", "").lower():
        yield "db.properties contains a password"
    if b"\r" in archive.read(FOLDER + "run.sh"):
        yield "run.sh has Windows line endings"
    for link in re.findall(r"\]\(([^)]+)\)", texts[FOLDER + "README.md"]):
        if not link.startswith("http") and FOLDER + link not in names:
            yield f"README.md links to {link}, which isn't in the zip"


def main():
    if git("status", "--porcelain", "--", *CONTENTS).strip():
        sys.exit("Commit your changes first. The zip is made from the last commit.")
    # Without autocrlf the files are packed as they are in git, on every computer.
    data = git("-c", "core.autocrlf=false", "archive", "--format=zip", "--prefix=" + FOLDER, "HEAD", "--", *CONTENTS)
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        found = list(problems(archive))
        count = sum(not name.endswith("/") for name in archive.namelist())
    if found:
        sys.exit("No zip was created:\n- " + "\n- ".join(found))
    TARGET.parent.mkdir(exist_ok=True)
    TARGET.write_bytes(data)
    print(f"{TARGET}\n{count} files, {len(data) / 1e6:.1f} MB, commit {git('rev-parse', '--short', 'HEAD').decode().strip()}")


if __name__ == "__main__":
    main()
