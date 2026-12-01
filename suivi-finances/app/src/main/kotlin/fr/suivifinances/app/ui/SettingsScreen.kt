package fr.suivifinances.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import fr.suivifinances.app.SettingsSnapshot
import fr.suivifinances.app.UiState
import fr.suivifinances.core.SyncStatus
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    ui: UiState,
    initial: SettingsSnapshot,
    onSave: (repo: String, path: String, token: String) -> String?,
    onTest: suspend (repo: String, path: String, token: String) -> String,
    onSync: () -> Unit,
    onBack: () -> Unit,
) {
    var repoName by rememberSaveable { mutableStateOf(initial.repo) }
    var path by rememberSaveable { mutableStateOf(initial.path.ifBlank { "finances.json" }) }
    var token by rememberSaveable { mutableStateOf("") } // jamais pré-rempli : le jeton enregistré n'est jamais réaffiché
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Réglages de synchronisation") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Tes données sont copiées dans un fichier JSON d'un dépôt GitHub privé. " +
                    "Crée un dépôt privé, puis un jeton d'accès « fine-grained » limité à ce seul dépôt, " +
                    "avec la permission Contents : lecture et écriture.",
                style = MaterialTheme.typography.bodyMedium,
            )

            OutlinedTextField(
                value = repoName,
                onValueChange = { repoName = it },
                label = { Text("Dépôt (proprietaire/nom)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("Fichier JSON") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text(if (initial.hasToken) "Jeton (enregistré : saisir pour le remplacer)" else "Jeton d'accès GitHub") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    val error = onSave(repoName, path, token)
                    message = error ?: "Réglages enregistrés. Synchronisation en cours…"
                    if (error == null) token = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Enregistrer") }

            OutlinedButton(
                onClick = {
                    testing = true
                    message = "Test en cours…"
                    scope.launch {
                        message = onTest(repoName, path, token)
                        testing = false
                    }
                },
                enabled = !testing,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Tester la connexion") }

            OutlinedButton(onClick = onSync, enabled = ui.syncConfigured, modifier = Modifier.fillMaxWidth()) {
                Text("Synchroniser maintenant")
            }

            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            Text("État", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    !ui.syncConfigured -> "Synchronisation non configurée"
                    ui.status == SyncStatus.ERROR -> "Erreur : ${ui.lastError.orEmpty()}"
                    ui.status == SyncStatus.PENDING -> "En attente de synchronisation"
                    else -> "Synchronisé"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Dernière synchronisation : " + (ui.lastSyncAt?.display() ?: "jamais"),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
