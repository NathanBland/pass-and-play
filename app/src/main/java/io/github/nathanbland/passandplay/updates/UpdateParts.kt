package io.github.nathanbland.passandplay.updates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nathanbland.passandplay.R

/** Offers a new version above the games. There is nothing here the rest of the time. */
@Composable
fun UpdateCard(updates: Updates, modifier: Modifier = Modifier) {
    if (updates.stage != UpdateStage.AVAILABLE && updates.stage != UpdateStage.READY) return
    Card(
        updates::install,
        modifier.fillMaxWidth().testTag("update"),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(updates.status(), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.update_tap), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Says which version this is, and opens the choices about updates. */
@Composable
fun VersionButton(updates: Updates) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), Alignment.Center) {
        TextButton({ open = true }, Modifier.testTag("version")) {
            Text(stringResource(R.string.update_version, updates.version))
        }
    }
    if (open) UpdateDialog(updates) { open = false }
}

@Composable
private fun UpdateDialog(updates: Updates, onDismiss: () -> Unit) {
    val found = updates.stage == UpdateStage.AVAILABLE || updates.stage == UpdateStage.READY
    val busy = updates.stage in setOf(UpdateStage.CHECKING, UpdateStage.DOWNLOADING, UpdateStage.INSTALLING)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_version, updates.version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(
                    updates.status(),
                    Modifier.testTag("update-status").semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(updates.automatic, role = Role.Switch) { updates.automatic = it }
                        .testTag("update-automatic")
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.update_automatic),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Switch(updates.automatic, onCheckedChange = null)
                }
                Text(stringResource(R.string.update_hint), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(if (found) updates::install else updates::check, enabled = !busy) {
                Text(stringResource(if (found) R.string.update_now else R.string.update_check))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Updates.status(): String {
    val named = newest
    return when (stage) {
        UpdateStage.UNKNOWN -> stringResource(R.string.update_unknown)
        UpdateStage.CHECKING -> stringResource(R.string.update_checking)
        UpdateStage.CURRENT -> stringResource(R.string.update_current)
        UpdateStage.AVAILABLE, UpdateStage.READY ->
            if (named != null) stringResource(R.string.update_found, named) else stringResource(R.string.update_found_unnamed)
        UpdateStage.DOWNLOADING -> stringResource(R.string.update_downloading)
        UpdateStage.INSTALLING -> stringResource(R.string.update_installing)
        UpdateStage.FAILED -> stringResource(R.string.update_failed)
        UpdateStage.REFUSED -> stringResource(R.string.update_refused)
    }
}
