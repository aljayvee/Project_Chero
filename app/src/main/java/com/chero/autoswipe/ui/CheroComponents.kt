package com.chero.autoswipe.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkMuted
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroOutlineStrong
import com.chero.autoswipe.ui.theme.CheroSurface
import com.chero.autoswipe.ui.theme.StatusActive
import com.chero.autoswipe.ui.theme.TabularNumberMedium

val ControlCornerShape = RoundedCornerShape(10.dp)
val ContainerCornerShape = RoundedCornerShape(12.dp)
val ChipCornerShape = RoundedCornerShape(6.dp)

@Composable
fun CheroPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIconRes: Int? = null,
    @DrawableRes trailingIconRes: Int? = null,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ControlCornerShape,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledElevation = 0.dp
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = CheroInkPrimary,
            contentColor = CheroBg,
            disabledContainerColor = CheroOutline,
            disabledContentColor = CheroInkMuted
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        if (leadingIconRes != null) {
            Icon(
                painter = painterResource(leadingIconRes),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (trailingIconRes != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                painter = painterResource(trailingIconRes),
                contentDescription = null,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
fun CheroSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIconRes: Int? = null,
    enabled: Boolean = true
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = ControlCornerShape,
        border = BorderStroke(1.dp, if (enabled) CheroOutlineStrong else CheroOutline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = CheroBg,
            contentColor = CheroInkPrimary,
            disabledContentColor = CheroInkMuted
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        if (leadingIconRes != null) {
            Icon(
                painter = painterResource(leadingIconRes),
                contentDescription = null,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CheroSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    topSpacing: Dp = 24.dp,
    bottomSpacing: Dp = 10.dp,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topSpacing, bottom = bottomSpacing)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = CheroInkPrimary
        )
        trailing?.invoke()
    }
}

@Composable
fun CheroTonalGroup(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = ContainerCornerShape,
        color = CheroSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun CheroSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 14.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) CheroInkPrimary else CheroInkMuted
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) CheroInkSecondary else CheroInkMuted
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = CheroBg,
                checkedTrackColor = CheroInkPrimary,
                checkedBorderColor = CheroInkPrimary,
                uncheckedThumbColor = CheroBg,
                uncheckedTrackColor = Color(0xFFD5D9E0),
                uncheckedBorderColor = Color(0xFFD5D9E0),
                disabledCheckedThumbColor = CheroBg,
                disabledCheckedTrackColor = CheroOutlineStrong,
                disabledUncheckedThumbColor = CheroBg,
                disabledUncheckedTrackColor = CheroOutline
            )
        )
    }
}

@Composable
fun CheroSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlCornerShape)
            .background(CheroSurface)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) CheroBg else Color.Transparent)
                    .then(
                        if (selected) {
                            Modifier.border(1.dp, CheroOutline, RoundedCornerShape(8.dp))
                        } else {
                            Modifier
                        }
                    )
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .padding(horizontal = 10.dp, vertical = 9.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) CheroInkPrimary else CheroInkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheroSlimScrubberRow(
    title: String,
    subtitle: String? = null,
    valueText: String,
    minLabel: String,
    maxLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val clamped = value.coerceIn(range.start, range.endInclusive)
    val fraction = if (range.endInclusive > range.start) {
        ((clamped - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = CheroInkPrimary
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = CheroInkSecondary
                    )
                }
            }
            Text(
                text = valueText,
                style = TabularNumberMedium,
                color = CheroInkPrimary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Slider(
            value = clamped,
            onValueChange = onValueChange,
            valueRange = range,
            thumb = {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(CheroInkPrimary)
                        .border(2.5.dp, CheroBg, CircleShape)
                )
            },
            track = {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD5D9E0))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(CheroInkPrimary)
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = minLabel,
                style = MaterialTheme.typography.labelSmall,
                color = CheroInkMuted
            )
            Text(
                text = maxLabel,
                style = MaterialTheme.typography.labelSmall,
                color = CheroInkMuted
            )
        }
    }
}

@Composable
fun CheroStepperRow(
    title: String,
    subtitle: String,
    valueText: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .padding(vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = CheroInkPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = CheroInkSecondary
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StepperIconButton(
                iconRes = R.drawable.ic_lucide_minus,
                contentDescription = "Decrease $title",
                enabled = canDecrement,
                onClick = onDecrement
            )
            Text(
                text = valueText,
                style = TabularNumberMedium,
                color = CheroInkPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.defaultMinSize(minWidth = 44.dp)
            )
            StepperIconButton(
                iconRes = R.drawable.ic_lucide_plus,
                contentDescription = "Increase $title",
                enabled = canIncrement,
                onClick = onIncrement
            )
        }
    }
}

@Composable
private fun StepperIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = if (enabled) CheroBg else Color(0xFFECEEF2),
        border = BorderStroke(1.dp, if (enabled) CheroOutlineStrong else CheroOutline),
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = if (enabled) CheroInkPrimary else CheroInkMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun <T> CheroPresetOptionRow(
    title: String,
    subtitle: String,
    valueText: String,
    options: List<Pair<String, T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = CheroInkPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = CheroInkSecondary
                )
            }
            Text(
                text = valueText,
                style = TabularNumberMedium,
                color = CheroInkPrimary
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEach { (label, value) ->
                val selected = value == selectedValue
                Surface(
                    onClick = { onSelect(value) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) CheroInkPrimary else CheroBg,
                    border = if (selected) null else BorderStroke(1.dp, CheroOutlineStrong),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = label,
                            style = TabularNumberMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) CheroBg else CheroInkPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

data class FeelPresetOption(
    val title: String,
    val detail: String,
    val durationMs: Long
)

@Composable
fun CheroFeelSelectorRow(
    title: String,
    subtitle: String,
    options: List<FeelPresetOption>,
    selectedDurationMs: Long,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeOption = options.minByOrNull { kotlin.math.abs(it.durationMs - selectedDurationMs) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = CheroInkPrimary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = CheroInkSecondary
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEach { option ->
                val selected = option == activeOption
                Surface(
                    onClick = { onSelect(option.durationMs) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) CheroInkPrimary else CheroBg,
                    border = if (selected) null else BorderStroke(1.dp, CheroOutlineStrong),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = option.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) CheroBg else CheroInkPrimary,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = option.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) Color(0xFFD1D5DB) else CheroInkSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CheroActionTagButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    applied: Boolean = false
) {
    Surface(
        onClick = onClick,
        shape = ChipCornerShape,
        color = if (applied) StatusActive else CheroBg,
        border = if (applied) null else BorderStroke(1.dp, CheroOutlineStrong),
        modifier = modifier.heightIn(min = 40.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (applied) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_check),
                    contentDescription = "Applied",
                    tint = CheroBg,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (applied) CheroBg else CheroInkPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun CheroActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = CheroInkPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = CheroInkSecondary
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_lucide_arrow_right),
            contentDescription = "Open $title",
            tint = CheroInkSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

data class CheroDropdownOption<T>(
    val value: T,
    val label: String,
    val subtitle: String? = null
)

@Composable
fun <T> CheroDropdownField(
    options: List<CheroDropdownOption<T>>,
    selectedValue: T,
    onSelect: (CheroDropdownOption<T>) -> Unit,
    modifier: Modifier = Modifier,
    highlightApplied: Boolean = false,
    showSelectedSubtitle: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedOption = options.firstOrNull { it.value == selectedValue } ?: options.firstOrNull()

    val containerColor = if (highlightApplied) StatusActive else CheroBg
    val primaryTextColor = if (highlightApplied) CheroBg else CheroInkPrimary
    val secondaryTextColor = if (highlightApplied) Color(0xFFE6F4EA) else CheroInkSecondary
    val iconColor = if (highlightApplied) CheroBg else CheroInkSecondary

    Box(modifier = modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = true },
            shape = ControlCornerShape,
            color = containerColor,
            border = if (highlightApplied) null else BorderStroke(1.dp, CheroOutlineStrong),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                ) {
                    if (highlightApplied) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_check),
                            contentDescription = "Applied",
                            tint = iconColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Column {
                        Text(
                            text = selectedOption?.label ?: "",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (showSelectedSubtitle && !selectedOption?.subtitle.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = selectedOption?.subtitle.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryTextColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Icon(
                    painter = painterResource(
                        if (expanded) R.drawable.ic_lucide_chevron_up else R.drawable.ic_lucide_chevron_down
                    ),
                    contentDescription = if (expanded) "Close options" else "Open options",
                    tint = iconColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = CheroBg,
            shape = ControlCornerShape,
            border = BorderStroke(1.dp, CheroOutline),
            shadowElevation = 2.dp
        ) {
            options.forEach { option ->
                val isSelected = option.value == selectedValue
                DropdownMenuItem(
                    text = {
                        Column(modifier = Modifier.padding(vertical = 2.dp)) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = CheroInkPrimary
                            )
                            if (!option.subtitle.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(1.dp))
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CheroInkSecondary
                                )
                            }
                        }
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_check),
                                contentDescription = "Selected",
                                tint = StatusActive,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}
