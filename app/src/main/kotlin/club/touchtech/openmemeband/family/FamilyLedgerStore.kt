package club.touchtech.openmemeband.family

import android.database.sqlite.SQLiteDatabase
import java.util.UUID

/** Native owner-local stock writes and guest accepted writes share the same journal. Triggers execute
 * in the existing inventory transaction, including diary corrections and manual family consumption. */
internal fun SQLiteDatabase.ensureFamilyLedger() {
    beginTransaction()
    try {
        execSQL("""CREATE TABLE IF NOT EXISTS family_events (
            group_id TEXT NOT NULL, revision INTEGER NOT NULL, global_id TEXT NOT NULL,
            kind TEXT NOT NULL, stock_before INTEGER, stock_after INTEGER,
            PRIMARY KEY(group_id, revision))""")
        execSQL("""CREATE TABLE IF NOT EXISTS family_guest_cache (
            group_id TEXT NOT NULL, peer TEXT NOT NULL, revision INTEGER NOT NULL,
            snapshot BLOB NOT NULL, last_sync INTEGER NOT NULL, PRIMARY KEY(group_id, peer))""")
        execSQL("""CREATE TABLE IF NOT EXISTS family_guest_events (
            group_id TEXT NOT NULL, peer TEXT NOT NULL, revision INTEGER NOT NULL, global_id TEXT NOT NULL,
            kind TEXT NOT NULL, stock_before INTEGER, stock_after INTEGER,
            PRIMARY KEY(group_id, peer, revision))""")
        // A recipe UUID revoked by the owner must not be resurrected by a newly queued
        // publish with that same UUID. Keep tombstones beyond the bounded change journal.
        execSQL("""CREATE TABLE IF NOT EXISTS family_recipe_tombstones (
            group_id TEXT NOT NULL, global_id TEXT NOT NULL, PRIMARY KEY(group_id,global_id))""")
        execSQL("""INSERT OR IGNORE INTO family_recipe_tombstones(group_id,global_id)
            SELECT e.group_id,e.global_id FROM family_events e
            WHERE e.kind='UNSHARE_RECIPE' AND NOT EXISTS(
                SELECT 1 FROM family_objects f WHERE f.group_id=e.group_id AND f.global_id=e.global_id AND f.kind='recipe')""")
        execSQL("""CREATE TRIGGER IF NOT EXISTS family_recipe_tombstone AFTER DELETE ON family_objects
            WHEN OLD.kind='recipe' BEGIN
            INSERT OR IGNORE INTO family_recipe_tombstones(group_id,global_id)
            VALUES(OLD.group_id,OLD.global_id); END""")
        // The group revision is independent of other groups and never goes backward, even with pruning.
        execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_share AFTER INSERT ON family_objects
            WHEN NEW.kind IN ('recipe', 'batch') BEGIN
            INSERT INTO family_events(group_id,revision,global_id,kind,stock_before,stock_after)
            VALUES(NEW.group_id, (SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=NEW.group_id),
              NEW.global_id, CASE NEW.kind WHEN 'batch' THEN 'SHARE_BATCH' ELSE 'SHARE_RECIPE' END,
              NULL, CASE NEW.kind WHEN 'batch' THEN (SELECT remaining_units FROM nutrition_batches WHERE id=NEW.local_id) ELSE NULL END);
            END""")
        execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_unshare AFTER DELETE ON family_objects
            WHEN OLD.kind IN ('recipe', 'batch') BEGIN
            INSERT INTO family_events(group_id,revision,global_id,kind)
            VALUES(OLD.group_id, (SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=OLD.group_id),
              OLD.global_id, CASE OLD.kind WHEN 'batch' THEN 'UNSHARE_BATCH' ELSE 'UNSHARE_RECIPE' END);
            END""")
        execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_stock AFTER UPDATE OF remaining_units, cooked_units ON nutrition_batches
            WHEN OLD.remaining_units != NEW.remaining_units BEGIN
            INSERT INTO family_events(group_id,revision,global_id,kind,stock_before,stock_after)
            SELECT f.group_id, (SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=f.group_id),
              f.global_id,CASE WHEN OLD.cooked_units != NEW.cooked_units THEN 'YIELD' ELSE 'STOCK' END,OLD.remaining_units,NEW.remaining_units
            FROM family_objects f WHERE f.kind='batch' AND f.local_id=NEW.id;
            END""")
        execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_recipe AFTER UPDATE ON nutrition_recipe_templates BEGIN
            INSERT INTO family_events(group_id,revision,global_id,kind)
            SELECT f.group_id, (SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=f.group_id),
              f.global_id,'EDIT_RECIPE' FROM family_objects f WHERE f.kind='recipe' AND f.local_id=NEW.id;
            END""")
        execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_prune AFTER INSERT ON family_events BEGIN
            DELETE FROM family_events WHERE group_id=NEW.group_id AND revision <= NEW.revision-2000;
            END""")
        // Upgrade old pairings once: seed the CURRENT shared list, not fabricated historical deductions.
        execSQL("""CREATE TABLE IF NOT EXISTS family_ledger_initialized (id INTEGER PRIMARY KEY CHECK(id=1))""")
        val initialized = rawQuery("SELECT 1 FROM family_ledger_initialized", null).use { it.moveToFirst() }
        if (!initialized) {
            data class Seed(val group: String, val gid: String, val kind: String, val mass: Long?)
            val rows = rawQuery("""SELECT f.group_id,f.global_id,f.kind,b.remaining_units
                FROM family_objects f LEFT JOIN nutrition_batches b ON f.kind='batch' AND b.id=f.local_id
                WHERE f.kind IN ('recipe','batch') ORDER BY f.group_id,f.local_id""", null).use { c ->
                buildList { while (c.moveToNext()) add(Seed(c.getString(0), c.getString(1), c.getString(2), if (c.isNull(3)) null else c.getLong(3))) }
            }
            for (row in rows) {
                if (row.kind == "batch" && row.mass == null) continue
                execSQL("""INSERT INTO family_events(group_id,revision,global_id,kind,stock_after)
                    VALUES(?,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=?),?,?,?)""",
                    arrayOf<Any?>(row.group, row.group, row.gid, if (row.kind == "batch") "SHARE_BATCH" else "SHARE_RECIPE", row.mass))
            }
            execSQL("INSERT INTO family_ledger_initialized(id) VALUES(1)")
        }
        setTransactionSuccessful()
    } finally { endTransaction() }
}

internal fun SQLiteDatabase.familyRevision(group: UUID, known: Long): FamilyRevision {
    val events = rawQuery("""SELECT revision,global_id,kind,stock_before,stock_after FROM family_events
        WHERE group_id=? ORDER BY revision DESC LIMIT ?""", arrayOf(group.toString(), FamilyRevision.MAX_EVENTS.toString())).use { c ->
        buildList {
            while (c.moveToNext()) add(FamilyEvent(c.getLong(0), UUID.fromString(c.getString(1)), FamilyEventKind.valueOf(c.getString(2)),
                if (c.isNull(3)) null else c.getLong(3), if (c.isNull(4)) null else c.getLong(4)))
        }.asReversed()
    }
    val latest = events.lastOrNull()?.revision ?: 0L
    return FamilyRevision(latest, unchanged = known == latest, events)
}
