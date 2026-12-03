package dev.riley.jarvis.data.hub

import android.app.Activity
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException

/**
 * Passkeys through Android's Credential Manager. The hub's options go in as they came; what
 * comes back goes to the hub as is. The phone checks the app's signing key against the hub's
 * assetlinks.json, so this only works in a build signed with Cassini's key.
 */
class CredentialPasskeys(private val activity: Activity) : Passkeys {
    private val manager = CredentialManager.create(activity)

    override suspend fun get(requestJson: String): PasskeyResult = try {
        val result = manager.getCredential(activity, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(requestJson))))
        val credential = result.credential
        if (credential is PublicKeyCredential) PasskeyResult.Ok(credential.authenticationResponseJson)
        else PasskeyResult.Failed("That wasn't a passkey. Use your PIN.")
    } catch (e: GetCredentialCancellationException) {
        PasskeyResult.Cancelled
    } catch (e: NoCredentialException) {
        PasskeyResult.Failed("No Cassini passkey on this phone. Use your PIN, then add one.")
    } catch (e: GetCredentialException) {
        PasskeyResult.Failed("The passkey didn't work: ${e.errorMessage ?: e.type}")
    }

    override suspend fun create(requestJson: String): PasskeyResult = try {
        val response = manager.createCredential(activity, CreatePublicKeyCredentialRequest(requestJson))
        if (response is CreatePublicKeyCredentialResponse) PasskeyResult.Ok(response.registrationResponseJson)
        else PasskeyResult.Failed("The phone didn't make a passkey.")
    } catch (e: CreateCredentialCancellationException) {
        PasskeyResult.Cancelled
    } catch (e: CreateCredentialException) {
        PasskeyResult.Failed("The phone couldn't make a passkey: ${e.errorMessage ?: e.type}")
    }
}
