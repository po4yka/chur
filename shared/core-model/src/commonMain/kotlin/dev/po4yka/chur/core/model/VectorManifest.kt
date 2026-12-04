package dev.po4yka.chur.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
public data class VectorManifest(
    @SerialName("manifest_version") val manifestVersion: Int,
    @SerialName("spec_commit") val specCommit: String,
    val generator: VectorGenerator,
    val vectors: List<VectorEntry>,
) {
    public companion object {
        private val json = Json { ignoreUnknownKeys = false }

        public fun parse(text: String): VectorManifest = json.decodeFromString(serializer(), text)
    }
}

@Serializable
public data class VectorGenerator(
    val name: String,
    val version: String,
    val commit: String,
    val toolchain: String,
)

@Serializable
public data class VectorEntry(
    @SerialName("vector_id") val vectorId: String,
    val spec: String,
    @SerialName("spec_section") val specSection: String,
    val purpose: String,
    val outcome: Outcome,
    val inputs: Map<String, JsonElement> = emptyMap(),
    val expected: Map<String, JsonElement> = emptyMap(),
    val decoded: Map<String, JsonElement> = emptyMap(),
    @SerialName("error_code") val errorCode: String? = null,
    val notes: String? = null,
    @SerialName("superseded_by") val supersededBy: String? = null,
) {
    public val formatWord: String
        get() = vectorId.substringBefore("-v")

    public fun fileReferences(): List<String> =
        (inputs.values + expected.values).mapNotNull { element ->
            ((element as? JsonObject)?.get("file") as? JsonPrimitive)?.takeIf { it.isString }?.content
        }

    public fun hexCandidates(): List<String> =
        (inputs.values + expected.values).mapNotNull { element ->
            (element as? JsonPrimitive)?.takeIf { it.isString }?.content
        }.filter { candidate ->
            candidate.isNotEmpty() && candidate.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }
}

@Serializable
public enum class Outcome {
    @SerialName("accept")
    ACCEPT,

    @SerialName("reject")
    REJECT,
}

public fun String.isCanonicalHex(): Boolean =
    length % 2 == 0 && all { it in '0'..'9' || it in 'a'..'f' }
