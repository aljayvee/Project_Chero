package com.chero.autoswipe.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chero.autoswipe.R
import com.chero.autoswipe.data.CheroRepository
import com.chero.autoswipe.ui.theme.CheroBg
import com.chero.autoswipe.ui.theme.CheroInkMuted
import com.chero.autoswipe.ui.theme.CheroInkPrimary
import com.chero.autoswipe.ui.theme.CheroInkSecondary
import com.chero.autoswipe.ui.theme.CheroOutline

enum class LegalDocumentType(val title: String) {
    TERMS("Terms of Service"),
    PRIVACY("Privacy Policy")
}

data class LegalSection(
    val heading: String,
    val body: String
)

object LegalContent {
    const val POLICY_LABEL = "Project Chero (Policy v${CheroRepository.CURRENT_LEGAL_VERSION})"

    val summaryPoints: List<Pair<String, String>> = listOf(
        "Runs 100% on your device" to "Chero does not require an account, does not use the internet, and never sends your data off your phone.",
        "Accessibility and on-device OCR" to "Used only to detect ad timers or skip buttons on screen and swipe automatically while you watch.",
        "Independent utility" to "Project Chero is not affiliated with TikTok. You stay in control and can pause or turn it off anytime."
    )

    val termsSections: List<LegalSection> = listOf(
        LegalSection(
            heading = "1. Acceptance of Terms",
            body = "By checking the consent box and using Chero (Project Chero), you agree to these Terms of Service and our Privacy Policy. If you do not agree, do not use the app."
        ),
        LegalSection(
            heading = "2. What Chero Does",
            body = "Chero is a personal hands-free Android utility designed to detect ad countdowns, ad badges, and skip controls while you watch short-form videos, then automatically tap skip or swipe to the next video."
        ),
        LegalSection(
            heading = "3. Accessibility Service and Device Control",
            body = "Chero requires you to manually enable Android Accessibility permission in your phone settings. While active, Chero reads on-screen text and layout labels in your selected target apps (TikTok by default, or other apps only if you turn on Work in other apps too) and dispatches swipe or tap gestures on your behalf. You can pause or disable the service at any time from Chero or Android Settings."
        ),
        LegalSection(
            heading = "4. Independent Utility and Third-Party Apps",
            body = "Project Chero is an independent tool and is not affiliated with, sponsored by, or endorsed by TikTok, ByteDance, or any other third-party app. You are responsible for ensuring your use of Chero complies with the terms and rules of any third-party app you use it with."
        ),
        LegalSection(
            heading = "5. No Warranty and Limitation of Liability",
            body = "Chero is provided on an \"as is\" and \"as available\" basis without warranties of any kind. Third-party apps change their layouts frequently, so ad detection or auto-swiping may occasionally miss an ad or swipe unexpectedly. To the fullest extent permitted by law, Project Chero is not liable for any indirect or incidental damages resulting from your use of the app."
        ),
        LegalSection(
            heading = "6. Updates to These Terms",
            body = "We may update these Terms of Service as Chero evolves. If a future update makes material changes, Chero will ask you to review and accept the updated terms before continuing."
        )
    )

    val privacySections: List<LegalSection> = listOf(
        LegalSection(
            heading = "1. Local-Only by Design",
            body = "Chero is built to work entirely offline on your device. The app does not request Android internet permission, does not create user accounts, does not run analytics or ad SDKs, and does not transmit any personal or screen data to external servers."
        ),
        LegalSection(
            heading = "2. On-Screen Text via Accessibility Service",
            body = "When you enable Chero's Accessibility Service, Android allows Chero to inspect visible text labels and clickable buttons in TikTok (or other apps only if you explicitly enable Work in other apps too). This information is checked in real time solely to recognize ad countdowns, ad badges, and Skip or Close buttons."
        ),
        LegalSection(
            heading = "3. On-Device OCR Fallback (Android 11+)",
            body = "When on-device text recognition is enabled, Chero may take temporary in-memory screen snapshots during active monitoring and scan them locally using Google ML Kit Text Recognition on your phone. Snapshots are discarded immediately after scanning and are never saved to storage or shared."
        ),
        LegalSection(
            heading = "4. What Is Stored on Your Phone",
            body = "Chero saves your preferences (such as timing delays, toggle states, floating button position, custom keyword rules, local swipe counts, and your legal consent record) locally in Android app storage (SharedPreferences). Recent captured screen words and activity log entries stay in temporary memory only and clear when the app process stops."
        ),
        LegalSection(
            heading = "5. Data Sharing",
            body = "Project Chero does not sell, rent, upload, or share any user data with third parties. Nothing leaves your device."
        ),
        LegalSection(
            heading = "6. Your Control and Deletion",
            body = "You can disable Accessibility access at any time in Android Settings, clear activity logs inside the app, restore default settings, or uninstall Chero to remove all locally stored app data."
        )
    )
}

@Composable
fun LegalDocumentRow(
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
                fontWeight = FontWeight.SemiBold,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalDocumentSheet(
    initialDocument: LegalDocumentType,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedDocIndex by rememberSaveable(initialDocument) {
        mutableIntStateOf(if (initialDocument == LegalDocumentType.TERMS) 0 else 1)
    }
    val scrollState = rememberScrollState()

    LaunchedEffect(selectedDocIndex) {
        scrollState.scrollTo(0)
    }

    val activeDoc = if (selectedDocIndex == 0) LegalDocumentType.TERMS else LegalDocumentType.PRIVACY
    val sections = if (activeDoc == LegalDocumentType.TERMS) {
        LegalContent.termsSections
    } else {
        LegalContent.privacySections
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
                        text = activeDoc.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = CheroInkPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = LegalContent.POLICY_LABEL,
                        style = MaterialTheme.typography.bodySmall,
                        color = CheroInkMuted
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

            CheroSegmentedControl(
                options = listOf(LegalDocumentType.TERMS.title, LegalDocumentType.PRIVACY.title),
                selectedIndex = selectedDocIndex,
                onSelect = { selectedDocIndex = it },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                sections.forEachIndexed { index, section ->
                    if (index > 0) {
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                    Text(
                        text = section.heading,
                        style = MaterialTheme.typography.titleMedium,
                        color = CheroInkPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = section.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CheroInkSecondary
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            HorizontalDivider(thickness = 1.dp, color = CheroOutline)

            CheroPrimaryButton(
                text = "Close",
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            )
        }
    }
}
