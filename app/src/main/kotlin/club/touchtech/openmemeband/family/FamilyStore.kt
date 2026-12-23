package club.touchtech.openmemeband.family

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.changeBatchStock
import club.touchtech.openmemeband.health.importSharedDish
import club.touchtech.openmemeband.health.logNutritionFood
import club.touchtech.openmemeband.health.nutritionBatchIngredients
import club.touchtech.openmemeband.health.nutritionBatches
import club.touchtech.openmemeband.health.nutritionFoods
import club.touchtech.openmemeband.health.nutritionRecipeTemplates
import club.touchtech.openmemeband.health.preparedDish
import club.touchtech.openmemeband.health.putNutritionExtras
import club.touchtech.openmemeband.health.saveRecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.hasPlausibleNutritionMass
import club.touchtech.openmemeband.ui.nutrition.NutritionShareCodec
import club.touchtech.openmemeband.ui.nutrition.NutritionSharePayload
import club.touchtech.openmemeband.ui.nutrition.matchesSharedDish
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

internal data class FamilySelection(val recipes: Set<Long> = emptySet(), val batches: Set<Long> = emptySet(), val products: Set<Long> = emptySet())
internal data class FamilyDiaryDraft(val batch: FamilyBatch, val day: LocalDate, val meal: Meal, val targets: NutritionTargets)

internal class FamilyStore(private val store: HealthStore) {
    // Additive and idempotent, including on restoring an older health.db backup.
    @Volatile private var schemaReady = false
    private val schemaLock = Any()
    private fun db(): SQLiteDatabase = store.writableDatabase.also { database ->
        if (schemaReady) return@also
        synchronized(schemaLock) {
            if (schemaReady) return@synchronized
            with(database) {
                execSQL("""CREATE TABLE IF NOT EXISTS family_objects (
            group_id TEXT NOT NULL, kind TEXT NOT NULL, local_id INTEGER NOT NULL, global_id TEXT NOT NULL,
            PRIMARY KEY(group_id, kind, local_id), UNIQUE(group_id, global_id))""")
                execSQL("""CREATE TABLE IF NOT EXISTS family_receipts (
            group_id TEXT NOT NULL, peer TEXT NOT NULL, operation TEXT NOT NULL, digest BLOB NOT NULL, accepted INTEGER NOT NULL,
            PRIMARY KEY(group_id, peer, operation))""")
                execSQL("""CREATE TABLE IF NOT EXISTS family_pending (
            group_id TEXT NOT NULL, peer TEXT NOT NULL, request BLOB NOT NULL,
            diary_batch BLOB, day TEXT, meal TEXT, kcal REAL, protein REAL, fat REAL, carbs REAL, water INTEGER,
            PRIMARY KEY(group_id, peer))""")
                execSQL("""CREATE TABLE IF NOT EXISTS family_rejected_dish (
            group_id TEXT NOT NULL, peer TEXT NOT NULL, request BLOB NOT NULL,
            PRIMARY KEY(group_id, peer))""")
            }
            database.ensureFamilyLedger()
            database.ensureFamilyOperations()
            database.ensureFamilyProducts()
            schemaReady = true
        }
    }

    private fun SQLiteDatabase.objects(group: UUID, kind: String): Map<Long, UUID> =
        rawQuery("SELECT local_id, global_id FROM family_objects WHERE group_id=? AND kind=? ORDER BY local_id",
            arrayOf(group.toString(), kind)).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), UUID.fromString(c.getString(1))) }
        }

    fun selection(group: UUID): FamilySelection {
        val db = db()
        return FamilySelection(db.objects(group, "recipe").keys, db.objects(group, "batch").keys, db.objects(group, "product").keys)
    }

    fun setShared(group: UUID, kind: String, localId: Long, shared: Boolean) {
        require(kind in setOf("recipe", "batch", "product"))
        val db = db()
        db.beginTransaction()
        try {
            if (shared) {
                val existing = db.objects(group, kind)
                if (kind == "product") require(existing.size + db.publishedProducts(group).size < FamilyWire.MAX_OBJECTS || localId in existing)
                if (localId !in existing) {
                    require(existing.size < FamilyWire.MAX_OBJECTS)
                    when (kind) {
                        "product" -> require(store.nutritionFoods().any { it.id == localId && it.customForFamily() })
                        "recipe" -> require(store.nutritionRecipeTemplates().any { it.id == localId && it.slots.size <= FamilyWire.MAX_INGREDIENTS })
                        "batch" -> {
                            require(store.nutritionBatches().any { it.id == localId })
                            require(store.nutritionBatchIngredients(localId).size <= FamilyWire.MAX_INGREDIENTS)
                        }
                    }
                    db.addObject(group, kind, localId)
                }
            } else db.delete("family_objects", "group_id=? AND kind=? AND local_id=?",
                arrayOf(group.toString(), kind, localId.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        store.notifyChanged()
    }

    private fun SQLiteDatabase.addObject(group: UUID, kind: String, localId: Long, globalId: UUID = UUID.randomUUID()) {
        insertOrThrow("family_objects", null, ContentValues().apply {
            put("group_id", group.toString()); put("kind", kind); put("local_id", localId); put("global_id", globalId.toString())
        })
    }

    /** A local recipe is sent as one stable shared identity, not a duplicate every tap. */
    fun guestRecipeId(group: UUID, localId: Long, kind: String = "guestrecipe"): UUID {
        require(localId > 0)
        val db = db()
        db.beginTransaction()
        try {
            val result = db.objects(group, kind)[localId] ?: UUID.randomUUID().also { db.addObject(group, kind, localId, it) }
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    fun snapshot(group: UUID): FamilySnapshot {
        val db = db()
        db.beginTransactionNonExclusive()
        try {
            val recipes = db.objects(group, "recipe")
            val batches = db.objects(group, "batch")
            val result = FamilySnapshot(
                store.nutritionRecipeTemplates().mapNotNull { recipe ->
                    // Keep the ID and provenance of private records local. Never emit diary rows.
                    recipes[recipe.id]?.let { FamilyRecipe(it, recipe.copy(id = 0)) }
                },
                store.nutritionBatches().mapNotNull { b ->
                    batches[b.id]?.let { id ->
                        FamilyBatch(id, b.name, b.cookedUnits, b.remainingUnits, b.facts,
                            store.nutritionBatchIngredients(b.id).map { FamilyIngredient(it.plannedName, it.productName, it.grams) })
                    }
                },
                products = products(group),
            )
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    fun remotePublishedProducts(group: UUID): List<FamilyProduct> = db().publishedProducts(group)

    fun products(group: UUID): List<FamilyProduct> {
        val db = db()
        val local = db.objects(group, "product")
        return store.nutritionFoods().mapNotNull { food ->
            local[food.id]?.let { FamilyProduct(it, food.familyContent()) }
        } + db.publishedProducts(group)
    }

    /** Owner only: compare expected content before edit or tombstone. */
    fun editPublishedProduct(group: UUID, expected: FamilyProduct, updated: FamilyProduct?): Boolean {
        require(updated == null || updated.id == expected.id)
        val db = db()
        db.beginTransaction()
        try {
            val current = db.publishedProducts(group).firstOrNull { it.id == expected.id } ?: return false
            if (current != expected) return false
            val values = ContentValues().apply {
                if (updated == null) put("removed", 1) else put("content", FamilyWire.encodeProduct(updated))
            }
            check(db.update("family_published_products", values, "group_id=? AND global_id=? AND removed=0",
                arrayOf(group.toString(), expected.id.toString())) == 1)
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction(); store.notifyChanged() }
    }

    fun productCacheSupported(invite: FamilyInvite): Boolean = db().productCacheSupported(invite)

    data class RevisionView(val snapshot: FamilySnapshot, val revision: FamilyRevision)

    fun revisionView(group: UUID, known: Long): RevisionView {
        val db = db()
        db.beginTransactionNonExclusive()
        try {
            val revision = db.familyRevision(group, known)
            val result = RevisionView(if (revision.unchanged) FamilySnapshot() else snapshot(group), revision)
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    fun cached(invite: FamilyInvite): FamilyCached? =
        db().rawQuery("SELECT revision,snapshot,last_sync FROM family_guest_cache WHERE group_id=? AND peer=?",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { c ->
            if (!c.moveToFirst()) null else FamilyCached(FamilyWire.response(c.getBlob(1)).snapshot.copy(products = db().cachedProducts(invite)), c.getLong(0), c.getLong(2))
        }

    /** Persist the revision and sanitized event log with the reconciled snapshot in one transaction. */
    fun acceptSync(invite: FamilyInvite, response: FamilyResponse, revision: FamilyRevision?, products: Boolean = false,
        notes: Boolean = false): FamilyCached? {
        val db = db()
        db.beginTransaction()
        try {
            val previous = cached(invite)
            if (!products && productCacheSupported(invite)) return null // no downgrade may erase products
            val previousForVersion = if (products && !productCacheSupported(invite)) previous?.copy(revision = -1) else previous
            val accepted = reconcileRecipeNotes(previousForVersion, response, revision, notes) ?: return null
            val result = accepted.copy(lastSync = System.currentTimeMillis())
            if (previous != null && previous.revision == result.revision && previous.snapshot == result.snapshot) {
                db.update("family_guest_cache", ContentValues().apply { put("last_sync", result.lastSync) },
                    "group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString()))
            } else {
                db.insertWithOnConflict("family_guest_cache", null, ContentValues().apply {
                    put("group_id", invite.group.toString()); put("peer", invite.peer.toString()); put("revision", result.revision)
                    put("snapshot", FamilyWire.encode(FamilyResponse(FamilyReceipt.NONE, result.snapshot), notes = true)); put("last_sync", result.lastSync)
                }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
            }
            if (products && revision?.unchanged != true) db.replaceCachedProducts(invite, result.snapshot.products)
            revision?.events?.forEach { e ->
                db.insertWithOnConflict("family_guest_events", null, ContentValues().apply {
                    put("group_id", invite.group.toString()); put("peer", invite.peer.toString()); put("revision", e.revision)
                    put("global_id", e.objectId.toString()); put("kind", e.kind.name); put("stock_before", e.before); put("stock_after", e.after)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.delete("family_guest_events", "group_id=? AND peer=? AND revision<=?",
                arrayOf(invite.group.toString(), invite.peer.toString(), (result.revision - 2000).toString()))
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    /** Owner accepts exactly one copy of each operation; the receipt and actual stock update
     * occur in the same writer transaction, even if the response or socket is lost. */
    fun apply(group: UUID, peer: UUID, request: FamilyRequest): FamilyReceipt {
        if (request == FamilyRequest.Snapshot) return FamilyReceipt.NONE
        val operation = request.operationId()
        val digest = MessageDigest.getInstance("SHA-256").digest(FamilyWire.encode(request))
        val db = db()
        val key = arrayOf(group.toString(), peer.toString(), operation.toString())
        db.beginTransaction()
        try {
            val previous = db.rawQuery("SELECT digest, accepted FROM family_receipts WHERE group_id=? AND peer=? AND operation=?", key).use { c ->
                if (!c.moveToFirst()) null else {
                    if (!MessageDigest.isEqual(c.getBlob(0), digest)) FamilyReceipt.REJECTED
                    else if (c.getInt(1) != 0) FamilyReceipt.ACCEPTED else FamilyReceipt.REJECTED
                }
            }
            if (previous != null) {
                db.setTransactionSuccessful()
                return previous
            }
            val accepted = when (request) {
                is FamilyRequest.Consume -> {
                    val local = db.objects(group, "batch").entries.firstOrNull { it.value == request.batch }?.key
                    if (local == null || request.units > db.preparedDish(local).remainingUnits) false else {
                        db.changeBatchStock(local, 0, request.units)
                        val entry = db.insertOrThrow("nutrition_batch_family", null, ContentValues().apply {
                            put("batch_id", local); put("units", request.units); put("created_at", System.currentTimeMillis())
                        })
                        db.insertOrThrow("family_owner_deductions", null, ContentValues().apply {
                            put("group_id", group.toString()); put("peer", peer.toString()); put("operation", operation.toString())
                            put("batch_global", request.batch.toString()); put("local_batch", local); put("family_entry", entry); put("units", request.units)
                        })
                        true
                    }
                }
                is FamilyRequest.Return -> {
                    data class Deduction(val batch: UUID, val local: Long, val entry: Long, val remaining: Long)
                    val deduction = db.rawQuery("""SELECT batch_global,local_batch,family_entry,units-returned
                        FROM family_owner_deductions WHERE group_id=? AND peer=? AND operation=?""",
                        arrayOf(group.toString(), peer.toString(), request.original.toString())).use { c ->
                        if (!c.moveToFirst()) null else Deduction(UUID.fromString(c.getString(0)), c.getLong(1), c.getLong(2), c.getLong(3))
                    }
                    if (deduction == null || request.units > deduction.remaining ||
                        db.objects(group, "batch")[deduction.local] != deduction.batch ||
                        db.preparedDish(deduction.local).let { request.units > it.cookedUnits - it.remainingUnits }) false
                    else {
                        // Only the same peer's precise accepted deduction can be returned. No arbitrary gains.
                        val left = deduction.remaining - request.units
                        db.changeBatchStock(deduction.local, request.units, 0)
                        if (left == 0L) check(db.delete("nutrition_batch_family", "id=?", arrayOf(deduction.entry.toString())) == 1)
                        else check(db.update("nutrition_batch_family", ContentValues().apply { put("units", left) },
                            "id=?", arrayOf(deduction.entry.toString())) == 1)
                        db.execSQL("""UPDATE family_owner_deductions SET returned=returned+?
                            WHERE group_id=? AND peer=? AND operation=?""",
                            arrayOf<Any?>(request.units, group.toString(), peer.toString(), request.original.toString()))
                        true
                    }
                }
                is FamilyRequest.PublishProduct -> {
                    val product = request.product
                    val keyProduct = arrayOf(group.toString(), product.id.toString())
                    val previousProduct = db.rawQuery("SELECT content,removed FROM family_published_products WHERE group_id=? AND global_id=?", keyProduct).use { c ->
                        if (!c.moveToFirst()) null else FamilyWire.decodeProduct(c.getBlob(0)) to (c.getInt(1) != 0)
                    }
                    if (previousProduct != null) !previousProduct.second && previousProduct.first == product
                    else if (products(group).size >= FamilyWire.MAX_OBJECTS ||
                        db.rawQuery("SELECT 1 FROM family_objects WHERE group_id=? AND global_id=?", keyProduct).use { it.moveToFirst() }) false
                    else {
                        db.insertOrThrow("family_published_products", null, ContentValues().apply {
                            put("group_id", group.toString()); put("global_id", product.id.toString())
                            put("content", FamilyWire.encodeProduct(product))
                        })
                        true
                    }
                }
                is FamilyRequest.PublishRecipe -> {
                    val sharedRecipes = db.objects(group, "recipe")
                    // Re-sending a local template never duplicates it or overwrites an owner edit.
                    if (request.recipeId in sharedRecipes.values) {
                        val localId = sharedRecipes.entries.single { it.value == request.recipeId }.key
                        val existing = store.nutritionRecipeTemplates().firstOrNull { it.id == localId }
                        fun canonical(recipe: club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate) = recipe.copy(id = 0,
                            slots = recipe.slots.map { slot -> slot.copy(estimate = slot.estimate?.copy(source = null, sourceId = null)) })
                        existing != null && canonical(existing) == canonical(request.recipe)
                    } else if (sharedRecipes.size >= FamilyWire.MAX_OBJECTS ||
                        db.rawQuery("""SELECT 1 FROM family_recipe_tombstones WHERE group_id=? AND global_id=?
                            UNION ALL SELECT 1 FROM family_objects WHERE group_id=? AND global_id=?
                            UNION ALL SELECT 1 FROM family_published_products WHERE group_id=? AND global_id=? LIMIT 1""",
                            arrayOf(group.toString(), request.recipeId.toString(), group.toString(), request.recipeId.toString(), group.toString(), request.recipeId.toString())).use { it.moveToFirst() }) false
                    else {
                        val recipe = store.saveRecipeTemplate(request.recipe.copy(id = 0))
                        db.addObject(group, "recipe", recipe.id, request.recipeId)
                        true
                    }
                }
                is FamilyRequest.PublishDish -> {
                    val draft = (NutritionShareCodec.decode(request.encoded) as NutritionSharePayload.Dish).draft
                    val sharedBatches = db.objects(group, "batch")
                    if (!draft.facts.per100.hasPlausibleNutritionMass() || sharedBatches.size >= FamilyWire.MAX_OBJECTS || request.operation in sharedBatches.values ||
                        request.operation in db.objects(group, "recipe").values) false
                    else {
                        val sharedRecipes = db.objects(group, "recipe")
                        val existing = store.nutritionRecipeTemplates().filter {
                            it.id in sharedRecipes && it.matchesSharedDish(draft)
                        }.singleOrNull()
                        // Do not accidentally publish an existing PRIVATE template just because the plan matches.
                        val batch = store.importSharedDish(draft, draft.cookedGrams, existing?.id, reuseMatchingRecipe = false)
                        db.addObject(group, "batch", batch.id, request.operation)
                        if (existing == null && sharedRecipes.size < FamilyWire.MAX_OBJECTS) db.addObject(group, "recipe", batch.recipeId)
                        true
                    }
                }
                FamilyRequest.Snapshot -> false
            }
            db.insertOrThrow("family_receipts", null, ContentValues().apply {
                put("group_id", key[0]); put("peer", key[1]); put("operation", key[2]); put("digest", digest)
                put("accepted", if (accepted) 1 else 0)
            })
            db.setTransactionSuccessful()
            return if (accepted) FamilyReceipt.ACCEPTED else FamilyReceipt.REJECTED
        } finally { db.endTransaction(); store.notifyChanged() }
    }

    /** Keep actual private meals immediately, even offline. The stock operation is separate and durable.
     * If owner refuses it, the diary remains factual; a new explicit correction never duplicates it. */
    fun queue(invite: FamilyInvite, request: FamilyRequest, diary: FamilyDiaryDraft? = null) {
        require(request != FamilyRequest.Snapshot)
        if (diary != null) require(request is FamilyRequest.Consume && request.batch == diary.batch.id)
        val db = db()
        db.beginTransaction()
        try {
            require(pendingCount(invite) < 200)
            val queued = FamilyQueued(request, diary, diary != null, (request as? FamilyRequest.Consume)?.units?.takeIf { diary != null })
            db.insertOrThrow("family_ops", null, queued.values(invite))
            if (diary != null) writeDiary(queued)
            db.setTransactionSuccessful()
        } finally { db.endTransaction(); store.notifyChanged() }
    }

    private fun writeDiary(op: FamilyQueued) {
        val diary = requireNotNull(op.diary)
        val request = op.request as FamilyRequest.Consume
        val units = op.diaryUnits ?: request.units
        store.logNutritionFood(FoodEntry(0, diary.day, diary.meal, null, diary.batch.name, diary.batch.facts, BatchMass.grams(units),
            catalogSource = "family_local", catalogSourceId = request.operation.toString()), diary.targets)
    }

    fun pending(invite: FamilyInvite, includeProducts: Boolean = true, includeNotes: Boolean = true, includeDishNames: Boolean = true): FamilyQueued? =
        db().rawQuery("SELECT * FROM family_ops WHERE group_id=? AND peer=? AND state='PENDING'" +
            (if (includeProducts) "" else " AND substr(request,1,1)!=X'05'") +
            (if (includeNotes) "" else " AND substr(request,1,1)!=X'06'") +
            (if (includeDishNames) "" else " AND substr(request,1,1)!=X'07'") + " ORDER BY seq LIMIT 1",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { c -> if (c.moveToFirst()) c.queuedFamilyOp() else null }

    fun hasPendingNamedDish(invite: FamilyInvite): Boolean =
        db().rawQuery("SELECT 1 FROM family_ops WHERE group_id=? AND peer=? AND state='PENDING' AND substr(request,1,1)=X'07' LIMIT 1",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { it.moveToFirst() }

    fun pendingCount(invite: FamilyInvite): Int =
        db().rawQuery("SELECT COUNT(*) FROM family_ops WHERE group_id=? AND peer=? AND state='PENDING'",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { c -> check(c.moveToFirst()); c.getInt(0) }

    fun pendingOperations(invite: FamilyInvite): Set<UUID> =
        db().rawQuery("SELECT operation FROM family_ops WHERE group_id=? AND peer=? AND state='PENDING'",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { c -> buildSet { while (c.moveToNext()) add(UUID.fromString(c.getString(0))) } }

    fun conflicts(invite: FamilyInvite): List<FamilyStockConflict> =
        db().rawQuery("SELECT * FROM family_ops WHERE group_id=? AND peer=? AND state='CONFLICT' ORDER BY seq",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val op = c.queuedFamilyOp()
                    val r = op.request
                    val requested = when (r) {
                        is FamilyRequest.Consume -> r.units
                        is FamilyRequest.Return -> r.units
                        else -> continue
                    }
                    val available = c.getColumnIndexOrThrow("available")
                    add(FamilyStockConflict(r.operationId(), (r as? FamilyRequest.Consume)?.batch, requested,
                        if (c.isNull(available)) null else c.getLong(available), op.diaryUnits,
                        r is FamilyRequest.Return, c.getInt(c.getColumnIndexOrThrow("notified")) != 0))
                }
            }
        }

    fun productConflicts(invite: FamilyInvite): List<FamilyProduct> =
        db().rawQuery("SELECT request FROM family_ops WHERE group_id=? AND peer=? AND state='REJECTED' ORDER BY seq DESC LIMIT 40",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { c ->
            buildList { while (c.moveToNext()) (FamilyWire.request(c.getBlob(0)) as? FamilyRequest.PublishProduct)?.let { add(it.product) } }
        }.distinctBy { it.id }

    fun markNotified(invite: FamilyInvite, op: UUID) {
        db().update("family_ops", ContentValues().apply { put("notified", 1) },
            "group_id=? AND peer=? AND operation=? AND state='CONFLICT'", arrayOf(invite.group.toString(), invite.peer.toString(), op.toString()))
    }

    fun deductions(invite: FamilyInvite): List<FamilyDeduction> =
        db().rawQuery("SELECT * FROM family_ops WHERE group_id=? AND peer=? AND state='ACCEPTED' ORDER BY seq DESC LIMIT 200",
            arrayOf(invite.group.toString(), invite.peer.toString())).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val op = c.queuedFamilyOp()
                    val consume = op.request as? FamilyRequest.Consume ?: continue
                    add(FamilyDeduction(consume.operation, consume.batch, consume.units, c.getLong(c.getColumnIndexOrThrow("returned")), op.diary?.batch?.name))
                }
            }
        }.filter { it.returned < it.units }

    /** Replace a confirmed-rejected stock command with a NEW explicit request.
     * Preserve its already recorded actual diary; partial shared deduction is a user choice. */
    fun resolveConflict(invite: FamilyInvite, operation: UUID, units: Long?): Boolean {
        val db = db()
        val key = arrayOf(invite.group.toString(), invite.peer.toString(), operation.toString())
        db.beginTransaction()
        try {
            val existing = db.rawQuery("SELECT * FROM family_ops WHERE group_id=? AND peer=? AND operation=? AND state='CONFLICT'", key).use { c ->
                if (c.moveToFirst()) c.queuedFamilyOp() else null
            } ?: return false
            if (units != null) {
                require(pendingCount(invite) < 200)
                val retry = when (val r = existing.request) {
                    is FamilyRequest.Consume -> {
                        require(units in 1..r.units)
                        r.copy(operation = UUID.randomUUID(), units = units)
                    }
                    is FamilyRequest.Return -> {
                        require(units in 1..r.units)
                        r.copy(operation = UUID.randomUUID(), units = units)
                    }
                    else -> return false
                }
                db.insertOrThrow("family_ops", null, existing.copy(request = retry).values(invite))
            }
            check(db.update("family_ops", ContentValues().apply { put("state", "RESOLVED") },
                "group_id=? AND peer=? AND operation=? AND state='CONFLICT'", key) == 1)
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction(); store.notifyChanged() }
    }

    fun rejectedDish(invite: FamilyInvite): FamilyRequest.PublishDish? =
        db().rawQuery("SELECT request FROM family_rejected_dish WHERE group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString())).use { c ->
            if (c.moveToFirst()) FamilyWire.request(c.getBlob(0)) as FamilyRequest.PublishDish else null
        }

    fun saveRejectedDishLocally(invite: FamilyInvite): Boolean {
        val db = db()
        db.beginTransaction()
        try {
            val request = rejectedDish(invite) ?: return false
            val draft = (NutritionShareCodec.decode(request.encoded) as NutritionSharePayload.Dish).draft
            store.importSharedDish(draft, draft.cookedGrams)
            check(db.delete("family_rejected_dish", "group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString())) == 1)
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction(); store.notifyChanged() }
    }

    /** Retry a rejected (known not applied) dish as a new operation, with its exact original snapshot. */
    fun retryRejectedDish(invite: FamilyInvite): Boolean {
        val db = db()
        db.beginTransaction()
        try {
            val request = rejectedDish(invite) ?: return false
            queue(invite, request.copy(operation = UUID.randomUUID()))
            check(db.delete("family_rejected_dish", "group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString())) == 1)
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    /** Explicit recovery only: the owner may already have accepted this request. */
    fun abandonPending(invite: FamilyInvite) {
        db().update("family_ops", ContentValues().apply { put("state", "ABANDONED") },
            "group_id=? AND peer=? AND state='PENDING'", arrayOf(invite.group.toString(), invite.peer.toString()))
    }

    /** Each signed receipt names the specific operation we just sent; a later queued operation cannot
     * consume the previous ack. Legacy queued diaries are recorded once, even on rejection. */
    fun finish(invite: FamilyInvite, operation: UUID, receipt: FamilyReceipt, available: Long?) {
        require(receipt != FamilyReceipt.NONE)
        val db = db()
        val key = arrayOf(invite.group.toString(), invite.peer.toString(), operation.toString())
        db.beginTransaction()
        try {
            val pending = db.rawQuery("SELECT * FROM family_ops WHERE group_id=? AND peer=? AND operation=? AND state='PENDING'", key).use { c ->
                if (c.moveToFirst()) c.queuedFamilyOp() else null
            }
            if (pending != null) {
                val r = pending.request
                if (pending.diary != null && !pending.diaryRecorded) writeDiary(pending)
                if (receipt == FamilyReceipt.REJECTED && r is FamilyRequest.PublishDish) {
                    db.insertOrThrow("family_rejected_dish", null, ContentValues().apply {
                        put("group_id", invite.group.toString()); put("peer", invite.peer.toString()); put("request", FamilyWire.encode(r))
                    })
                }
                if (receipt == FamilyReceipt.ACCEPTED && r is FamilyRequest.Return) {
                    db.execSQL("""UPDATE family_ops SET returned=returned+? WHERE group_id=? AND peer=? AND operation=?
                        AND state='ACCEPTED'""", arrayOf<Any?>(r.units, invite.group.toString(), invite.peer.toString(), r.original.toString()))
                }
                val state = when {
                    receipt == FamilyReceipt.ACCEPTED -> "ACCEPTED"
                    r is FamilyRequest.Consume || r is FamilyRequest.Return -> "CONFLICT"
                    else -> "REJECTED"
                }
                check(db.update("family_ops", ContentValues().apply {
                    put("state", state); put("available", available)
                    if (pending.diary != null) put("diary_recorded", 1)
                }, "group_id=? AND peer=? AND operation=? AND state='PENDING'", key) == 1)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction(); store.notifyChanged() }
    }

    /** Correct the owner-recorded original cooked yield, retaining already-spent grams and diary snapshots.
     * Future nutrition density is recalculated from actual original ingredients; impossible corrections fail. */
    fun correctYield(group: UUID, localId: Long, newGrams: Double): Boolean {
        val units = BatchMass.units(newGrams)
        val db = db()
        db.beginTransaction()
        try {
            if (localId !in db.objects(group, "batch")) return false
            val batch = db.preparedDish(localId)
            val spent = batch.cookedUnits - batch.remainingUnits
            require(units >= spent)
            val ingredients = store.nutritionBatchIngredients(localId)
            require(ingredients.isNotEmpty())
            val total = ingredients.fold(club.touchtech.openmemeband.protocol.nutrition.Nutrients.ZERO) { acc, item -> acc + item.nutrients }
            val facts = club.touchtech.openmemeband.protocol.nutrition.FoodFacts(total * (100.0 / newGrams)).per100
            check(db.update("nutrition_batches", ContentValues().apply {
                put("cooked_units", units); put("remaining_units", units - spent)
                put("kcal", facts.kcal); put("protein", facts.protein); put("fat", facts.fat); put("carbs", facts.carbs)
                putNutritionExtras(facts)
            }, "id=?", arrayOf(localId.toString())) == 1)
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction(); store.notifyChanged() }
    }
}
