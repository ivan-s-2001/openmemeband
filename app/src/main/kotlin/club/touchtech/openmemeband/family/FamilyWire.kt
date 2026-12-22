package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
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

internal data class FamilySnapshot(val recipes: List<FamilyRecipe> = emptyList(), val batches: List<FamilyBatch> = emptyList())
internal sealed interface FamilyRequest {
    data object Snapshot : FamilyRequest
    data class Consume(val operation: UUID, val batch: UUID, val units: Long) : FamilyRequest {
        init { require(units in 1..BatchMass.MAX_UNITS) }
    }
    data class PublishRecipe(val operation: UUID, val recipeId: UUID, val recipe: RecipeTemplate) : FamilyRequest
    data class PublishDish(val operation: UUID, val encoded: String) : FamilyRequest {
        init {
            val payload = NutritionShareCodec.decode(encoded) as? NutritionSharePayload.Dish ?: error("Not a cooked dish")
            require(payload.draft.ingredients.size <= FamilyWire.MAX_INGREDIENTS && payload.draft.plan.size <= FamilyWire.MAX_INGREDIENTS)
        }
    }
}
internal enum class FamilyReceipt { NONE, ACCEPTED, REJECTED }
internal data class FamilyResponse(val receipt: FamilyReceipt, val snapshot: FamilySnapshot, val snapshotValid: Boolean = true)

/** One bounded authenticated message per connection. Frame/challenge are public, food data are not.
 * AEAD binds the fresh challenge, peer and direction; old requests cannot be replayed as a new session. */
internal object FamilyWire {
    const val MAX_FRAME = 4 * 1024 * 1024
    const val MAX_OBJECTS = 40
    const val MAX_INGREDIENTS = 50
    const val VERSION = 1
    private val random = SecureRandom()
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
            is FamilyRequest.PublishRecipe -> { writeByte(2); uuid(request.operation); uuid(request.recipeId); recipe(request.recipe) }
            is FamilyRequest.PublishDish -> { writeByte(3); uuid(request.operation); writeUTF(request.encoded) }
        }
    }

    fun request(bytes: ByteArray): FamilyRequest = input(bytes) {
        when (readUnsignedByte()) {
            0 -> FamilyRequest.Snapshot
            1 -> FamilyRequest.Consume(uuid(), uuid(), readLong())
            2 -> FamilyRequest.PublishRecipe(uuid(), uuid(), recipe())
            3 -> FamilyRequest.PublishDish(uuid(), readUTF())
            else -> error("Unknown operation")
        }
    }

    fun encode(response: FamilyResponse): ByteArray = output {
        writeByte(response.receipt.ordinal)
        writeBoolean(response.snapshotValid)
        count(response.snapshot.recipes.size, MAX_OBJECTS)
        response.snapshot.recipes.forEach { uuid(it.id); recipe(it.recipe) }
        count(response.snapshot.batches.size, MAX_OBJECTS)
        response.snapshot.batches.forEach { b ->
            uuid(b.id); name(b.name); writeLong(b.cooked); writeLong(b.remaining); facts(b.facts)
            count(b.ingredients.size, MAX_INGREDIENTS)
            b.ingredients.forEach { i -> name(i.planned); name(i.product); writeDouble(i.grams) }
        }
    }.also { require(it.size <= MAX_FRAME - 28) }

    fun response(bytes: ByteArray): FamilyResponse = input(bytes) {
        val receipt = FamilyReceipt.entries[readUnsignedByte()]
        val valid = readBoolean()
        val recipes = List(count(MAX_OBJECTS)) { FamilyRecipe(uuid(), recipe()) }
        val batches = List(count(MAX_OBJECTS)) {
            FamilyBatch(uuid(), name(), readLong(), readLong(), facts(), List(count(MAX_INGREDIENTS)) {
                FamilyIngredient(name(), name(), readDouble())
            })
        }
        FamilyResponse(receipt, FamilySnapshot(recipes, batches), valid)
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
    private fun DataOutputStream.recipe(value: RecipeTemplate) {
        name(value.name); count(value.slots.size, MAX_INGREDIENTS)
        value.slots.forEach {
            name(it.name); writeDouble(it.plannedGrams); writeBoolean(it.estimate != null)
            it.estimate?.let { estimate -> name(estimate.label); facts(estimate.facts) }
        }
    }

    private fun DataInputStream.recipe() = RecipeTemplate(0, name(), List(count(MAX_INGREDIENTS)) {
        RecipeSlot(name(), readDouble(), if (readBoolean()) RecipeEstimate(name(), facts()) else null)
    })
}
