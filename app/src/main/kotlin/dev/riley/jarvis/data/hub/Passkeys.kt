package dev.riley.jarvis.data.hub

/** What came back from the phone's passkey prompt. */
sealed interface PasskeyResult {
    /** The JSON the hub wants, as Credential Manager returned it. */
    data class Ok(val json: String) : PasskeyResult
    /** Riley closed the prompt. Not an error; the PIN is still there. */
    data object Cancelled : PasskeyResult
    data class Failed(val message: String) : PasskeyResult
}

/** The phone's passkeys, behind an interface so sign-in can be tested without a phone. */
interface Passkeys {
    /** Signs in: [requestJson] is the hub's `auth.passkey.options`. */
    suspend fun get(requestJson: String): PasskeyResult
    /** Adds one: [requestJson] is the hub's `passkey.add.options`. */
    suspend fun create(requestJson: String): PasskeyResult
}
