package fr.suivifinances.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.suivifinances.core.Category
import fr.suivifinances.core.Money
import fr.suivifinances.core.OpType
import fr.suivifinances.core.Operation
import java.time.LocalDate

private const val DAY_MILLIS = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    existing: Operation?,
    categories: List<Category>,
    allCategories: List<Category>,
    onSave: (type: OpType, cents: Long, date: LocalDate, label: String, categoryId: String?, note: String) -> Unit,
    onDelete: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val key = existing?.id
    var type by rememberSaveable(key) { mutableStateOf(existing?.type ?: OpType.EXPENSE) }
    var amount by rememberSaveable(key) { mutableStateOf(existing?.let { Money.toInput(it.amountCents) } ?: "") }
    var epochDay by rememberSaveable(key) { mutableStateOf(existing?.date?.toEpochDay() ?: LocalDate.now().toEpochDay()) }
    var label by rememberSaveable(key) { mutableStateOf(existing?.label ?: "") }
    var note by rememberSaveable(key) { mutableStateOf(existing?.note ?: "") }
    var categoryId by rememberSaveable(key) { mutableStateOf(existing?.categoryId) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (existing == null) focus.requestFocus() } // saisie rapide : le clavier s'ouvre sur le montant

    val cents = Money.parseCents(amount)
    val canSave = cents != null && cents > 0
    val amountInvalid = amount.isNotBlank() && (cents == null || cents == 0L)
    // Une catégorie supprimée reste sélectionnable sur l'opération qui l'utilise déjà.
    val shownCategories = categories + allCategories.filter { it.deleted && it.id == existing?.categoryId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Nouvelle opération" else "Modifier l'opération") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
                actions = {
                    if (onDelete != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Supprimer") }
                    }
                },
            )
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = type == OpType.EXPENSE, onClick = { type = OpType.EXPENSE }, label = { Text("Dépense") })
                FilterChip(selected = type == OpType.INCOME, onClick = { type = OpType.INCOME }, label = { Text("Revenu") })
            }

            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it },
                label = { Text("Montant") },
                suffix = { Text("€") },
                singleLine = true,
                isError = amountInvalid,
                supportingText = { if (amountInvalid) Text("Montant invalide (exemple : 12,50)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Libellé") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Catégorie")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = categoryId == null, onClick = { categoryId = null }, label = { Text("Aucune") })
                shownCategories.forEach { cat ->
                    FilterChip(
                        selected = categoryId == cat.id,
                        onClick = { categoryId = cat.id },
                        label = { Text(if (cat.deleted) "${cat.name} (supprimée)" else cat.name) },
                    )
                }
            }

            OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Date : ${LocalDate.ofEpochDay(epochDay).long()}")
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note (facultative)") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = { onSave(type, cents ?: return@Button, LocalDate.ofEpochDay(epochDay), label, categoryId, note) },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Enregistrer") }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = epochDay * DAY_MILLIS)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { epochDay = Math.floorDiv(it, DAY_MILLIS) }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Annuler") } },
        ) { DatePicker(state = pickerState) }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer cette opération ?") },
            text = { Text("Tu pourras annuler juste après.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }
}
