package club.touchtech.openmemeband.family

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.changeBatchStock
import club.touchtech.openmemeband.health.importSharedDish
import club.touchtech.openmemeband.health.logNutritionFood
import club.touchtech.openmemeband.health.nutritionBatchIngredients
import club.touchtech.openmemeband.health.nutritionBatches
import club.touchtech.openmemeband.health.nutritionRecipeTemplates
import club.touchtech.openmemeband.health.preparedDish
import club.touchtech.openmemeband.health.saveRecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.ui.nutrition.NutritionShareCodec
import club.touchtech.openmemeband.ui.nutrition.NutritionSharePayload
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

internal data class FamilySelection(val recipes: Set<Long> = emptySet(), val batches: Set<Long> = emptySet())
internal data class FamilyDiaryDraft(val batch: FamilyBatch, val day: LocalDate, val meal: Meal, val targets: NutritionTargets)
internal data class FamilyPending(val request: FamilyRequest, val diary: FamilyDiaryDraft?)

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
        return FamilySelection(db.objects(group, "recipe").keys, db.objects(group, "batch").keys)
    }

    fun setShared(group: UUID, kind: String, localId: Long, shared: Boolean) {
        require(kind == "recipe" || kind == "batch")
        val db = db()
        db.beginTransaction()
        try {
            if (shared) {
                val existing = db.objects(group, kind)
                if (localId !in existing) {
                    require(existing.size < FamilyWire.MAX_OBJECTS)
                    when (kind) {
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
    fun guestRecipeId(group: UUID, localId: Long): UUID {
        require(localId > 0)
        val db = db()
        db.beginTransaction()
        try {
            val result = db.objects(group, "guestrecipe")[localId] ?: UUID.randomUUID().also { db.addObject(group, "guestrecipe", localId, it) }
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
            )
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    /** Owner accepts exactly one copy of each operation; the receipt and actual stock update
     * occur in the same writer transaction, even if the response or socket is lost. */
    fun apply(group: UUID, peer: UUID, request: FamilyRequest): FamilyReceipt {
        if (request == FamilyRequest.Snapshot) return FamilyReceipt.NONE
        val operation = when (request) {
            is FamilyRequest.Consume -> request.operation
            is FamilyRequest.PublishRecipe -> request.operation
            is FamilyRequest.PublishDish -> request.operation
            FamilyRequest.Snapshot -> error("Unreachable")
        }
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
                        db.insertOrThrow("nutrition_batch_family", null, ContentValues().apply {
                            put("batch_id", local); put("units", request.units); put("created_at", System.currentTimeMillis())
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
                    } else if (sharedRecipes.size >= FamilyWire.MAX_OBJECTS || request.recipeId in db.objects(group, "batch").values) false
                    else {
                        val recipe = store.saveRecipeTemplate(request.recipe.copy(id = 0))
                        db.addObject(group, "recipe", recipe.id, request.recipeId)
                        true
                    }
                }
                is FamilyRequest.PublishDish -> {
                    val sharedBatches = db.objects(group, "batch")
                    if (sharedBatches.size >= FamilyWire.MAX_OBJECTS || request.operation in sharedBatches.values ||
                        request.operation in db.objects(group, "recipe").values) false
                    else {
                        val draft = (NutritionShareCodec.decode(request.encoded) as NutritionSharePayload.Dish).draft
                        val slots = if (draft.plan.isNotEmpty()) draft.plan.map { RecipeSlot(it.name, it.plannedGrams) }
                        else draft.ingredients.map { RecipeSlot(it.plannedName, it.grams) }
                        val sharedRecipes = db.objects(group, "recipe")
                        val existing = store.nutritionRecipeTemplates().filter {
                            it.id in sharedRecipes &&
                                it.name == draft.name && it.slots.map { slot -> slot.copy(estimate = null) } == slots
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

    /** Guest persists the operation before sending any bytes. Personal meal/date/targets do not go on the wire. */
    fun queue(invite: FamilyInvite, request: FamilyRequest, diary: FamilyDiaryDraft? = null) {
        require(request != FamilyRequest.Snapshot)
        if (diary != null) require(request is FamilyRequest.Consume && request.batch == diary.batch.id)
        db().insertOrThrow("family_pending", null, ContentValues().apply {
            put("group_id", invite.group.toString()); put("peer", invite.peer.toString()); put("request", FamilyWire.encode(request))
            diary?.let {
                put("diary_batch", FamilyWire.encode(FamilyResponse(FamilyReceipt.NONE, FamilySnapshot(batches = listOf(it.batch)))))
                put("day", it.day.toString()); put("meal", it.meal.name)
                put("kcal", it.targets.kcal); put("protein", it.targets.protein); put("fat", it.targets.fat); put("carbs", it.targets.carbs); put("water", it.targets.waterMl)
            }
        })
    }

    fun pending(invite: FamilyInvite): FamilyPending? {
        return db().rawQuery("SELECT * FROM family_pending WHERE group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString())).use { c ->
            if (!c.moveToFirst()) null else {
                val idx = c.getColumnIndexOrThrow("diary_batch")
                fun n(col: String): Double? = c.getColumnIndexOrThrow(col).let { if (c.isNull(it)) null else c.getDouble(it) }
                val diary = if (c.isNull(idx)) null else FamilyDiaryDraft(
                    FamilyWire.response(c.getBlob(idx)).snapshot.batches.single(),
                    LocalDate.parse(c.getString(c.getColumnIndexOrThrow("day"))), Meal.valueOf(c.getString(c.getColumnIndexOrThrow("meal"))),
                    NutritionTargets(n("kcal"), n("protein"), n("fat"), n("carbs"), n("water")?.toInt()),
                )
                FamilyPending(FamilyWire.request(c.getBlob(c.getColumnIndexOrThrow("request"))), diary)
            }
        }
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
        db().delete("family_pending", "group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString()))
    }

    /** A confirmed deduction inserts the guest's private snapshot and removes the pending row atomically.
     * If killed between these actions, retrying the same receipt is safe. */
    fun finish(invite: FamilyInvite, receipt: FamilyReceipt) {
        require(receipt != FamilyReceipt.NONE)
        val db = db()
        db.beginTransaction()
        try {
            val pending = pending(invite)
            if (pending != null) {
                val diary = pending.diary
                if (receipt == FamilyReceipt.REJECTED && pending.request is FamilyRequest.PublishDish) {
                    db.insertOrThrow("family_rejected_dish", null, ContentValues().apply {
                        put("group_id", invite.group.toString()); put("peer", invite.peer.toString()); put("request", FamilyWire.encode(pending.request))
                    })
                }
                if (receipt == FamilyReceipt.ACCEPTED && diary != null) {
                    val request = pending.request as FamilyRequest.Consume
                    store.logNutritionFood(FoodEntry(0, diary.day, diary.meal, null, diary.batch.name, diary.batch.facts, BatchMass.grams(request.units),
                        catalogSource = "family_local", catalogSourceId = request.operation.toString()), diary.targets)
                }
                check(db.delete("family_pending", "group_id=? AND peer=?", arrayOf(invite.group.toString(), invite.peer.toString())) == 1)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction(); store.notifyChanged() }
    }
}
