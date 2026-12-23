import sqlite3

def db():
    conn=sqlite3.connect(':memory:', isolation_level=None)
    conn.executescript('''CREATE TABLE body_measurements(id INTEGER PRIMARY KEY, ts INTEGER, weight REAL, source TEXT, source_id TEXT UNIQUE);
    CREATE TABLE nutrition_targets(id INTEGER PRIMARY KEY, kcal REAL);
    CREATE TABLE nutrition_day_targets(day TEXT PRIMARY KEY, kcal REAL);
    CREATE TABLE health_plan_journal(singleton INTEGER PRIMARY KEY CHECK(singleton=1), operation_id TEXT NOT NULL, expected_profile TEXT,
      expected_goals TEXT NOT NULL, desired_profile TEXT NOT NULL, desired_goals TEXT NOT NULL, conflicted INTEGER NOT NULL DEFAULT 0);
    INSERT INTO body_measurements VALUES(1,1,100,'MANUAL',NULL);
    INSERT INTO nutrition_targets VALUES(1,2500);
    INSERT INTO nutrition_day_targets VALUES('2026-12-22',2500);
    ''')
    return conn

def commit(conn,fail=None):
    conn.execute('BEGIN')
    try:
        conn.execute("INSERT INTO body_measurements(ts,weight,source,source_id) VALUES(2,98,'MANUAL','health-plan:op')")
        if fail=='weight': raise RuntimeError()
        conn.execute("INSERT OR REPLACE INTO nutrition_targets VALUES(1,2200)")
        if fail=='nutrition': raise RuntimeError()
        conn.execute("INSERT OR REPLACE INTO nutrition_day_targets VALUES('2026-12-23',2200)")
        if fail=='snapshot': raise RuntimeError()
        conn.execute("INSERT OR REPLACE INTO health_plan_journal VALUES(1,'op','old','old','new','new',0)")
        if fail=='journal': raise RuntimeError()
        conn.execute('COMMIT')
    except RuntimeError:
        conn.execute('ROLLBACK')

for stage in ['weight','nutrition','snapshot','journal']:
    conn=db();commit(conn,stage)
    assert conn.execute('SELECT COUNT(*) FROM body_measurements').fetchone()[0]==1
    assert conn.execute('SELECT kcal FROM nutrition_targets').fetchone()[0]==2500
    assert conn.execute('SELECT COUNT(*) FROM health_plan_journal').fetchone()[0]==0
    assert conn.execute("SELECT kcal FROM nutrition_day_targets WHERE day='2026-12-23'").fetchone() is None
conn=db();commit(conn)
assert conn.execute('SELECT COUNT(*) FROM body_measurements').fetchone()[0]==2
assert conn.execute("SELECT kcal FROM nutrition_day_targets WHERE day='2026-12-22'").fetchone()[0]==2500
# Later edits stay intact because recovery acknowledges only matching journal ID.
conn.execute("UPDATE nutrition_targets SET kcal=2300")
conn.execute("INSERT INTO body_measurements(ts,weight,source) VALUES(3,97,'MANUAL')")
conn.execute("DELETE FROM health_plan_journal WHERE singleton=1 AND operation_id='wrong'")
assert conn.execute("SELECT COUNT(*) FROM health_plan_journal").fetchone()[0]==1
conn.execute("DELETE FROM health_plan_journal WHERE singleton=1 AND operation_id='op'")
assert conn.execute('SELECT kcal FROM nutrition_targets').fetchone()[0]==2300
assert conn.execute('SELECT COUNT(*) FROM body_measurements').fetchone()[0]==3
print('SQLite synthetic: 4 rollback fault boundaries, committed journal and late edits preserved')
