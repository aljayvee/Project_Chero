package com.chero.autoswipe.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.data.RegionalRulePacks
import com.chero.autoswipe.data.RuleImportMode
import com.chero.autoswipe.data.RulePackPayload
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline
import com.chero.autoswipe.ui.theme.CheroSurfaceHigh
import com.chero.autoswipe.ui.theme.TabularNumberMedium

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegionalPresetsSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .fillMaxHeight(0.82f)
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
                        text = "Language presets",
                        style = MaterialTheme.typography.headlineMedium,
                        color = CheroInkPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Merge regional ad words into your rules without deleting your own words.",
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

            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(RegionalRulePacks.allPacks, key = { it.id }) { pack ->
                    CheroTonalGroup(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = pack.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CheroInkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = pack.samplePreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CheroInkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                shape = ChipCornerShape,
                                color = CheroSurfaceHigh
                            ) {
                                Text(
                                    text = "${pack.totalWordCount}",
                                    style = TabularNumberMedium,
                                    color = CheroInkPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        CheroSecondaryButton(
                            text = "Merge ${pack.name.substringBefore(" (").substringBefore(" /")}",
                            leadingIconRes = R.drawable.ic_lucide_plus,
                            onClick = {
                                val added = CheroRepository.applyRegionalPack(pack)
                                val msg = if (added > 0) {
                                    "Added $added new ${pack.name} words"
                                } else {
                                    "All ${pack.name} words are already in your rules"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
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

@Composable
fun RuleImportModeDialog(
    payload: RulePackPayload,
    onDismiss: () -> Unit,
    onSelectMode: (RuleImportMode) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        containerColor = CheroBg,
        title = {
            Text(
                text = "Import ${payload.totalWords} saved words?",
                style = MaterialTheme.typography.titleMedium,
                color = CheroInkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Choose how to apply this backup file to your current rules:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CheroInkSecondary
                )
                Text(
                    text = "Skip buttons: ${payload.skipButtonKeywords.size} · Instant ads: ${payload.instantAdBadges.size} · Ad done: ${payload.readyKeywords.size} · Ad words: ${payload.adKeywords.size} · Never skip: ${payload.neverSkipKeywords.size}" +
                        (payload.appRuleProfiles?.takeIf { it.isNotEmpty() }?.let { " · Rules for ${it.size} app" + if (it.size == 1) "" else "s" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = CheroInkSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                CheroPrimaryButton(
                    text = "Merge with Existing Rules",
                    onClick = { onSelectMode(RuleImportMode.MERGE) },
                    modifier = Modifier.fillMaxWidth()
                )
                CheroSecondaryButton(
                    text = "Replace All Rules",
                    onClick = { onSelectMode(RuleImportMode.REPLACE) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelLarge,
                    color = CheroInkSecondary
                )
            }
        }
    )
}
