package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.ui.nutrition.NutritionShareCodec
import club.touchtech.openmemeband.ui.nutrition.NutritionSharePayload
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal data class FamilyInvite(val group: UUID, val peer: UUID, val secret: String) {
    init { require(FamilyWire.decodeKey(secret).size == 32) }
    fun text(): String = "openmemeband-family:1:$group:$peer:$secret"
    override fun toString(): String = "FamilyInvite(group=$group, peer=$peer, secret=<redacted>)"
    companion object {
        fun parse(text: String): FamilyInvite {
            require(text.length <= 180)
            val parts = text.trim().split(':')
            require(parts.size == 5 && parts[0] == "openmemeband-family" && parts[1] == "1")
            return FamilyInvite(UUID.fromString(parts[2]), UUID.fromString(parts[3]), parts[4])
        }
    }
}

internal data class FamilyRecipe(val id: UUID, val recipe: RecipeTemplate)
internal data class FamilyIngredient(val planned: String, val product: String, val grams: Double)
internal data class FamilyBatch(
    val id: UUID, val name: String, val cooked: Long, val remaining: Long, val facts: FoodFacts,
    val ingredients: List<FamilyIngredient>,
) {
    init {
        nutritionName(name)
        BatchMass.adjust(cooked, remaining, 0, 0)
        require(ingredients.size <= FamilyWire.MAX_INGREDIENTS)
        ingredients.forEach { nutritionName(it.planned); nutritionName(it.product); BatchMass.units(it.grams) }
    }
}

internal data class FamilySnapshot(val recipes: List<FamilyRecipe> = emptyList(), val batches: List<FamilyBatch> = emptyList(), val products: List<FamilyProduct> = emptyList()) {
    init { require(products.size <= FamilyWire.MAX_OBJECTS && products.map { it.id }.distinct().size == products.size) }
}
internal sealed interface FamilyRequest {
    data object Snapshot : FamilyRequest
    data class Consume(val operation: UUID, val batch: UUID, val units: Long) : FamilyRequest {
        init { require(units in 1..BatchMass.MAX_UNITS) }
    }

    /** Return part of an exact previously accepted deduction; not an unrestricted increase. */
    data class Return(val operation: UUID, val original: UUID, val units: Long) : FamilyRequest {
        init { require(units in 1..BatchMass.MAX_UNITS) }
    }
    data class PublishProduct(val operation: UUID, val product: FamilyProduct) : FamilyRequest
    data class PublishRecipe(val operation: UUID, val recipeId: UUID, val recipe: RecipeTemplate) : FamilyRequest
    data class PublishDish(val operation: UUID, val encoded: String) : FamilyRequest {
        val requiresDishNames: Boolean
        init {
            val payload = NutritionShareCodec.decode(encoded) as? NutritionSharePayload.Dish ?: error("Not a cooked dish")
            require(payload.draft.ingredients.size <= FamilyWire.MAX_INGREDIENTS && payload.draft.plan.size <= FamilyWire.MAX_INGREDIENTS)
            requiresDishNames = payload.draft.name != payload.draft.recipeName
        }
    }
}
internal fun FamilyRequest.forNotesCapability(supported: Boolean): Pair<FamilyRequest, Boolean> =
    if (!supported && this is FamilyRequest.PublishRecipe && recipe.notes.isNotEmpty())
        FamilyRequest.Snapshot to true else this to false

internal fun FamilyRequest.forDishNamesCapability(supported: Boolean): Pair<FamilyRequest, Boolean> =
    if (!supported && this is FamilyRequest.PublishDish && requiresDishNames)
        FamilyRequest.Snapshot to true else this to false

internal fun FamilyRequest.operationId(): UUID = when (this) {
    FamilyRequest.Snapshot -> error("Snapshot has no operation ID")
    is FamilyRequest.Consume -> operation
    is FamilyRequest.Return -> operation
    is FamilyRequest.PublishRecipe -> operation
    is FamilyRequest.PublishProduct -> operation
    is FamilyRequest.PublishDish -> operation
}
internal enum class FamilyReceipt { NONE, ACCEPTED, REJECTED }
internal data class FamilyResponse(val receipt: FamilyReceipt, val snapshot: FamilySnapshot, val snapshotValid: Boolean = true)

/** One bounded authenticated message per connection. Frame/challenge are public, food data are not.
 * AEAD binds the fresh challenge, peer and direction; old requests cannot be replayed as a new session. */
internal object FamilyWire {
    private val PRODUCT_EVENTS = setOf(FamilyEventKind.SHARE_PRODUCT, FamilyEventKind.EDIT_PRODUCT, FamilyEventKind.UNSHARE_PRODUCT)
    const val MAX_FRAME = 4 * 1024 * 1024
    const val MAX_OBJECTS = 40
    const val MAX_INGREDIENTS = 50
    const val VERSION = 1
    private val random = SecureRandom()
    private val NOTES_MARKER = "OMB-NOTE".toByteArray(Charsets.US_ASCII)
    private val DISH_MARKER = "DISHNAME".toByteArray(Charsets.US_ASCII)
    fun notesChallenge(): ByteArray = randomBytes(32).also {
        NOTES_MARKER.copyInto(it)
        DISH_MARKER.copyInto(it, NOTES_MARKER.size)
    }
    fun supportsDishNames(challenge: ByteArray): Boolean = supportsNotes(challenge) &&
        challenge.copyOfRange(NOTES_MARKER.size, NOTES_MARKER.size + DISH_MARKER.size).contentEquals(DISH_MARKER)
    fun supportsNotes(challenge: ByteArray): Boolean =
        challenge.size == 32 && challenge.copyOfRange(0, NOTES_MARKER.size).contentEquals(NOTES_MARKER)
    fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
    fun key() = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(32))
    fun decodeKey(value: String): ByteArray = Base64.getUrlDecoder().decode(value).also { require(it.size == 32) }
    fun isLocal(address: java.net.InetAddress): Boolean = address is Inet4Address && address.isSiteLocalAddress

    private fun aad(peer: UUID, challenge: ByteArray, response: Boolean): ByteArray {
        require(challenge.size == 32)
        return output { writeInt(VERSION); uuid(peer); write(challenge); writeBoolean(response) }
    }

    fun seal(invite: FamilyInvite, challenge: ByteArray, response: Boolean, payload: ByteArray): ByteArray {
        require(payload.size <= MAX_FRAME - 28)
        val nonce = randomBytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(decodeKey(invite.secret), "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad(invite.peer, challenge, response))
        return nonce + cipher.doFinal(payload)
    }

    fun open(invite: FamilyInvite, challenge: ByteArray, response: Boolean, packet: ByteArray): ByteArray {
        require(packet.size in 28..MAX_FRAME)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(decodeKey(invite.secret), "AES"), GCMParameterSpec(128, packet.copyOfRange(0, 12)))
        cipher.updateAAD(aad(invite.peer, challenge, response))
        return cipher.doFinal(packet, 12, packet.size - 12)
    }

    fun writeFrame(out: DataOutputStream, bytes: ByteArray) {
        require(bytes.size in 1..MAX_FRAME)
        out.writeInt(bytes.size); out.write(bytes); out.flush()
    }

    fun readFrame(input: DataInputStream): ByteArray {
        val size = input.readInt()
        require(size in 1..MAX_FRAME)
        return ByteArray(size).also(input::readFully)
    }

    private fun output(write: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().let { buffer -> DataOutputStream(buffer).use(write); buffer.toByteArray() }

    private fun <T> input(bytes: ByteArray, read: DataInputStream.() -> T): T {
        require(bytes.size in 1..MAX_FRAME)
        return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            read(input).also { require(input.available() == 0) }
        }
    }

    fun encode(request: FamilyRequest): ByteArray = output {
        when (request) {
            FamilyRequest.Snapshot -> writeByte(0)
            is FamilyRequest.Consume -> { writeByte(1); uuid(request.operation); uuid(request.batch); writeLong(request.units) }
            is FamilyRequest.PublishRecipe -> {
                val notes = request.recipe.notes.isNotEmpty()
                writeByte(if (notes) 6 else 2); uuid(request.operation); uuid(request.recipeId); recipe(request.recipe, notes)
            }
            is FamilyRequest.PublishDish -> { writeByte(if (request.requiresDishNames) 7 else 3); uuid(request.operation); writeUTF(request.encoded) }
            is FamilyRequest.Return -> { writeByte(4); uuid(request.operation); uuid(request.original); writeLong(request.units) }
            is FamilyRequest.PublishProduct -> { writeByte(5); uuid(request.operation); product(request.product) }
        }
    }

    fun request(bytes: ByteArray): FamilyRequest = input(bytes) {
        when (readUnsignedByte()) {
            0 -> FamilyRequest.Snapshot
            1 -> FamilyRequest.Consume(uuid(), uuid(), readLong())
            2 -> FamilyRequest.PublishRecipe(uuid(), uuid(), recipe())
            6 -> FamilyRequest.PublishRecipe(uuid(), uuid(), recipe(notes = true))
            3, 7 -> FamilyRequest.PublishDish(uuid(), readUTF())
            4 -> FamilyRequest.Return(uuid(), uuid(), readLong())
            5 -> FamilyRequest.PublishProduct(uuid(), product())
            else -> error("Unknown operation")
        }
    }

    /** New clients ask for revision/logs inside an optional envelope. Version-one clients keep working;
     * old owners reject the extension before mutation, and the same original operation can be retried. */
    data class SyncRequest(val request: FamilyRequest, val knownRevision: Long?, val products: Boolean = false, val notes: Boolean = false)
    data class SyncResponse(val response: FamilyResponse, val revision: FamilyRevision?,
        val notesSupported: Boolean? = null, val deferredRecipe: Boolean = false, val dishNamesSupported: Boolean? = null)

    fun encodeSync(request: FamilyRequest, knownRevision: Long, products: Boolean = false, notes: Boolean = false): ByteArray = output {
        require(knownRevision >= -1)
        require(!notes || products)
        writeByte(if (notes) 125 else if (products) 126 else 127)
        writeLong(knownRevision)
        val raw = encode(request)
        writeInt(raw.size)
        write(raw)
    }

    fun syncRequest(bytes: ByteArray): SyncRequest {
        if (bytes.firstOrNull()?.toInt() !in listOf(125, 126, 127)) return SyncRequest(request(bytes), null)
        return input(bytes) {
            val format = readUnsignedByte()
            require(format in 125..127)
            val known = readLong().also { require(it >= -1) }
            val raw = ByteArray(readInt().also { require(it in 1..MAX_FRAME) }).also(::readFully)
            SyncRequest(request(raw), known, format != 127, format == 125)
        }
    }

    fun encodeSync(response: FamilyResponse, revision: FamilyRevision, products: Boolean = false, notes: Boolean = false): ByteArray = output {
        require(!notes || products)
        val raw = encode(response, notes)
        writeInt(raw.size)
        write(raw)
        writeLong(revision.revision)
        writeBoolean(revision.unchanged)
        count(revision.events.size, FamilyRevision.MAX_EVENTS)
        for (e in revision.events) {
            writeLong(e.revision)
            uuid(e.objectId)
            writeByte(if (!products && e.kind in PRODUCT_EVENTS) FamilyEventKind.EDIT_RECIPE.ordinal else e.kind.ordinal)
            writeLong(e.before ?: -1)
            writeLong(e.after ?: -1)
        }
        if (products) {
            count(response.snapshot.products.size, MAX_OBJECTS)
            response.snapshot.products.forEach { product(it) }
        }
    }.also { require(it.size <= MAX_FRAME - 28) }

    fun syncResponse(bytes: ByteArray, extended: Boolean, products: Boolean = false): SyncResponse {
        if (!extended) return SyncResponse(response(bytes), null)
        return input(bytes) {
            val raw = ByteArray(readInt().also { require(it in 1..MAX_FRAME) }).also(::readFully)
            val latest = readLong()
            val unchanged = readBoolean()
            fun mass(): Long? = readLong().also { require(it >= -1) }.takeIf { it >= 0 }
            val events = List(count(FamilyRevision.MAX_EVENTS)) {
                FamilyEvent(readLong(), uuid(), FamilyEventKind.entries[readUnsignedByte()], mass(), mass())
            }
            val response = response(raw)
            val sharedProducts = if (products) List(count(MAX_OBJECTS)) { product() } else emptyList()
            SyncResponse(response.copy(snapshot = response.snapshot.copy(products = sharedProducts)), FamilyRevision(latest, unchanged, events))
        }
    }

    fun encode(response: FamilyResponse, notes: Boolean = false): ByteArray = output {
        if (notes) writeByte(7)
        writeByte(response.receipt.ordinal)
        writeBoolean(response.snapshotValid)
        count(response.snapshot.recipes.size, MAX_OBJECTS)
        response.snapshot.recipes.forEach { uuid(it.id); recipe(it.recipe, notes) }
        count(response.snapshot.batches.size, MAX_OBJECTS)
        response.snapshot.batches.forEach { b ->
            uuid(b.id); name(b.name); writeLong(b.cooked); writeLong(b.remaining); facts(b.facts)
            count(b.ingredients.size, MAX_INGREDIENTS)
            b.ingredients.forEach { i -> name(i.planned); name(i.product); writeDouble(i.grams) }
        }
    }.also { require(it.size <= MAX_FRAME - 28) }

    fun response(bytes: ByteArray): FamilyResponse = input(bytes) {
        val first = readUnsignedByte()
        val notes = first == 7
        val receipt = FamilyReceipt.entries[if (notes) readUnsignedByte() else first]
        val valid = readBoolean()
        val recipes = List(count(MAX_OBJECTS)) { FamilyRecipe(uuid(), recipe(notes)) }
        val batches = List(count(MAX_OBJECTS)) {
            FamilyBatch(uuid(), name(), readLong(), readLong(), facts(), List(count(MAX_INGREDIENTS)) {
                FamilyIngredient(name(), name(), readDouble())
            })
        }
        FamilyResponse(receipt, FamilySnapshot(recipes, batches), valid)
    }

    // Local storage only. Network product() is intentionally still the legacy layout.
    fun encodeProduct(value: FamilyProduct): ByteArray = output {
        product(value)
        with(value.food.facts.per100) {
            if (hasExtras) listOf(fiber, sugars, salt, saturatedFat).forEach { writeBoolean(it != null); it?.let(::writeDouble) }
        }
    }
    fun decodeProduct(bytes: ByteArray): FamilyProduct = input(bytes) {
        val product = product()
        if (available() == 0) product else {
            fun optionalDouble() = if (readBoolean()) readDouble() else null
            product.copy(food = product.food.copy(facts = FoodFacts(product.food.facts.per100.copy(
                fiber = optionalDouble(), sugars = optionalDouble(), salt = optionalDouble(), saturatedFat = optionalDouble(),
            ))))
        }
    }

    private fun DataOutputStream.product(value: FamilyProduct) {
        uuid(value.id)
        name(value.food.name)
        facts(value.food.facts)
        writeUTF(value.food.barcode.orEmpty())
        writeUTF(value.food.brand.orEmpty())
    }

    private fun DataInputStream.product(): FamilyProduct {
        val id = uuid()
        val name = name()
        val facts = facts()
        val code = readUTF().ifBlank { null }
        val brand = readUTF().ifBlank { null }
        return FamilyProduct(id, FoodProduct(0, name, facts, code, brand = brand))
    }

    private fun DataOutputStream.uuid(id: UUID) { writeLong(id.mostSignificantBits); writeLong(id.leastSignificantBits) }
    private fun DataInputStream.uuid() = UUID(readLong(), readLong())
    private fun DataOutputStream.name(value: String) { writeUTF(nutritionName(value)) }
    private fun DataInputStream.name() = nutritionName(readUTF())
    private fun DataOutputStream.count(value: Int, limit: Int) { require(value in 0..limit); writeInt(value) }
    private fun DataInputStream.count(limit: Int) = readInt().also { require(it in 0..limit) }
    private fun DataOutputStream.facts(value: FoodFacts) = with(value.per100) {
        writeDouble(kcal); writeDouble(protein); writeDouble(fat); writeDouble(carbs)
    }
    private fun DataInputStream.facts() = FoodFacts(Nutrients(readDouble(), readDouble(), readDouble(), readDouble()))
    private fun DataOutputStream.recipe(value: RecipeTemplate, notes: Boolean = false) {
        name(value.name); count(value.slots.size, MAX_INGREDIENTS)
        value.slots.forEach {
            name(it.name); writeDouble(it.plannedGrams); writeBoolean(it.estimate != null)
            it.estimate?.let { estimate -> name(estimate.label); facts(estimate.facts) }
        }
        if (notes) writeUTF(value.notes)
    }

    private fun DataInputStream.recipe(notes: Boolean = false): RecipeTemplate {
        val label = name()
        val slots = List(count(MAX_INGREDIENTS)) {
            RecipeSlot(name(), readDouble(), if (readBoolean()) RecipeEstimate(name(), facts()) else null)
        }
        return RecipeTemplate(0, label, slots, if (notes) readUTF() else "")
    }
}
