package club.touchtech.openmemeband.family

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.util.UUID

/** Separate from the private food library: a conflicting barcode must never overwrite local facts. */
internal fun SQLiteDatabase.ensureFamilyProducts() {
    execSQL("""CREATE TABLE IF NOT EXISTS family_published_products (
        group_id TEXT NOT NULL, global_id TEXT NOT NULL, content BLOB NOT NULL,
        removed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(group_id,global_id))""")
    execSQL("""CREATE TABLE IF NOT EXISTS family_guest_products (
        group_id TEXT NOT NULL, peer TEXT NOT NULL, global_id TEXT NOT NULL, content BLOB NOT NULL,
        PRIMARY KEY(group_id,peer,global_id))""")
    execSQL("""CREATE TABLE IF NOT EXISTS family_product_cache_version (
        group_id TEXT NOT NULL, peer TEXT NOT NULL, PRIMARY KEY(group_id,peer))""")
    execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_product_share AFTER INSERT ON family_objects
        WHEN NEW.kind='product' BEGIN
        INSERT INTO family_events(group_id,revision,global_id,kind)
        VALUES(NEW.group_id,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=NEW.group_id),
        NEW.global_id,'SHARE_PRODUCT'); END""")
    execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_product_unshare AFTER DELETE ON family_objects
        WHEN OLD.kind='product' BEGIN
        INSERT INTO family_events(group_id,revision,global_id,kind)
        VALUES(OLD.group_id,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=OLD.group_id),
        OLD.global_id,'UNSHARE_PRODUCT'); END""")
    execSQL("""CREATE TRIGGER IF NOT EXISTS family_event_product_edit AFTER UPDATE ON nutrition_foods
        BEGIN INSERT INTO family_events(group_id,revision,global_id,kind)
        SELECT f.group_id,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=f.group_id),
        f.global_id,'EDIT_PRODUCT' FROM family_objects f WHERE f.kind='product' AND f.local_id=NEW.id; END""")
    execSQL("""CREATE TRIGGER IF NOT EXISTS family_product_delete BEFORE DELETE ON nutrition_foods
        BEGIN DELETE FROM family_objects WHERE kind='product' AND local_id=OLD.id; END""")
    execSQL("""CREATE TRIGGER IF NOT EXISTS family_published_product_share AFTER INSERT ON family_published_products
        BEGIN INSERT INTO family_events(group_id,revision,global_id,kind)
        VALUES(NEW.group_id,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=NEW.group_id),
        NEW.global_id,'SHARE_PRODUCT'); END""")
    execSQL("""CREATE TRIGGER IF NOT EXISTS family_published_product_edit AFTER UPDATE ON family_published_products
        BEGIN INSERT INTO family_events(group_id,revision,global_id,kind)
        VALUES(NEW.group_id,(SELECT COALESCE(MAX(revision),0)+1 FROM family_events WHERE group_id=NEW.group_id),
        NEW.global_id,CASE WHEN NEW.removed=1 THEN 'UNSHARE_PRODUCT' ELSE 'EDIT_PRODUCT' END); END""")
}

internal fun SQLiteDatabase.publishedProducts(group: UUID): List<FamilyProduct> =
    rawQuery("SELECT content FROM family_published_products WHERE group_id=? AND removed=0 ORDER BY global_id",
        arrayOf(group.toString())).use { c -> buildList { while (c.moveToNext()) add(FamilyWire.decodeProduct(c.getBlob(0))) } }

internal fun SQLiteDatabase.productCacheSupported(invite: FamilyInvite): Boolean =
    rawQuery("SELECT 1 FROM family_product_cache_version WHERE group_id=? AND peer=?",
        arrayOf(invite.group.toString(), invite.peer.toString())).use { it.moveToFirst() }

internal fun SQLiteDatabase.cachedProducts(invite: FamilyInvite): List<FamilyProduct> =
    rawQuery("SELECT content FROM family_guest_products WHERE group_id=? AND peer=? ORDER BY global_id",
        arrayOf(invite.group.toString(), invite.peer.toString())).use { c -> buildList { while (c.moveToNext()) add(FamilyWire.decodeProduct(c.getBlob(0))) } }

internal fun SQLiteDatabase.replaceCachedProducts(invite: FamilyInvite, products: List<FamilyProduct>) {
    check(inTransaction())
    delete("family_guest_products", "group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString()))
    for (product in products) insertOrThrow("family_guest_products", null, ContentValues().apply {
        put("group_id", invite.group.toString()); put("peer", invite.peer.toString())
        put("global_id", product.id.toString()); put("content", FamilyWire.encodeProduct(product))
    })
    insertWithOnConflict("family_product_cache_version", null, ContentValues().apply {
        put("group_id", invite.group.toString()); put("peer", invite.peer.toString())
    }, SQLiteDatabase.CONFLICT_IGNORE)
}
