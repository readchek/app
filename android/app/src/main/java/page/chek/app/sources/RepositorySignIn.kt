package page.chek.app.sources

import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject

/**
 * What the sign-in form for a private repository holds, before it's sent
 * as credentials. Every kind keeps its own fields, so switching kinds and
 * back doesn't lose what was typed.
 */
data class RepositorySignIn(
    val kind: Kind = Kind.None,
    val token: String = "",
    val username: String = "",
    val password: String = "",
    val headers: List<Header> = listOf(Header()),
) {
    enum class Kind(val label: String) {
        None("None"),
        Token("Token"),
        Password("User Name and Password"),
        Header("Headers"),
    }

    data class Header(val name: String = "", val value: String = "")

    /** Whether every field the kind needs is filled in. */
    val isComplete: Boolean
        get() = when (kind) {
            Kind.None -> true
            Kind.Token -> token.isNotBlank()
            Kind.Password -> username.isNotBlank()
            Kind.Header -> headers.isNotEmpty() && headers.size <= MAX_HEADERS && headers.all { it.name.isNotBlank() && it.value.isNotEmpty() }
        }

    /**
     * The credentials to send, or null for a public repository. Pasted
     * tokens and names often bring a stray space or newline, which would
     * make the header invalid, so those are trimmed; passwords and header
     * values are sent as typed.
     */
    val credentials: JsonObject?
        get() = when (kind) {
            Kind.None -> null
            Kind.Token -> buildJsonObject { put("type", "bearer"); put("token", token.trim()) }
            Kind.Password -> buildJsonObject { put("type", "basic"); put("username", username.trim()); put("password", password) }
            // One header goes as `header`, which every server with private repositories takes.
            Kind.Header -> if (headers.size == 1) {
                buildJsonObject { put("type", "header"); put("name", headers[0].name.trim()); put("value", headers[0].value) }
            } else {
                buildJsonObject {
                    put("type", "headers")
                    putJsonArray("headers") { headers.forEach { h -> addJsonObject { put("name", h.name.trim()); put("value", h.value) } } }
                }
            }
        }

    companion object {
        /** The most headers the server sends. */
        const val MAX_HEADERS = 8

        /** The kind a repository's refusal asks for, by its error code. */
        fun asks(code: String?): Kind? = when (code) {
            "repository_needs_token" -> Kind.Token
            "repository_needs_password" -> Kind.Password
            "repository_needs_credentials" -> Kind.Header
            else -> null
        }
    }
}

/** The fields of a private repository's sign-in, under a "Private Repository" label. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun RepositorySignInFields(signIn: RepositorySignIn, onChange: (RepositorySignIn) -> Unit, enabled: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Private Repository", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Android's exposed dropdown: a read-only field that opens its choices.
        ExposedDropdownMenuBox(expanded = menu, onExpandedChange = { if (enabled) menu = it }) {
            OutlinedTextField(
                value = signIn.kind.label,
                onValueChange = {},
                readOnly = true,
                enabled = enabled,
                singleLine = true,
                label = { Text("Sign In With") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = menu) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.exposedDropdownSize()) {
                RepositorySignIn.Kind.entries.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(kind.label) },
                        trailingIcon = { if (signIn.kind == kind) Icon(Icons.Outlined.Check, null) },
                        onClick = { menu = false; onChange(signIn.copy(kind = kind)) },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
        val plain = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii)
        val secret = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password)
        when (signIn.kind) {
            RepositorySignIn.Kind.None -> {}
            RepositorySignIn.Kind.Token -> OutlinedTextField(
                value = signIn.token, onValueChange = { onChange(signIn.copy(token = it)) },
                label = { Text("Token") }, singleLine = true, enabled = enabled,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = secret,
                modifier = Modifier.fillMaxWidth(),
            )
            RepositorySignIn.Kind.Password -> {
                OutlinedTextField(
                    value = signIn.username, onValueChange = { onChange(signIn.copy(username = it)) },
                    label = { Text("User Name") }, singleLine = true, enabled = enabled, keyboardOptions = plain,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = signIn.password, onValueChange = { onChange(signIn.copy(password = it)) },
                    label = { Text("Password") }, singleLine = true, enabled = enabled,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = secret,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            RepositorySignIn.Kind.Header -> {
                signIn.headers.forEachIndexed { index, header ->
                    fun replace(new: RepositorySignIn.Header) = onChange(signIn.copy(headers = signIn.headers.toMutableList().also { it[index] = new }))
                    OutlinedTextField(
                        value = header.name, onValueChange = { replace(header.copy(name = it)) },
                        label = { Text("Header Name") }, placeholder = { Text("X-Api-Key") },
                        singleLine = true, enabled = enabled, keyboardOptions = plain,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = header.value, onValueChange = { replace(header.copy(value = it)) },
                        label = { Text("Value") }, singleLine = true, enabled = enabled,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = secret,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (signIn.headers.size > 1) {
                    TextButton(onClick = { onChange(signIn.copy(headers = signIn.headers.dropLast(1))) }, enabled = enabled) {
                        Icon(Icons.Outlined.RemoveCircleOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("Remove Last Header", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (signIn.headers.size < RepositorySignIn.MAX_HEADERS) {
                    TextButton(onClick = { onChange(signIn.copy(headers = signIn.headers + RepositorySignIn.Header())) }, enabled = enabled) {
                        Icon(Icons.Outlined.AddCircleOutline, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add Header")
                    }
                }
            }
        }
        Text(
            "For a private GitHub repository, use a fine-grained token that can only read its contents. For Cloudflare Access, add two headers: CF-Access-Client-Id and CF-Access-Client-Secret. The library keeps these and sends them only to the repository.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
