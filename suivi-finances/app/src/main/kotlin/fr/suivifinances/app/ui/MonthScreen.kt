package fr.suivifinances.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.suivifinances.app.UiState
import fr.suivifinances.core.CategoryTotal
import fr.suivifinances.core.Money
import fr.suivifinances.core.OpType
import fr.suivifinances.core.Operation
import fr.suivifinances.core.SyncStatus
import fr.suivifinances.core.categoryDisplayName

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthScreen(
    ui: UiState,
    deleted: Operation?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Operation) -> Unit,
    onOpenCategories: () -> Unit,
    onOpenSettings: () -> Unit,
    onSync: () -> Unit,
    onUndoDelete: () -> Unit,
    onDeleteHandled: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(deleted) {
        if (deleted != null) {
            val result = snackbar.showSnackbar("Opération supprimée", actionLabel = "Annuler", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onUndoDelete()
            onDeleteHandled()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Suivi finances") },
                actions = {
                    TextButton(onClick = onOpenCategories) { Text("Catégories") }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "Réglages") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) { Icon(Icons.Default.Add, contentDescription = "Ajouter une opération") }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.padding(inner).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SyncBanner(ui, onSync = onSync, onOpenSettings = onOpenSettings) }
            item { MonthSwitcher(ui, onPrevious, onNext) }
            item { SummaryCard(ui) }
            if (ui.summary.byCategory.isNotEmpty()) item { BreakdownCard(ui.summary.byCategory) }
            item { Text("Opérations", style = MaterialTheme.typography.titleMedium) }
            if (ui.summary.operations.isEmpty()) {
                item {
                    Text(
                        "Aucune opération ce mois-ci. Appuie sur + pour en ajouter une.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(ui.summary.operations, key = { it.id }) { op ->
                OperationRow(op, categoryDisplayName(ui.allCategories, op.categoryId), onClick = { onEdit(op) })
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun SyncBanner(ui: UiState, onSync: () -> Unit, onOpenSettings: () -> Unit) {
    val (color, text, action) = when {
        !ui.syncConfigured -> Triple(MaterialTheme.colorScheme.outline, "Synchronisation GitHub non configurée", onOpenSettings)
        ui.status == SyncStatus.ERROR -> Triple(MaterialTheme.colorScheme.error, "Erreur de synchronisation : ${ui.lastError.orEmpty()} (toucher pour réessayer)", onSync)
        ui.status == SyncStatus.PENDING -> Triple(pendingColor, "En attente de synchronisation (toucher pour synchroniser)", onSync)
        else -> Triple(incomeColor, "Synchronisé" + (ui.lastSyncAt?.let { " le ${it.display()}" } ?: ""), onSync)
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = action),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MonthSwitcher(ui: UiState, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious, modifier = Modifier.semantics { contentDescription = "Mois précédent" }) {
            Text("‹", fontSize = 30.sp)
        }
        Text(ui.month.title(), style = MaterialTheme.typography.titleLarge)
        IconButton(onClick = onNext, modifier = Modifier.semantics { contentDescription = "Mois suivant" }) {
            Text("›", fontSize = 30.sp)
        }
    }
}

@Composable
private fun SummaryCard(ui: UiState) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("Dépenses", Money.format(ui.summary.expenseCents), expenseColor, Modifier.weight(1f))
            Figure("Revenus", Money.format(ui.summary.incomeCents), incomeColor, Modifier.weight(1f))
            val balanceColor = if (ui.summary.balanceCents < 0) expenseColor else MaterialTheme.colorScheme.onSurface
            Figure("Solde", Money.format(ui.summary.balanceCents), balanceColor, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Figure(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun BreakdownCard(totals: List<CategoryTotal>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Répartition des dépenses", style = MaterialTheme.typography.titleMedium)
            totals.forEach { total ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(total.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${Money.format(total.totalCents)} · ${total.percent} %")
                    }
                    LinearProgressIndicator(progress = { total.percent / 100f }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun OperationRow(op: Operation, categoryName: String, onClick: () -> Unit) {
    val isExpense = op.type == OpType.EXPENSE
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(op.label.ifBlank { categoryName }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "$categoryName · ${op.date.short()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            (if (isExpense) "-" else "+") + Money.format(op.amountCents),
            color = if (isExpense) expenseColor else incomeColor,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
