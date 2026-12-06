package com.heysada.rafiq.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/**
 * The JSON the SDK reads and writes. A field the server adds later is skipped; an optional field
 * left out and one sent as null are the same, and a null is never written.
 */
public val RafiqJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
}

/**
 * An enum the server may grow: a word this build doesn't know reads as [fallback] instead of
 * failing the whole answer.
 */
internal open class WordSerializer<E : Enum<E>>(
    name: String,
    private val words: Map<E, String>,
    private val fallback: E,
) : KSerializer<E> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): E {
        val word = decoder.decodeString()
        return words.entries.firstOrNull { it.value == word }?.key ?: fallback
    }

    override fun serialize(encoder: Encoder, value: E) = encoder.encodeString(words[value] ?: value.name.lowercase())
}
