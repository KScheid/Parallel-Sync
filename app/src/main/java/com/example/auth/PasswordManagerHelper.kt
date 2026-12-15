package com.example.auth

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.AutofillNode
import androidx.compose.ui.autofill.AutofillType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalAutofill
import androidx.compose.ui.platform.LocalAutofillTree
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.crypto.BridgeCrypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val TAG = "PasswordManagerHelper"

sealed interface PasswordSaveOutcome {
    data object Saved : PasswordSaveOutcome
    data object Cancelled : PasswordSaveOutcome
    data class Error(val message: String) : PasswordSaveOutcome
}

suspend fun saveEncryptionKeyToPasswordManager(
    context: Context,
    accountLabel: String,
    passphrase: String,
): PasswordSaveOutcome {
    if (passphrase.isBlank()) {
        return PasswordSaveOutcome.Error("Enter or generate a key first")
    }
    val activity = context.findActivity()
        ?: return PasswordSaveOutcome.Error("Unable to open password manager without an active window")

    return try {
        val manager = CredentialManager.create(activity)
        val request = CreatePasswordRequest(
            id = accountLabel.trim().ifEmpty { "Parallel Encryption Key" },
            password = passphrase,
        )
        manager.createCredential(activity, request)
        PasswordSaveOutcome.Saved
    } catch (e: CreateCredentialCancellationException) {
        Log.d(TAG, "User cancelled saving key to password manager: ${e.message}")
        PasswordSaveOutcome.Cancelled
    } catch (e: CancellationException) {
        throw e
    } catch (e: CreateCredentialException) {
        Log.w(TAG, "Failed saving key to password manager", e)
        PasswordSaveOutcome.Error(
            e.localizedMessage ?: "No password manager available to save the key"
        )
    } catch (e: Exception) {
        Log.w(TAG, "Unexpected error saving key to password manager", e)
        PasswordSaveOutcome.Error(e.localizedMessage ?: "Could not save key to password manager")
    }
}

sealed interface PasswordFillOutcome {
    data class Filled(val passphrase: String) : PasswordFillOutcome
    data object Cancelled : PasswordFillOutcome
    data class Error(val message: String) : PasswordFillOutcome
}

suspend fun fillEncryptionKeyFromPasswordManager(context: Context): PasswordFillOutcome {
    val activity = context.findActivity()
        ?: return PasswordFillOutcome.Error("Unable to open password manager without an active window")

    return try {
        val manager = CredentialManager.create(activity)
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetPasswordOption())
            .build()
        val response = manager.getCredential(activity, request)
        val credential = response.credential
        if (credential is PasswordCredential && credential.password.isNotBlank()) {
            PasswordFillOutcome.Filled(credential.password)
        } else {
            PasswordFillOutcome.Error("Selected credential did not contain a passphrase")
        }
    } catch (e: GetCredentialCancellationException) {
        Log.d(TAG, "User cancelled filling key from password manager: ${e.message}")
        PasswordFillOutcome.Cancelled
    } catch (e: NoCredentialException) {
        PasswordFillOutcome.Error("No saved Parallel encryption key found in your password manager")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Failed retrieving key from password manager", e)
        PasswordFillOutcome.Error(e.localizedMessage ?: "Could not read from password manager")
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun EncryptionKeyInputSection(
    passphrase: String,
    onPassphraseChange: (String) -> Unit,
    accountLabel: String,
    hasExistingCloudVault: Boolean,
    offerSaveOnSubmit: Boolean?,
    onOfferSaveOnSubmitChange: ((Boolean) -> Unit)?,
    fieldTestTag: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val autofill = LocalAutofill.current
    val autofillTree = LocalAutofillTree.current

    var showPassphrase by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }

    val autofillNode = remember {
        AutofillNode(
            autofillTypes = listOf(AutofillType.Password),
            onFill = { filled ->
                onPassphraseChange(filled.take(128))
                statusFeedback = "Autofilled from password manager"
            },
        )
    }

    DisposableEffect(autofillTree, autofillNode) {
        autofillTree += autofillNode
        onDispose { }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = passphrase,
            onValueChange = { if (it.length <= 128) onPassphraseChange(it) },
            label = { Text("Sync Passphrase") },
            leadingIcon = { Icon(Icons.Filled.EnhancedEncryption, null) },
            trailingIcon = {
                IconButton(onClick = { showPassphrase = !showPassphrase }) {
                    Icon(
                        imageVector = if (showPassphrase) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = "Toggle passphrase visibility",
                    )
                }
            },
            visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    autofillNode.boundingBox = coords.boundsInWindow()
                }
                .onFocusChanged { focusState ->
                    if (autofill != null) {
                        if (focusState.isFocused) {
                            autofill.requestAutofillForNode(autofillNode)
                        } else {
                            autofill.cancelAutofillForNode(autofillNode)
                        }
                    }
                }
                .testTag(fieldTestTag),
        )

        Spacer(modifier = Modifier.height(8.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!hasExistingCloudVault) {
                FilledTonalButton(
                    onClick = {
                        val generated = BridgeCrypto.generateStrongPassphrase()
                        onPassphraseChange(generated)
                        showPassphrase = true
                        statusFeedback = "Generated strong encryption key"
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("generate_e2ee_key_button"),
                ) {
                    Icon(Icons.Filled.AutoAwesome, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Generate Key")
                }
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        when (val res = fillEncryptionKeyFromPasswordManager(context)) {
                            is PasswordFillOutcome.Filled -> {
                                onPassphraseChange(res.passphrase.take(128))
                                statusFeedback = "Filled from device password manager"
                            }
                            PasswordFillOutcome.Cancelled -> Unit
                            is PasswordFillOutcome.Error -> statusFeedback = res.message
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("fill_password_manager_button"),
            ) {
                Icon(Icons.Filled.Key, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Fill Saved Key")
            }

            if (passphrase.trim().length >= 6) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            when (
                                val res = saveEncryptionKeyToPasswordManager(
                                    context = context,
                                    accountLabel = accountLabel,
                                    passphrase = passphrase.trim(),
                                )
                            ) {
                                PasswordSaveOutcome.Saved ->
                                    statusFeedback = "Saved to device password manager"
                                PasswordSaveOutcome.Cancelled -> Unit
                                is PasswordSaveOutcome.Error ->
                                    statusFeedback = res.message
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("save_password_manager_button"),
                ) {
                    Icon(Icons.Filled.BookmarkAdd, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save to Password Manager")
                }
            }
        }

        if (offerSaveOnSubmit != null && onOfferSaveOnSubmitChange != null && !hasExistingCloudVault) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Checkbox(
                    checked = offerSaveOnSubmit,
                    onCheckedChange = onOfferSaveOnSubmitChange,
                    modifier = Modifier.testTag("offer_save_password_manager_checkbox"),
                )
                Text(
                    text = "Offer to save key to device password manager when saving",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!statusFeedback.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = statusFeedback.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
