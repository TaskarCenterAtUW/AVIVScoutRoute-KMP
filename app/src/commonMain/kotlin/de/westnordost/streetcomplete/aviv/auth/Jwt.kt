package de.westnordost.streetcomplete.aviv.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64

/** The "email" claim of a JWT, or null. Only reads the payload, doesn't verify the signature
 *  (we got the token from the server ourselves). Replaces the old app's auth0 JWT library. */
fun jwtEmail(token: String): String? = jwtPayload(token)?.get("email")?.jsonPrimitive?.contentOrNull

internal fun jwtPayload(token: String): JsonObject? = try {
    val payload = token.split('.').getOrNull(1) ?: throw IllegalArgumentException()
    val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(payload)
    Json.parseToJsonElement(bytes.decodeToString()).jsonObject
} catch (e: Exception) {
    null
}
