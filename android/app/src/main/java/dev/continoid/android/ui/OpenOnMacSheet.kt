package dev.continoid.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.continoid.android.R
import dev.continoid.android.ui.theme.ContinoidTheme
import dev.continoid.android.ui.theme.ContinoidType

/** One Mac Open on Mac can send to. */
data class OpenOnMacTarget(val deviceId: String, val name: String)

sealed interface OpenOnMacPhase {
    /** Waiting for the person's tap: nothing is sent before it. */
    data object Confirm : OpenOnMacPhase
    data class Sending(val macName: String) : OpenOnMacPhase
    data class Finished(val message: String, val success: Boolean) : OpenOnMacPhase

    /** Nothing to send: no web link, or no Mac with Web links on. */
    data class Nothing(val message: String) : OpenOnMacPhase
}

data class OpenOnMacState(
    /** Only the link's host is shown, never the whole address. */
    val host: String?,
    val targets: List<OpenOnMacTarget>,
    val selected: String?,
    val phase: OpenOnMacPhase,
)

class OpenOnMacActions(
    val select: (String) -> Unit = {},
    val open: () -> Unit = {},
    val cancel: () -> Unit = {},
)

/**
 * Open on Mac (share target): a small sheet at the bottom. It names the host and the Mac, offers
 * a choice when several Macs could take it, and sends only after Open.
 */
@Composable
fun OpenOnMacSheet(state: OpenOnMacState, actions: OpenOnMacActions) {
    val colors = ContinoidTheme.colors
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier
                .capWidth()
                .fillMaxWidth()
                .padding(12.dp)
                .navigationBarsPadding()
                .clip(RoundedCornerShape(28.dp))
                .background(colors.surface1)
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val selectedName = state.targets.firstOrNull { it.deviceId == state.selected }?.name ?: state.targets.firstOrNull()?.name.orEmpty()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(ContinoidIcons.OpenInNew, Tint.BLUE)
                Column(Modifier.weight(1f)) {
                    val title = if (state.targets.size == 1 || state.phase !is OpenOnMacPhase.Confirm) {
                        stringResource(R.string.open_on_mac_title, selectedName.ifEmpty { "Mac" })
                    } else {
                        stringResource(R.string.open_on_mac_pick)
                    }
                    Text(
                        if (state.phase is OpenOnMacPhase.Nothing) stringResource(R.string.open_on_mac_label) else title,
                        style = ContinoidType.cardTitle, color = colors.onSurface, modifier = Modifier.semantics { heading() },
                    )
                    state.host?.let {
                        Text(it, style = ContinoidType.itemBody, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            when (val phase = state.phase) {
                OpenOnMacPhase.Confirm -> {
                    if (state.targets.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            state.targets.forEachIndexed { index, target ->
                                val chosen = target.deviceId == state.selected
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(groupShape(index, state.targets.size, outer = 16.dp, inner = 4.dp))
                                        .background(colors.surface2)
                                        .selectable(chosen, role = Role.RadioButton) { actions.select(target.deviceId) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    RadioButton(selected = chosen, onClick = null, enabled = true)
                                    Text(target.name, style = ContinoidType.itemTitle, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Text(stringResource(R.string.open_on_mac_body), style = ContinoidType.itemBody, color = colors.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        OutlinePillButton(stringResource(R.string.action_cancel), null, actions.cancel)
                        PrimaryButton(stringResource(R.string.action_open), null, actions.open, enabled = state.selected != null, height = 40.dp, textStyle = ContinoidType.label)
                    }
                }
                is OpenOnMacPhase.Sending -> Text(stringResource(R.string.open_on_mac_sending, phase.macName), style = ContinoidType.bodyText, color = colors.onSurfaceVariant)
                is OpenOnMacPhase.Finished -> {
                    Text(phase.message, style = ContinoidType.bodyText, color = if (phase.success) colors.onSurface else colors.scheme.tertiary)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        OutlinePillButton(stringResource(R.string.action_close), null, actions.cancel)
                    }
                }
                is OpenOnMacPhase.Nothing -> {
                    Text(phase.message, style = ContinoidType.bodyText, color = colors.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        OutlinePillButton(stringResource(R.string.action_close), null, actions.cancel)
                    }
                }
            }
        }
    }
}
