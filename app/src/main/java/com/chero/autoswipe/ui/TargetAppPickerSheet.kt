package com.chero.autoswipe.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.AppActionProfile
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.CheroSettings
import com.chero.autoswipe.data.InstalledAppInfo
import com.chero.autoswipe.data.TargetAppCatalog
import com.chero.autoswipe.ui.theme.cheroSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TargetAppPickerSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var showAllPresets by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        installedApps = withContext(Dispatchers.IO) {
            TargetAppCatalog.loadLaunchableApps(context)
        }
        isLoading = false
    }

    val installedPkgSet = remember(installedApps) {
        installedApps.map { it.packageName }.toHashSet()
    }

    val orderedPresets = remember(installedPkgSet, settings.targetPackages) {
        TargetAppCatalog.presets.sortedWith(
            compareByDescending<com.chero.autoswipe.data.TargetAppPreset> { preset ->
                preset.packages.any { it in installedPkgSet }
            }.thenByDescending { preset ->
                preset.packages.any { it in settings.targetPackages }
            }
        )
    }

    val filteredApps = remember(installedApps, searchQuery, settings.targetPackages) {
        val q = searchQuery.trim().lowercase()
        val matching = if (q.isEmpty()) {
            installedApps
        } else {
            installedApps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        matching.sortedWith(
            compareByDescending<InstalledAppInfo> { settings.targetPackages.contains(it.packageName) }
                .thenByDescending { it.isPreset }
                .thenBy { it.label.lowercase() }
        )
    }

    fun togglePackage(pkg: String) {
        val next = settings.targetPackages.toMutableSet()
        if (pkg in next) {
            if (next.size <= 1) {
                Toast.makeText(context, "Keep at least one target app selected", Toast.LENGTH_SHORT).show()
                return
            }
            next.remove(pkg)
        } else {
            next.add(pkg)
        }
        CheroRepository.setTargetPackages(next)
    }

    fun togglePreset(presetPackages: Set<String>) {
        val next = settings.targetPackages.toMutableSet()
        val allSelected = presetPackages.any { it in next }
        if (allSelected) {
            val remaining = next - presetPackages
            if (remaining.isEmpty()) {
                Toast.makeText(context, "Keep at least one target app selected", Toast.LENGTH_SHORT).show()
                return
            }
            CheroRepository.setTargetPackages(remaining)
        } else {
            next.addAll(presetPackages)
            CheroRepository.setTargetPackages(next)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SheetCornerShape,
        containerColor = scheme.surface,
        contentColor = scheme.onSurface,
        scrimColor = semantic.scrim,
        tonalElevation = 0.dp,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Target apps",
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Chero stays active inside selected apps and sleeps everywhere else. Tap the mode chip on a selected app to switch Auto, Tap Only, or Swipe + Tap.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_x),
                        contentDescription = "Close",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = "Search installed apps",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_search),
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_x),
                                contentDescription = "Clear search",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = ControlCornerShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = scheme.surface,
                    unfocusedContainerColor = scheme.surface,
                    focusedBorderColor = scheme.primary,
                    unfocusedBorderColor = scheme.outline,
                    focusedTextColor = scheme.onSurface,
                    unfocusedTextColor = scheme.onSurface,
                    cursorColor = scheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            )

            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

            LazyColumn(
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Quick-select curated video / CDrama app chips (scrollable inside the list so installed apps are never squeezed off-screen)
                if (searchQuery.isBlank()) {
                    item(key = "popular_presets_section") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                            ) {
                                Text(
                                    text = "Popular drama & video apps",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (showAllPresets) "Compact" else "Show all (${orderedPresets.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.primary,
                                    modifier = Modifier
                                        .clickable { showAllPresets = !showAllPresets }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            if (showAllPresets) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                ) {
                                    orderedPresets.forEach { preset ->
                                        val selected = preset.packages.any { it in settings.targetPackages }
                                        val installed = preset.packages.any { it in installedPkgSet }
                                        PresetAppChip(
                                            displayName = preset.displayName,
                                            selected = selected,
                                            installed = installed,
                                            onClick = { togglePreset(preset.packages) }
                                        )
                                    }
                                }
                            } else {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(orderedPresets, key = { it.id }) { preset ->
                                        val selected = preset.packages.any { it in settings.targetPackages }
                                        val installed = preset.packages.any { it in installedPkgSet }
                                        PresetAppChip(
                                            displayName = preset.displayName,
                                            selected = selected,
                                            installed = installed,
                                            onClick = { togglePreset(preset.packages) }
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
                    }
                }

                item(key = "installed_apps_header") {
                    Text(
                        text = if (isLoading) {
                            "Installed apps"
                        } else {
                            "Installed apps (${filteredApps.size})"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)
                    )
                }

                if (isLoading) {
                    item(key = "loading_state") {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                        ) {
                            Text(
                                text = "Loading installed apps...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (filteredApps.isEmpty()) {
                    item(key = "empty_state") {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                        ) {
                            Text(
                                text = "No matching apps found.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val checked = settings.targetPackages.contains(app.packageName)
                        val activeProfile = TargetAppCatalog.resolveConfiguredProfile(app.packageName, settings)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { togglePackage(app.packageName) }
                                .padding(horizontal = 20.dp, vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (checked) {
                                Surface(
                                    onClick = {
                                        val next = CheroRepository.cycleAppActionProfile(app.packageName)
                                        val hint = when (next) {
                                            AppActionProfile.AUTO -> "${app.label}: Auto (Tap on videos, Swipe on Shorts/Reels)"
                                            AppActionProfile.TAP_ONLY -> "${app.label}: Tap Skip Only (never swipes)"
                                            AppActionProfile.SWIPE_AND_TAP -> "${app.label}: Swipe + Tap"
                                        }
                                        Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                                    },
                                    shape = ChipCornerShape,
                                    color = scheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, scheme.outlineVariant),
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .heightIn(min = 38.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = activeProfile.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = scheme.onSurface,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { togglePackage(app.packageName) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = scheme.primary,
                                    uncheckedColor = scheme.outline,
                                    checkmarkColor = scheme.onPrimary
                                )
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

            CheroPrimaryButton(
                text = "Done",
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            )
        }
    }
}

@Composable
private fun PresetAppChip(
    displayName: String,
    selected: Boolean,
    installed: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = ChipCornerShape,
        color = if (selected) scheme.primary else scheme.surfaceContainerLow,
        border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.heightIn(min = 36.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            if (selected) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_check),
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = if (installed) displayName else "$displayName (not installed)",
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) {
                    scheme.onPrimary
                } else if (installed) {
                    scheme.onSurface
                } else {
                    scheme.onSurfaceVariant
                },
                maxLines = 1
            )
        }
    }
}
