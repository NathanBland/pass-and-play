package io.github.nathanbland.passandplay

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.nathanbland.passandplay.computer.Level

/** Names an opponent, where null is a second person. */
@get:StringRes
private val Level?.label: Int
    get() = when (this) {
        null -> R.string.two_players
        Level.EASY -> R.string.computer_easy
        Level.MEDIUM -> R.string.computer_medium
        Level.HARD -> R.string.computer_hard
    }

/** Says who is playing under the [title], and opens the choice. */
@Composable
fun OpponentButton(level: Level?, onClick: () -> Unit, title: @Composable () -> Unit) {
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = stringResource(R.string.change_opponent), role = Role.Button, onClick = onClick)
            .testTag("opponent")
            .padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        title()
        Row(verticalAlignment = Alignment.CenterVertically) {
            FittedText(
                stringResource(level.label), MaterialTheme.typography.labelMedium, Modifier.weight(1f, fill = false),
            )
            Icon(painterResource(R.drawable.ic_expand), null, Modifier.size(20.dp))
        }
    }
}

@Composable
fun OpponentDialog(level: Level?, onDismiss: () -> Unit, onChoose: (Level?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.opponent_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) {
                    for (choice in listOf(null) + Level.entries) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(choice == level, role = Role.RadioButton) { onChoose(choice) }
                                .testTag("opponent-${choice?.name ?: "PERSON"}")
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(choice == level, onClick = null)
                            Text(stringResource(choice.label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Text(
                    stringResource(R.string.opponent_hint),
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
