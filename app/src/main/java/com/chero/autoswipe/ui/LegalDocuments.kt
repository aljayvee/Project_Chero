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
import com.chero.autoswipe.ui.theme.cheroSemanticColors

enum class LegalDocumentType(val title: String) {
    TERMS("Terms of Service"),
    PRIVACY("Privacy Policy")
}

data class LegalSection(
    val heading: String,
    val body: String
)

object LegalContent {
    const val EFFECTIVE_DATE = "December 8, 2026"
    const val DEVELOPER_NAME = "Aljayvee Versola"
    const val DEVELOPER_EMAIL = "aljayveeversola@gmail.com"
    const val POLICY_LABEL =
        "Project Chero · Policy v${CheroRepository.CURRENT_LEGAL_VERSION} · Effective $EFFECTIVE_DATE"

    val summaryPoints: List<Pair<String, String>> = listOf(
        "Your screen stays on your phone" to "No account, no Chero servers, no ads, and no tracking. Screen text, snapshots, and optional camera gestures are checked on your device and never uploaded by Chero.",
        "Accessibility, used only for watching" to "Chero reads the screen only in the apps you pick, to spot ads, timers, Skip buttons, and episode ends, then swipes or taps for you.",
        "Independent and in your control" to "Chero is not affiliated with TikTok or any other app. You can pause it, change target apps, or turn it off anytime."
    )

    val termsSections: List<LegalSection> = listOf(
        LegalSection(
            heading = "1. Acceptance of Terms",
            body = "These Terms of Service (\"Terms\") govern your use of Chero, the Android app published as Project Chero (\"Chero\", \"we\", \"us\"). By checking the consent box and using Chero, you agree to these Terms and to the Privacy Policy, which forms part of them. If you do not agree, do not use Chero and uninstall it."
        ),
        LegalSection(
            heading = "2. Who Can Use Chero",
            body = "You must be at least 13 years old, and old enough to use every third-party app you use Chero with. If you are under the age of majority where you live, a parent or guardian must review and agree to these Terms for you. Chero is meant for personal, non-commercial use on a device you own or are allowed to control."
        ),
        LegalSection(
            heading = "3. What Chero Does",
            body = "Chero is a hands-free viewing helper for short-video and drama apps. Depending on the mode and options you choose, it can:\n\n" +
                "• Ads only: detect ad countdowns, ad labels, and Skip or Close buttons, then tap Skip or swipe to the next video.\n" +
                "• Ads + Episodes: also move to the next episode when a drama episode finishes, loops, or shows a Next Episode button.\n" +
                "• Fixed timer: swipe up automatically on a time interval you set.\n\n" +
                "Optional extras include a floating button, a Quick Settings tile, a sleep timer, hand-wave control, temporary ad muting, and on-screen timer reading. Features may vary by Android version and device."
        ),
        LegalSection(
            heading = "4. Accessibility Service and Device Control",
            body = "Chero only works after you manually turn on its Accessibility Service in Android Settings. While it is on and monitoring, Chero reads on-screen text and layout information in your selected target apps (TikTok by default, or any app if you turn on Work in other apps too) and performs swipe and tap gestures on your behalf.\n\n" +
                "When you turn on the related options, Chero can also temporarily mute media audio, vibrate or play a sound when it skips, keep the screen on, show a floating button over other apps, and lock the screen when the sleep timer ends. You can pause Chero from the app, the floating button, or the Quick Settings tile, and you can turn the service off at any time in Android Settings."
        ),
        LegalSection(
            heading = "5. Your Responsibilities",
            body = "You agree to use Chero lawfully and responsibly. In particular, you agree not to use Chero to:\n\n" +
                "• break the terms, rules, or community guidelines of any third-party app or service;\n" +
                "• artificially inflate views, watch time, likes, or other engagement, or otherwise manipulate a platform's metrics, rankings, or payouts;\n" +
                "• get around paywalls, subscriptions, copy protection, or other access controls;\n" +
                "• control a device or account that does not belong to you without permission; or\n" +
                "• do anything that is unsafe, such as watching while driving.\n\n" +
                "You are responsible for the settings you choose, the target apps you select, and the word rules you add or import."
        ),
        LegalSection(
            heading = "6. Third-Party Apps and Trademarks",
            body = "Project Chero is an independent tool. It is not affiliated with, sponsored by, or endorsed by TikTok, ByteDance, Google, YouTube, Meta, or any other app or company named in Chero. All product names, logos, and trademarks belong to their owners and are used only to identify the apps Chero can work with.\n\n" +
                "Third-party apps have their own terms, and some may restrict automated interaction. Their owners may change or remove features, ads, or layouts at any time, which can stop Chero from working. Any action a third-party service takes on your account is between you and that service; we are not responsible for it."
        ),
        LegalSection(
            heading = "7. Your Rules and Backup Files",
            body = "Chero lets you add, edit, import, and export word rules (such as Skip button names, ad labels, episode end cues, and never-skip words) and per-app settings. These rules belong to you and stay on your device unless you export them. Only import rule files from sources you trust, because imported rules change what Chero taps and swipes. Chero checks imported files for the correct format but cannot guarantee that rules written by others behave as described."
        ),
        LegalSection(
            heading = "8. License",
            body = "Subject to these Terms, we grant you a personal, limited, non-exclusive, non-transferable, revocable license to install and use Chero on devices you own or control. You may not sell, rent, or sublicense Chero, distribute modified copies under the Chero or Project Chero name, or remove any notices from the app, except where the law allows it."
        ),
        LegalSection(
            heading = "9. Detection Limits",
            body = "Chero recognizes ads and episode ends by reading text, buttons, and, if you enable it, the picture on screen. Apps change their layouts and wording often, so Chero may sometimes miss an ad, skip a video you wanted to watch, tap the wrong control, or stop working in a particular app until its rules are updated. Use Never-skip words, Undo, Pause while interacting, and the floating button to stay in control, and keep an eye on Chero when it matters to you."
        ),
        LegalSection(
            heading = "10. Battery, Performance, and Device Settings",
            body = "Monitoring, screen reading, keep screen on, and visual detection use extra battery and processing power. Chero adjusts how often it scans on low-memory devices, but performance depends on your phone. Muting is temporary: Chero only unmutes audio it muted itself and restores it when an ad ends or monitoring stops, but you should check your volume if Chero is stopped unexpectedly, for example by the system or a crash."
        ),
        LegalSection(
            heading = "11. No Warranty",
            body = "Chero is provided free of charge on an \"as is\" and \"as available\" basis. To the fullest extent permitted by law, we disclaim all warranties, express or implied, including warranties of merchantability, fitness for a particular purpose, accuracy, and non-infringement. We do not promise that Chero will be uninterrupted, error-free, compatible with every app or device, or that it will detect every ad or episode end."
        ),
        LegalSection(
            heading = "12. Limitation of Liability",
            body = "To the fullest extent permitted by law, Project Chero and its developers will not be liable for any indirect, incidental, special, consequential, or punitive damages, or for any loss of data, content, account access, or enjoyment, arising from your use of or inability to use Chero, including actions taken by third-party apps on your account. Where liability cannot be excluded, it is limited to the amount you paid for Chero, if any. Nothing in these Terms limits liability that cannot be limited under applicable law."
        ),
        LegalSection(
            heading = "13. Stopping Use",
            body = "You can stop using Chero at any time by turning off its Accessibility Service and uninstalling the app. We may stop offering, updating, or supporting Chero, or end your license if you seriously break these Terms. Sections that by their nature should continue (such as Sections 6, 11, 12, and 15) continue to apply after you stop using Chero."
        ),
        LegalSection(
            heading = "14. Changes to Chero and These Terms",
            body = "We may change Chero's features and update these Terms as the app evolves. The version and effective date are shown at the top of this page. If an update makes material changes, Chero will ask you to review and accept the new Terms before you can keep using it. If you do not accept them, stop using Chero and uninstall it."
        ),
        LegalSection(
            heading = "15. General",
            body = "These Terms and the Privacy Policy are the entire agreement between you and us about Chero. If any part of these Terms is found unenforceable, the rest stays in effect. Our not enforcing a part of these Terms is not a waiver of it. You may not transfer your rights under these Terms. Nothing in these Terms affects consumer rights that the laws of the country where you live do not allow to be changed by contract."
        ),
        LegalSection(
            heading = "16. Contact",
            body = "Chero is developed by $DEVELOPER_NAME. If you have questions about these Terms, email $DEVELOPER_EMAIL."
        )
    )

    val privacySections: List<LegalSection> = listOf(
        LegalSection(
            heading = "1. Our Approach",
            body = "Chero is built to do its job on your phone. It has no user accounts, no Chero servers, no advertising, and no analytics or tracking SDKs. Chero's own code does not upload your screen content, settings, or activity anywhere. This policy explains what Chero reads, what it keeps on your device, and the few cases where data can leave your phone through features you choose to use."
        ),
        LegalSection(
            heading = "2. Screen Content Read Through Accessibility",
            body = "When you turn on Chero's Accessibility Service, Android lets Chero see the text, button labels, content descriptions, view IDs, and app package name of what is on screen. Android sends some of these events from every app; Chero ignores anything outside your selected target apps (TikTok by default, or other apps only if you turn on Work in other apps too).\n\n" +
                "In target apps, Chero checks this information in real time only to recognize ad countdowns, ad labels, Skip or Close buttons, episode end cues, your never-skip words, and whether you are typing or reading comments. It is never used for advertising, profiling, or any other purpose, and Chero is not designed to collect what you type."
        ),
        LegalSection(
            heading = "3. Screen Snapshots (Android 11 and Newer)",
            body = "Two optional features take short-lived screen snapshots while Chero is monitoring a target app:\n\n" +
                "• Read timer on video: scans a snapshot with on-device text recognition to find ad timers drawn inside the video.\n" +
                "• Visual loop & freeze backup: shrinks the middle of the video to a tiny grayscale fingerprint (24 × 36 pixels) to notice when an episode loops or freezes.\n\n" +
                "Snapshots and fingerprints exist only in memory, are discarded right after each check, and are never saved to storage, shared, or uploaded by Chero. Both features are off unless you turn them on, and you can turn them off at any time."
        ),
        LegalSection(
            heading = "4. Google ML Kit and MediaPipe",
            body = "Chero uses Google libraries whose models are bundled inside the app and run entirely on your phone: ML Kit Text Recognition for on-screen timer reading, ML Kit Face Detection for head motion, and MediaPipe for hand gestures.\n\n" +
                "Chero has no Internet permission. ML Kit normally includes a component that sends Google limited technical diagnostics (such as device model, app version, and error codes), and that component asks for Internet access. Chero removes that permission, so Android blocks Chero, and every library inside it, from connecting to the internet. Nothing these libraries see or produce can leave your phone.\n\n" +
                "Chero still has Android's network state permission, because ML Kit checks whether the phone is online. That permission only reports whether a connection exists. It cannot send or receive data."
        ),
        LegalSection(
            heading = "5. Sensors, Audio, and Other Phone Features",
            body = "• Wave hand to swipe: when enabled, Chero listens to the proximity sensor and ambient light sensor only while the screen is on and you are in a target app (or while you use the wave sensor test). It reads near, far, and light-shadow changes to detect a wave or hold and does not store them.\n" +
                "• Mute video ads: Chero checks whether media is playing and whether media audio is already muted, mutes it during an ad, and restores it afterward. It never unmutes audio you muted yourself.\n" +
                "• Installed apps: Chero checks which supported video apps and launcher apps are installed so you can pick target apps and open them from Chero. This list is not stored beyond your selected target apps.\n" +
                "• Vibration, sound, keep screen on, floating button, Quick Settings tile, and screen lock are used only when you turn them on.\n\n" +
                "Front camera (optional): three features use the front camera, and only after you turn them on and allow Android's Camera permission:\n\n" +
                "• Hand gestures: recognizes hand poses with Google MediaPipe's gesture model, which runs entirely on your phone. By default the camera turns on for about 8 seconds only when you wake it (with a pass over the top of the phone or the floating button), and each gesture you make keeps it on a little longer, up to 10 seconds. If you turn off on-demand wake, the camera stays on while the screen is on and you are in a target app.\n" +
                "• Head motion: detects head turns, nods, and tilts with Google ML Kit Face Detection, which runs entirely on your phone, while the screen is on and you are in a target app.\n" +
                "• Front camera wave mode: compares tiny 24 × 32 grayscale samples to notice a hand wave up or down, while the screen is on and you are in a target app.\n\n" +
                "Camera frames are checked in memory and discarded right away. Chero never records, saves, shares, or uploads photos or video. The live camera preview in the hand-gesture setup screen is shown only on your screen and is not saved. Android shows its camera indicator whenever the camera is on, and you can remove the Camera permission at any time in Android Settings.\n\n" +
                "Chero does not access your location, contacts, microphone, photos, files (other than backup files you pick), or advertising ID, and it uses the camera only for the optional features above."
        ),
        LegalSection(
            heading = "6. What Is Stored on Your Phone",
            body = "Chero keeps the following in its private app storage, which other apps cannot read:\n\n" +
                "• Settings: mode, timing and swipe options, feature toggles, target apps, floating button position, per-app actions, and sleep timer end time.\n" +
                "• Your word rules: ad words, Skip button names, episode end cues, never-skip words, and per-app rules.\n" +
                "• Skip statistics: total skips, today's skips, daily counts for the last 7 days, and counts by type of skip.\n" +
                "• Recent activity: up to 60 log entries (for example, skips, rule changes, and apps opened from Chero). Entries older than 7 days are removed.\n" +
                "• Consent record: the policy version you accepted and when, and whether you finished the welcome tour.\n" +
                "• Custom hand poses: if you record one, its name, the action you chose, and 10 numbers describing the shape of your hand. No photo of your hand is saved. Custom hand poses are excluded from Android device backup.\n" +
                "• Hand gesture stats: for each time the hand-gesture camera runs, when it ended and counts only (gestures triggered, camera frames with and without a hand, why hands did not count, and how long frames took). No pictures or hand shapes. Up to 100 sessions from the last 7 days, excluded from Android device backup. Copy in the Activity tab puts these counts on your clipboard so you can send them yourself.\n\n" +
                "Recently captured screen words (up to 40, shown in Teach Chero a new ad) are kept in memory only and clear when the app process stops."
        ),
        LegalSection(
            heading = "7. Android Device Backup",
            body = "Chero allows Android's built-in backup. If you have turned on device backup (for example Google One backup or your phone maker's backup or transfer tool), Android may include Chero's settings, word rules, skip statistics, and consent record in your device backup and restore them on a new phone. This is handled by Android and your backup provider under their terms, not by Chero. The recent activity log is stored in a location excluded from backup. You can turn off backup in Android Settings."
        ),
        LegalSection(
            heading = "8. Rule Backup Files",
            body = "When you tap to export, Chero creates a JSON file containing only your word rules and per-app rules. It does not include your activity log, statistics, or screen content. You choose where the file is saved using Android's file picker. If you save it to a cloud folder or share it, that service's privacy terms apply. When you import, Chero reads only the file you choose."
        ),
        LegalSection(
            heading = "9. Data Sharing and Sale",
            body = "Project Chero does not sell, rent, or trade your data, and does not share it with advertisers or data brokers. We do not receive your data at all. Data can leave your phone only in the ways described above: Android device backup if you turned it on, and backup files you export yourself."
        ),
        LegalSection(
            heading = "10. How Long Data Is Kept",
            body = "Snapshots and camera frames are discarded immediately. Custom hand poses stay until you delete them. Captured screen words clear when the app process stops. Activity log entries are kept for up to 7 days (60 entries at most) or until you clear the log. Hand gesture stats are kept for up to 7 days (100 sessions at most) or until you clear them. Settings, rules, statistics, and your consent record stay until you change them, clear Chero's storage, or uninstall Chero. Copies in your device backup or exported files follow the rules of wherever they are stored."
        ),
        LegalSection(
            heading = "11. Your Choices and Controls",
            body = "• Pause Chero anytime from the app, floating button, or Quick Settings tile.\n" +
                "• Turn individual features on or off, and choose exactly which apps Chero works in.\n" +
                "• Clear the activity log and restore default settings inside Chero.\n" +
                "• Turn off Chero's Accessibility access in Android Settings.\n" +
                "• Turn off hand gestures, head motion, and front camera wave mode inside Chero, or remove Chero's Camera permission in Android Settings.\n" +
                "• Delete all of Chero's stored data in Android Settings > Apps > Chero > Storage > Clear storage, or by uninstalling Chero."
        ),
        LegalSection(
            heading = "12. Security",
            body = "Chero's data is stored in Android's private app storage, which is protected by the Android app sandbox. Because we run no servers, there is no Chero account or online database that could be breached. Your data is only as safe as your phone, so use a screen lock and keep Android updated. Exported backup files are plain, unencrypted text."
        ),
        LegalSection(
            heading = "13. Children",
            body = "Chero is not directed to children under 13. Chero does not knowingly collect personal information from anyone, and we do not receive any data from users of any age."
        ),
        LegalSection(
            heading = "14. Your Privacy Rights",
            body = "Depending on where you live, laws such as the GDPR, UK GDPR, or CCPA may give you rights to access, correct, delete, or object to the use of your personal data. Because Chero keeps your data only on your device and we cannot access it, you can use these rights directly with the controls in Section 11. For data held in your device backup, contact your backup provider."
        ),
        LegalSection(
            heading = "15. Changes to This Policy",
            body = "We may update this Privacy Policy when Chero's features change. The version and effective date are shown at the top of this page. If an update makes material changes to how Chero handles data, Chero will ask you to review and accept the updated policy before you continue."
        ),
        LegalSection(
            heading = "16. Contact",
            body = "Chero is developed by $DEVELOPER_NAME. If you have questions about this Privacy Policy or how Chero handles your data, email $DEVELOPER_EMAIL."
        )
    )
}

/** Renders legal sections as heading + body pairs; place inside a vertical Column. */
@Composable
fun LegalSectionsList(sections: List<LegalSection>) {
    val scheme = MaterialTheme.colorScheme
    sections.forEachIndexed { index, section ->
        if (index > 0) {
            Spacer(modifier = Modifier.height(20.dp))
        }
        Text(
            text = section.heading,
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = section.body,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
    }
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
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_lucide_arrow_right),
            contentDescription = "Open $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val scheme = MaterialTheme.colorScheme
    val semantic = MaterialTheme.cheroSemanticColors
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
                        text = activeDoc.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = LegalContent.POLICY_LABEL,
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

            CheroSegmentedControl(
                options = listOf(LegalDocumentType.TERMS.title, LegalDocumentType.PRIVACY.title),
                selectedIndex = selectedDocIndex,
                onSelect = { selectedDocIndex = it },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                LegalSectionsList(sections = sections)
                Spacer(modifier = Modifier.height(12.dp))
            }

            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)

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
