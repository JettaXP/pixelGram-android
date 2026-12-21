package com.pixelgram.android.feature.pixel

import com.pixelgram.android.R
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.ui.components.SettingsGroup
import com.pixelgram.android.ui.components.SettingsSwitch
import com.pixelgram.android.ui.components.segmentPosition
import androidx.compose.ui.res.stringResource
import com.pixelgram.android.util.ChatConversions
import com.pixelgram.android.util.ConversionPrefs
import com.pixelgram.android.util.Quantity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
private fun ConversionPicker(
    title: String, value: String, options: List<String>, index: Int, count: Int,
    label: (String) -> String = { it }, select: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SegmentedListItem(
            onClick = { expanded = true },
            colors = com.pixelgram.android.ui.components.segmentedColors(),
            shapes = ListItemDefaults.segmentedShapes(index, count),
            trailingContent = { Text(label(value), color = MaterialTheme.colorScheme.primary) },
        ) { Text(title) }
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    leadingIcon = { RadioButton(selected = value == option, onClick = null) },
                    onClick = {
                        expanded = false
                        select(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun UnitPickers(prefs: ConversionPrefs, alternate: Boolean, change: ((ConversionPrefs) -> ConversionPrefs) -> Unit) {
    SettingsGroup(if (alternate) stringResource(R.string.conv_alternate) else stringResource(R.string.conv_preferred)) {
        Quantity.entries.forEachIndexed { index, q ->
            val title = when (q) {
                Quantity.Length -> stringResource(R.string.conv_length)
                Quantity.Distance -> stringResource(R.string.conv_distance)
                Quantity.Mass -> stringResource(R.string.conv_mass)
                Quantity.Volume -> stringResource(R.string.conv_volume)
                Quantity.Temperature -> stringResource(R.string.conv_temperature)
                Quantity.Speed -> stringResource(R.string.conv_speed)
            }
            val options = q.units.filterNot { alternate && it == prefs.home(q) }
            val current = if (alternate) prefs.other(q) else prefs.home(q)
            ConversionPicker(title, current.symbol, options.map { it.symbol }, index, Quantity.entries.size) { symbol ->
                val selected = options.first { it.symbol == symbol }
                change {
                    if (alternate) it.copy(alternatives = it.alternatives + (q to selected))
                    else it.copy(preferred = it.preferred + (q to selected))
                }
            }
        }
    }
}

@Composable
internal fun ConversionSettings(settings: AppearanceSettings, update: AppearanceChange) {
    val prefs = settings.conversions
    val change: ((ConversionPrefs) -> ConversionPrefs) -> Unit = { transform ->
        update { it.copy(conversions = transform(it.conversions)) }
    }
    RateSettings(settings, update)
    SettingsGroup(stringResource(R.string.conv_zone)) {
        val device = stringResource(R.string.conv_device)
        ConversionPicker(stringResource(R.string.conv_zone), prefs.zone, listOf("") + ChatConversions.zones, 0, 3,
            label = { if (it.isEmpty()) device else "UTC$it" }) { zone -> change { it.copy(zone = zone) } }
        SettingsSwitch(stringResource(R.string.conv_time), prefs.times, { flag -> change { it.copy(times = flag) } }, segmentPosition(1, 3), "8:00 UTC−3 · 8 MSK")
        SettingsSwitch(stringResource(R.string.conv_inline_time), prefs.inlineTimes, { flag -> change { it.copy(inlineTimes = flag) } }, segmentPosition(2, 3), "8:00 UTC−3=")
    }
    SettingsGroup(stringResource(R.string.conv_units)) {
        SettingsSwitch(stringResource(R.string.conv_own), prefs.showOwn, { flag -> change { it.copy(showOwn = flag) } }, segmentPosition(0, 3), stringResource(R.string.conv_own_hint))
        SettingsSwitch(stringResource(R.string.conv_highlight), prefs.units, { flag -> change { it.copy(units = flag) } }, segmentPosition(1, 3), "10 cm · 5 kg · 2 L")
        SettingsSwitch(stringResource(R.string.conv_inline_units), prefs.inlineUnits, { flag -> change { it.copy(inlineUnits = flag) } }, segmentPosition(2, 3), "10cm= · 5kg= · 2L=")
    }
    UnitPickers(prefs, false, change)
    androidx.compose.animation.AnimatedVisibility(prefs.showOwn) {
        Column { UnitPickers(prefs, true, change) }
    }
}
