#!/usr/bin/env python3
"""Real app backup, validation and application on a disposable Android 35 debug emulator."""
import argparse, io, json, pathlib, sqlite3, subprocess, tempfile, time, zipfile

p = argparse.ArgumentParser()
p.add_argument("--package", required=True)
p.add_argument("--edition", required=True, choices=["full", "nutrition"])
p.add_argument("--output", required=True, type=pathlib.Path)
args = p.parse_args()
pkg = args.package
assert pkg == ("app.falseheat.openmemeband.debug" if args.edition == "full" else "app.falseheat.openmemeband.nutrition.debug")
devices = [line.split()[0] for line in subprocess.check_output(["adb", "devices"], text=True).splitlines()[1:] if line.endswith("\tdevice")]
assert len(devices) == 1 and devices[0].startswith("emulator-")
adb = ["adb", "-s", devices[0]]
def run(*cmd, input=None, check=True, timeout=30):
    return subprocess.run(adb+list(cmd), input=input, check=check, capture_output=True, timeout=timeout)
def shell(*cmd, **kw):
    return run("shell", *cmd, **kw).stdout.decode(errors="replace").strip()
def call(op, expected, **kwargs):
    shell("run-as", pkg, "rm", "-f", "cache/restore-audit-result.txt")
    command = ["am", "broadcast", "-n", pkg+"/club.touchtech.openmemeband.audit.RestoreAuditReceiver", "--es", "op", op]
    for k,v in kwargs.items():
        command += ["--es", k, v]
    result = shell(*command, timeout=40)
    deadline=time.monotonic()+35
    while time.monotonic()<deadline:
        output = shell("run-as", pkg, "cat", "cache/restore-audit-result.txt", check=False)
        if output.startswith(("OK", "ERR")):
            assert output.startswith(expected), (result, output, expected)
            print("PASS", output, flush=True)
            return
        time.sleep(.5)
    raise AssertionError((op, result, "missing result"))
def put_file(name, raw):
    run("shell", "run-as", pkg, "sh", "-c", f"'cat > files/{name}'", input=raw)
def launch():
    x=shell("am","start","-W","-n",pkg+"/club.touchtech.openmemeband.MainActivity", timeout=60)
    assert "Status: ok" in x and "Error:" not in x, x
try:
    shell("svc","wifi","disable")
    shell("svc","data","disable")
    shell("wm","density","320")
    launch()
    call("seed","OK seed BEFORE",name="BEFORE")
    call("backup","OK backup")
    data=run("exec-out","run-as",pkg,"cat","files/restore-audit.zip").stdout
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        manifest=json.loads(z.read("openmemeband-backup.json"))
        assert "databases/health.db" in z.namelist()
    call("seed","OK seed AFTER",name="AFTER")
    call("read","OK read AFTER")
    for filename,entry,value in [
        ("missing.zip","files/qr_codes.json",b"[]"),
        ("corrupt.zip","databases/health.db",b"corrupt"*30),
    ]:
        out=io.BytesIO()
        with zipfile.ZipFile(out,"w") as z:
            z.writestr("openmemeband-backup.json",json.dumps({**manifest,"files":1}))
            z.writestr(entry,value)
        put_file(filename,out.getvalue())
        call("stage","OK stage rejected",file=filename)
        call("read","OK read AFTER")
    with tempfile.TemporaryDirectory() as d:
        path=pathlib.Path(d)/"health.db"
        con=sqlite3.connect(path); con.execute("CREATE TABLE unrelated(a)"); con.execute(f"PRAGMA user_version={int(manifest['databaseVersion'])}");con.close()
        out=io.BytesIO()
        with zipfile.ZipFile(out,"w") as z:
            z.writestr("openmemeband-backup.json",json.dumps({**manifest,"files":1}))
            z.writestr("databases/health.db",path.read_bytes())
        put_file("schema.zip",out.getvalue())
        call("stage","OK stage rejected",file="schema.zip")
        call("read","OK read AFTER")
    call("stage","OK stage staged",file="restore-audit.zip")
    call("read","OK read AFTER")
    # AppBackup.confirmAndRestart writes READY then exits. Here the fixture supplies this exact marker
    # after stageRestore to let a fresh normal process exercise production applyPending.
    shell("am","force-stop",pkg)
    shell("run-as",pkg,"sh","-c","'printf READY > no_backup/restore/.phase'")
    launch()
    call("read","OK read BEFORE")
    call("search","OK search typo")
    # Exercise the new V23 migration on an actual V22-equivalent exported DB and normal startup.
    with tempfile.TemporaryDirectory() as d:
        with zipfile.ZipFile(io.BytesIO(data)) as original:
            path=pathlib.Path(d)/"health.db"
            path.write_bytes(original.read("databases/health.db"))
            if "databases/health.db-wal" in original.namelist():
                pathlib.Path(str(path)+"-wal").write_bytes(original.read("databases/health.db-wal"))
            con=sqlite3.connect(path)
            con.execute("DROP TABLE health_plan_journal")
            con.execute("PRAGMA user_version=22")
            con.commit()
            con.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchall()
            con.close()
            files={name: original.read(name) for name in original.namelist() if name not in
                   ("openmemeband-backup.json","databases/health.db","databases/health.db-wal","databases/health.db-shm")}
            files["databases/health.db"]=path.read_bytes()
            out=io.BytesIO()
            with zipfile.ZipFile(out,"w") as z:
                z.writestr("openmemeband-backup.json",json.dumps({**manifest,"files":len(files),"databaseVersion":22}))
                for name, value in files.items(): z.writestr(name,value)
    put_file("v22.zip",out.getvalue())
    call("seed","OK seed AFTER",name="AFTER")
    call("stage","OK stage staged",file="v22.zip")
    call("read","OK read AFTER version 23")
    shell("am","force-stop",pkg)
    shell("run-as",pkg,"sh","-c","'printf READY > no_backup/restore/.phase'")
    launch()
    call("read","OK read BEFORE version 23")
    # The nutrition edition is the priority: stop after durable SQLite commit, then recover
    # only DataStore on the normal app startup, keeping later SQLite observations untouched.
    if args.edition=="nutrition":
        call("journal_seed","OK journal pending")
        shell("am","force-stop",pkg)
        launch()
        call("journal_read","OK journal recovered")
        shell("am","force-stop",pkg)
        launch()
        call("journal_read","OK journal recovered")
    print("ALL RESTORE, CATALOG AND PROFILE RECOVERY CHECKS PASSED",flush=True)
finally:
    args.output.mkdir(exist_ok=True,parents=True)
    (args.output/"logcat.txt").write_bytes(run("logcat","-d",check=False).stdout)
