package fr.suivifinances.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Version du format de fichier gérée par cette application. */
const val DOCUMENT_VERSION = 1

object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) =
        encoder.encodeString(value.truncatedTo(ChronoUnit.MILLIS).toString())

    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

@Serializable
enum class OpType {
    @SerialName("expense") EXPENSE,
    @SerialName("income") INCOME,
}

@Serializable
data class Category(
    val id: String,
    val name: String,
    @Serializable(with = InstantSerializer::class) val updatedAt: Instant,
    val deleted: Boolean = false,
)

@Serializable
data class Operation(
    val id: String,
    val type: OpType,
    /** Montant en centimes, toujours positif ; le sens vient de [type]. */
    val amountCents: Long,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val label: String,
    val categoryId: String? = null,
    val note: String = "",
    @Serializable(with = InstantSerializer::class) val updatedAt: Instant,
    val deleted: Boolean = false,
)

@Serializable
data class Document(
    val version: Int = DOCUMENT_VERSION,
    val currency: String = "EUR",
    val categories: List<Category> = emptyList(),
    val operations: List<Operation> = emptyList(),
) {
    /** Forme canonique : listes triées par identifiant, pour comparer et écrire de façon stable. */
    fun normalized(): Document = copy(
        categories = categories.sortedBy { it.id },
        operations = operations.sortedBy { it.id },
    )
}
