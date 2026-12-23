#!/usr/bin/env python3
"""Real SQLite database bytes and JVM transaction recovery (java classpath supplied by caller)."""
import sqlite3, tempfile, subprocess, sys
from pathlib import Path
if len(sys.argv) != 2:
    raise SystemExit("usage: test_restore_sqlite.py <classpath>")
for failure in ("commit", "interrupt"):
    with tempfile.TemporaryDirectory() as work:
        root = Path(work)
        base = root / "base"; base.mkdir()
        staging = root / "stage"; staging.mkdir()
        fresh = staging / "new"; fresh.mkdir()
        for folder, value in [(base,"old"), (fresh,"new")]:
            with sqlite3.connect(folder/"health.db") as db:
                db.execute("CREATE TABLE history(value TEXT)")
                db.execute("INSERT INTO history VALUES(?)",(value,))
                db.execute("PRAGMA user_version=22")
        command = ["java","-cp",sys.argv[1],"club.touchtech.openmemeband.backup.RestoreSqliteHarnessKt",work]
        result = subprocess.run(command+[failure])
        if failure == "interrupt":
            assert result.returncode == 29
            subprocess.run(command+["recover"],check=True)
        else:
            assert result.returncode == 0
        with sqlite3.connect(base/"health.db") as db:
            assert db.execute("PRAGMA integrity_check").fetchone()==("ok",)
            assert db.execute("PRAGMA user_version").fetchone()==(22,)
            assert db.execute("SELECT value FROM history").fetchone()==(("new" if failure=="commit" else "old"),)
        print(failure, "actual restored DB integrity and sentinel verified")
