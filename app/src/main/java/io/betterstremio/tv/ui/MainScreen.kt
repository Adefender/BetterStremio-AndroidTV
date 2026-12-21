package io.betterstremio.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState

private data class TabEntry(val tab: Tab, val label: String, val icon: ImageVector)

private val TABS = listOf(
    TabEntry(Tab.SEARCH, "Search", Icons.Outlined.Search),
    TabEntry(Tab.HOME, "Home", Icons.Outlined.Home),
    TabEntry(Tab.DISCOVER, "Discover", Icons.Outlined.Explore),
    TabEntry(Tab.LIBRARY, "Library", Icons.Outlined.VideoLibrary),
    TabEntry(Tab.CALENDAR, "Calendar", Icons.Outlined.CalendarMonth),
    TabEntry(Tab.ADDONS, "Addons", Icons.Outlined.Extension),
    TabEntry(Tab.SETTINGS, "Settings", Icons.Outlined.Settings),
)

/** The side rail and the page of the selected tab. */
@Composable
fun MainScreen(tab: Tab) = RailScaffold(tab) {
    when (tab) {
        Tab.HOME -> HomeScreen()
        Tab.SEARCH -> SearchScreen()
        Tab.DISCOVER -> DiscoverScreen()
        Tab.LIBRARY -> LibraryScreen()
        Tab.CALENDAR -> CalendarScreen()
        Tab.ADDONS -> AddonsScreen()
        Tab.SETTINGS -> SettingsScreen()
    }
}

/** The side rail next to [content]; [tab] is highlighted (null on pages outside the tabs). */
@Composable
fun RailScaffold(tab: Tab?, content: @Composable () -> Unit) {
    val nav = navigator()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val contentFocus = remember { FocusRequester() }
    val entryFocus = remember { FocusRequester() }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimBrush = Brush.horizontalGradient(listOf(Color(0xF00E0C14), Color(0xAA0E0C14), Color(0x660E0C14))),
        drawerContent = { value ->
            Column(
                Modifier
                    .fillMaxHeight()
                    .background(if (tab == null && value != DrawerValue.Open) Color.Transparent else Palette.background)
                    // Entering the rail lands on the current page's item.
                    .focusProperties { onEnter = { entryFocus.requestFocus() } }
                    .focusGroup()
                    .padding(horizontal = 10.dp, vertical = 16.dp),
            ) {
                Row(Modifier.padding(start = 6.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                    // The whole logo is the mark plus the name, at the same scale.
                    if (value == DrawerValue.Open) AppLogo(Modifier.width(147.dp)) else AppMark()
                }
                TABS.forEach { entry ->
                    RailItem(
                        entry,
                        current = entry.tab == tab,
                        open = value == DrawerValue.Open,
                        modifier = if (entry.tab == (tab ?: Tab.HOME)) Modifier.focusRequester(entryFocus) else Modifier,
                        onClick = {
                            if (entry.tab != tab) nav.openTab(entry.tab)
                            drawerState.setValue(DrawerValue.Closed)
                            runCatching { contentFocus.requestFocus() }
                        },
                    )
                }
            }
        },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = 72.dp)
                .focusRequester(contentFocus),
        ) {
            content()
        }
    }
    LaunchedEffect(tab) { if (tab != null) runCatching { contentFocus.requestFocus() } }
}

@Composable
private fun RailItem(entry: TabEntry, current: Boolean, open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .padding(vertical = 5.dp)
            .height(44.dp)
            .width(if (open) 165.dp else 50.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = if (current) Palette.accentSoft else Palette.text,
            focusedContainerColor = Color(0xFFE8E6F0),
            focusedContentColor = Color.Black,
        ),
    ) {
        Row(Modifier.fillMaxHeight().padding(start = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(entry.icon, contentDescription = entry.label, modifier = Modifier.size(24.dp))
            if (open) {
                Spacer(Modifier.width(14.dp))
                Text(entry.label, style = Type.label.copy(color = Color.Unspecified), maxLines = 1)
            }
        }
    }
}

/** The app's play mark. */
@Composable
fun AppMark(size: androidx.compose.ui.unit.Dp = 32.dp) {
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(io.betterstremio.tv.R.drawable.logo_mark), "Lumière", Modifier.size(size))
}

/** The mark with the name; its height follows from its width. */
@Composable
fun AppLogo(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(io.betterstremio.tv.R.drawable.logo_full), "Lumière", modifier,
        contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
    )
}

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Type.heroTitle.copy(fontSize = androidx.compose.ui.unit.TextUnit(24f, androidx.compose.ui.unit.TextUnitType.Sp)), modifier = modifier.height(36.dp))
}
