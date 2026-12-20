package app.foyer.companion.stremio

import app.foyer.protocol.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.foyer.protocol.LinkException
import app.foyer.protocol.TvSession
import app.foyer.protocol.model.StremioInfo
import kotlinx.coroutines.launch

/** Settings block "Stremio": status, login and logout. The password is sent once and not kept in state after sending. */
@Composable
fun StremioSettingsSection(session: TvSession, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<StremioInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    suspend fun run(block: suspend () -> StremioInfo) {
        busy = true
        error = null
        try {
            info = block()
        } catch (e: LinkException) {
            error = if (e.code.name == "denied") tr("E-Mail oder Passwort falsch.", "Wrong email or password.") else tr("Der Fernseher meldet einen Fehler. Bitte erneut versuchen.", "The TV reports an error. Please try again.")
        } catch (e: Exception) {
            error = tr("Der Fernseher ist nicht erreichbar.", "The TV is not reachable.")
        } finally {
            busy = false
        }
    }

    LaunchedEffect(session) { run { session.stremioStatus() } }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Stremio", style = MaterialTheme.typography.titleMedium)
        val i = info
        when {
            i == null -> Text(if (busy) tr("Lade Status …", "Loading status …") else tr("Status unbekannt.", "Status unknown."))
            !i.installed -> Text(tr("Stremio ist auf dem Fernseher nicht installiert.", "Stremio is not installed on the TV."))
            i.accountLinked -> {
                Text(tr("Konto verknüpft", "Account linked") + (i.accountEmail?.let { ": $it" } ?: "") + ".")
                OutlinedButton(onClick = { scope.launch { run { session.stremioLogout() } } }, enabled = !busy) {
                    Text(tr("Konto trennen", "Unlink account"))
                }
            }
            else -> {
                Text(tr("Ohne Konto zeigt Foyer nur den lokalen Verlauf der Stremio-App.", "Without an account, Foyer only shows the Stremio app's local history."))
                OutlinedTextField(
                    value = email, onValueChange = { email = it }, label = { Text("E-Mail") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text(tr("Passwort", "Password")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Row {
                    Button(
                        enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
                        onClick = {
                            val e = email.trim()
                            val p = password
                            password = ""
                            scope.launch { run { session.stremioLogin(e, p) } }
                        },
                    ) { Text(tr("Verknüpfen", "Link")) }
                }
            }
        }
        (error ?: info?.lastError)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
