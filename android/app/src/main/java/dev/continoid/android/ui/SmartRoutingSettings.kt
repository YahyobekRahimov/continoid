package dev.continoid.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.continoid.android.ui.theme.ContinoidTheme
import dev.continoid.android.ui.theme.ContinoidType
import dev.continoid.android.R
import dev.continoid.android.routing.RoutingReason

/** Notification fallback is an explicit preference, separate from each share's deliberate choice. */
data class PreferredRoutingDevice(val id: String, val name: String)
data class SmartRoutingSettingsState(
    val enabled: Boolean = true,
    val preferredId: String? = null,
    val devices: List<PreferredRoutingDevice> = emptyList(),
    val destinationId: String? = null,
    val reason: RoutingReason = RoutingReason.PHONE_ONLY,
)
class SmartRoutingSettingsActions(
    val setEnabled: (Boolean) -> Unit = {},
    val setPreferred: (String?) -> Unit = {},
)

@Composable
fun SmartRoutingSettings(state: SmartRoutingSettingsState, actions: SmartRoutingSettingsActions) {
    RowGroup { smartRoutingRows(state, actions) }
}

/** Send notifications to the Mac you are using, the preferred Mac, and where they go now. */
internal fun GroupScope.smartRoutingRows(state: SmartRoutingSettingsState, actions: SmartRoutingSettingsActions) {
    row { shape -> SwitchRow(shape, stringResource(R.string.smart_routing_title), stringResource(R.string.smart_routing_detail),
        ContinoidIcons.Notifications, Tint.PURPLE, state.enabled, actions.setEnabled) }
    if (state.devices.size > 1) row { shape -> PreferredMacRow(shape, state, actions) }
    row { shape ->
        val destinationName = state.devices.firstOrNull { it.id == state.destinationId }?.name
        val status = when {
            !state.enabled -> stringResource(R.string.smart_routing_all_status)
            state.reason == RoutingReason.ACTIVE && destinationName != null -> stringResource(R.string.smart_routing_active_status, destinationName)
            state.reason == RoutingReason.PREFERRED && destinationName != null -> stringResource(R.string.smart_routing_preferred_status, destinationName)
            else -> stringResource(R.string.smart_routing_phone_status)
        }
        ListRow(shape, stringResource(R.string.smart_routing_status), status, ContinoidIcons.Notifications, Tint.NEUTRAL, searchable = false)
    }
}

@Composable
private fun PreferredMacRow(shape: androidx.compose.ui.graphics.Shape, state: SmartRoutingSettingsState, actions: SmartRoutingSettingsActions) {
    val colors = ContinoidTheme.colors
    val canChoose = state.devices.isNotEmpty()
    var choosing by remember(canChoose) { mutableStateOf(false) }
    val preferredName = state.devices.firstOrNull { it.id == state.preferredId }?.name
    ListRow(shape, stringResource(R.string.smart_routing_preferred),
        preferredName ?: stringResource(R.string.smart_routing_none), ContinoidIcons.LaptopMac, Tint.BLUE,
        onClick = if (canChoose) ({ choosing = true }) else null,
    ) {
        if (canChoose) Text(stringResource(R.string.smart_routing_change), style = ContinoidType.label, color = colors.primary)
    }
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.smart_routing_preferred)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DeviceDestinationList(
                        choices = listOf(DeviceDestination("", stringResource(R.string.smart_routing_none_option), true, stringResource(R.string.smart_routing_none))) +
                            state.devices.map { DeviceDestination(it.id, it.name, true, "") },
                        selectedId = state.preferredId ?: "",
                        onSelect = { actions.setPreferred(it.takeIf(String::isNotEmpty)); choosing = false },
                        showHeading = false,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
}
