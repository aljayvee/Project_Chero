package com.chero.autoswipe.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.chero.autoswipe.R

/** Width of the settings menu when it stays open beside a settings page on wide screens. */
val SettingsSidebarPermanentWidth = 288.dp
private val DrawerMaxWidth = 304.dp

/**
 * The settings menu as a drawer that slides in from the left over the whole app, header
 * included. [availableWidth] is the window width, so the drawer never covers more than 85% of it.
 */
@Composable
fun SettingsMenuDrawerSheet(
    activeCategory: SettingsCategory?,
    menuInfo: SettingsMenuInfo,
    availableWidth: Dp,
    onSelectCategory: (SettingsCategory) -> Unit,
    onSelectSection: (category: SettingsCategory, sectionIndex: Int) -> Unit,
    onOpenTargetApps: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    ModalDrawerSheet(
        drawerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
        drawerContainerColor = scheme.surface,
        drawerContentColor = scheme.onSurface,
        drawerTonalElevation = 0.dp,
        windowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Start),
        modifier = Modifier.width(min(DrawerMaxWidth, availableWidth * 0.85f))
    ) {
        SettingsSidebar(
            activeCategory = activeCategory,
            menuInfo = menuInfo,
            onSelectCategory = onSelectCategory,
            onSelectSection = onSelectSection,
            onOpenTargetApps = onOpenTargetApps,
            contentPadding = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).asPaddingValues(),
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Header of a settings sub-screen. It takes the place of the "Chero" header: a back arrow, then
 * the group and page name. On phones ([onOpenMenu] set) the name has a ⌄ and reopens the menu.
 */
@Composable
fun SettingsSubScreenTopBar(
    category: SettingsCategory,
    onBack: () -> Unit,
    onOpenMenu: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_arrow_left),
                        contentDescription = "Back",
                        tint = scheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                // On phones the title is a switcher: tapping it (or its ⌄) reopens the settings
                // menu to move to another page, so the back arrow keeps the left corner to itself.
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(ControlCornerShape)
                        .then(
                            if (onOpenMenu != null) {
                                Modifier.clickable(
                                    role = Role.Button,
                                    onClickLabel = "Open settings menu",
                                    onClick = onOpenMenu
                                )
                            } else {
                                Modifier
                            }
                        )
                        .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Text(
                        text = category.group.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = category.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .semantics { heading() }
                        )
                        if (onOpenMenu != null) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_chevron_down),
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
        }
    }
}
/**
 * The hierarchy itself: groups, then pages (with their current state), then each page's
 * sections. [activeCategory] is the open settings page, or null while a main tab is showing.
 */
@Composable
fun SettingsSidebar(
    activeCategory: SettingsCategory?,
    menuInfo: SettingsMenuInfo,
    onSelectCategory: (SettingsCategory) -> Unit,
    onSelectSection: (SettingsCategory, Int) -> Unit,
    onOpenTargetApps: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues()
) {
    val scheme = MaterialTheme.colorScheme
    // Pages whose sections are listed; the open page is always added when it changes.
    var expandedNames by rememberSaveable { mutableStateOf(listOfNotNull(activeCategory?.name)) }
    LaunchedEffect(activeCategory) {
        if (activeCategory != null && activeCategory.name !in expandedNames) {
            expandedNames = expandedNames + activeCategory.name
        }
    }

    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        item(key = "sidebar_title") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface,
                modifier = Modifier
                    .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp)
                    .semantics { heading() }
            )
        }

        SettingsGroup.entries.forEach { group ->
            item(key = "group_${group.name}") {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 6.dp)
                        .semantics { heading() }
                )
            }

            if (group == SettingsGroup.WATCHING) {
                item(key = "target_apps") {
                    SidebarPageRow(
                        iconRes = R.drawable.ic_lucide_smartphone,
                        title = "Target apps",
                        subtitle = menuInfo.targetAppsSummary,
                        selected = false,
                        expanded = null,
                        onClick = onOpenTargetApps,
                        onToggleExpanded = {}
                    )
                }
            }

            SettingsCategory.entries.filter { it.group == group }.forEach { category ->
                val expanded = category.name in expandedNames
                item(key = "page_${category.name}") {
                    SidebarPageRow(
                        iconRes = category.iconRes,
                        title = category.title,
                        subtitle = menuInfo.categorySummaries[category].orEmpty(),
                        selected = category == activeCategory,
                        expanded = expanded,
                        onClick = { onSelectCategory(category) },
                        onToggleExpanded = {
                            expandedNames = if (expanded) {
                                expandedNames - category.name
                            } else {
                                expandedNames + category.name
                            }
                        }
                    )
                }
                if (expanded) {
                    itemsIndexed(
                        items = category.sections,
                        key = { index, _ -> "section_${category.name}_$index" }
                    ) { index, section ->
                        SidebarSectionRow(
                            title = section,
                            isLast = index == category.sections.lastIndex,
                            onClick = { onSelectSection(category, index) }
                        )
                    }
                }
            }
        }

        item(key = "sidebar_bottom_space") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * A page in the sidebar. Tapping the row opens the page; the chevron (when [expanded] is not
 * null) shows or hides the page's sections without leaving the current page.
 */
@Composable
private fun SidebarPageRow(
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String,
    selected: Boolean,
    expanded: Boolean?,
    onClick: () -> Unit,
    onToggleExpanded: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val contentColor = if (selected) scheme.onSecondaryContainer else scheme.onSurface
    val subtitleColor = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 1.dp)
            .clip(ControlCornerShape)
            .background(if (selected) scheme.secondaryContainer else scheme.surface)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 56.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (expanded != null) {
            IconButton(onClick = onToggleExpanded) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_chevron_down),
                    contentDescription = if (expanded) "Hide $title sections" else "Show $title sections",
                    tint = subtitleColor,
                    modifier = Modifier
                        .size(18.dp)
                        // ⌄ shows the sections, ⌃ hides them; › is kept for "open"
                        .rotate(if (expanded) 180f else 0f)
                )
            }
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = subtitleColor,
                modifier = Modifier
                    .padding(horizontal = 15.dp)
                    .size(18.dp)
            )
        }
    }
}

/** A section under its page, indented with a guide line to show the hierarchy. */
@Composable
private fun SidebarSectionRow(
    title: String,
    isLast: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val guideColor = scheme.outlineVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 33.dp, end = 12.dp)
            // Guide line joining sections to their page, drawn at the row's full height so it
            // stays unbroken when a title wraps; the last section's line stops halfway down.
            .drawBehind {
                val x = 0.5.dp.toPx()
                drawLine(
                    color = guideColor,
                    start = Offset(x, 0f),
                    end = Offset(x, if (isLast) size.height / 2f else size.height),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .heightIn(min = 48.dp)
            .clip(ControlCornerShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 23.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 12.dp)
        )
    }
}
