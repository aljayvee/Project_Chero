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
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkMuted
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroOutlineStrong
import com.chero.autoswipe.ui.theme.CheroSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TargetAppPickerSheet(
    settings: CheroSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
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
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = CheroBg,
        contentColor = CheroInkPrimary,
        scrimColor = Color(0x8014161A),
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
                        color = CheroInkPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Chero stays active inside selected apps and sleeps everywhere else. Tap the mode chip on a selected app to switch Auto, Tap Only, or Swipe + Tap.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CheroInkSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_x),
                        contentDescription = "Close",
                        tint = CheroInkSecondary,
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
                        color = CheroInkMuted
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_search),
                        contentDescription = null,
                        tint = CheroInkSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_x),
                                contentDescription = "Clear search",
                                tint = CheroInkSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = ControlCornerShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CheroBg,
                    unfocusedContainerColor = CheroBg,
                    focusedBorderColor = CheroInkPrimary,
                    unfocusedBorderColor = CheroOutlineStrong,
                    focusedTextColor = CheroInkPrimary,
                    unfocusedTextColor = CheroInkPrimary,
                    cursorColor = CheroInkPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            )

            // Quick-select curated video / CDrama app chips
            if (searchQuery.isBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Popular drama & video apps",
                        style = MaterialTheme.typography.labelMedium,
                        color = CheroInkSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TargetAppCatalog.presets.forEach { preset ->
                            val selected = preset.packages.any { it in settings.targetPackages }
                            val installed = preset.packages.any { it in installedPkgSet }
                            Surface(
                                onClick = { togglePreset(preset.packages) },
                                shape = ChipCornerShape,
                                color = if (selected) CheroInkPrimary else CheroSurface,
                                border = if (selected) null else BorderStroke(1.dp, CheroOutline),
                                modifier = Modifier.heightIn(min = 38.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                ) {
                                    if (selected) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_lucide_check),
                                            contentDescription = null,
                                            tint = CheroBg,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                    }
                                    Text(
                                        text = if (installed) preset.displayName else "${preset.displayName} (not installed)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) CheroBg else if (installed) CheroInkPrimary else CheroInkMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

            if (isLoading) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp)
                ) {
                    Text(
                        text = "Loading installed apps...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CheroInkSecondary
                    )
                }
            } else if (filteredApps.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp)
                ) {
                    Text(
                        text = "No matching apps found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CheroInkSecondary
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val checked = settings.targetPackages.contains(app.packageName)
                        val activeProfile = TargetAppCatalog.resolveConfiguredProfile(app.packageName, settings)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { togglePackage(app.packageName) }
                                .padding(vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                    color = CheroInkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CheroInkMuted,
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
                                    color = CheroSurface,
                                    border = BorderStroke(1.dp, CheroOutline),
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .heightIn(min = 36.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = activeProfile.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = CheroInkPrimary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { togglePackage(app.packageName) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = CheroInkPrimary,
                                    uncheckedColor = CheroOutlineStrong,
                                    checkmarkColor = CheroBg
                                )
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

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
