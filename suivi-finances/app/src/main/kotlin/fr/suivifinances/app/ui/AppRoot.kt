package fr.suivifinances.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.suivifinances.app.MainViewModel

private enum class Screen { MONTH, EDITOR, CATEGORIES, SETTINGS }

@Composable
fun AppRoot(vm: MainViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val deleted by vm.deletedOperation.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.MONTH) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = screen != Screen.MONTH) { screen = Screen.MONTH }

    when (screen) {
        Screen.MONTH -> MonthScreen(
            ui = ui,
            deleted = deleted,
            onPrevious = vm::previousMonth,
            onNext = vm::nextMonth,
            onAdd = { editingId = null; screen = Screen.EDITOR },
            onEdit = { editingId = it.id; screen = Screen.EDITOR },
            onOpenCategories = { screen = Screen.CATEGORIES },
            onOpenSettings = { screen = Screen.SETTINGS },
            onSync = vm::syncNow,
            onUndoDelete = vm::undoDelete,
            onDeleteHandled = vm::clearDeleted,
        )

        Screen.EDITOR -> {
            val existing = vm.findOperation(editingId)
            EditorScreen(
                existing = existing,
                categories = ui.categories,
                allCategories = ui.allCategories,
                onSave = { type, cents, date, label, categoryId, note ->
                    vm.saveOperation(existing, type, cents, date, label, categoryId, note)
                    screen = Screen.MONTH
                },
                onDelete = if (existing != null) {
                    { vm.deleteOperation(existing); screen = Screen.MONTH }
                } else {
                    null
                },
                onBack = { screen = Screen.MONTH },
            )
        }

        Screen.CATEGORIES -> CategoriesScreen(
            categories = ui.categories,
            onAdd = vm::addCategory,
            onRename = vm::renameCategory,
            onDelete = vm::deleteCategory,
            onBack = { screen = Screen.MONTH },
        )

        Screen.SETTINGS -> SettingsScreen(
            ui = ui,
            initial = vm.settingsSnapshot(),
            onSave = vm::saveSettings,
            onTest = vm::testConnection,
            onSync = vm::syncNow,
            onBack = { screen = Screen.MONTH },
        )
    }
}
