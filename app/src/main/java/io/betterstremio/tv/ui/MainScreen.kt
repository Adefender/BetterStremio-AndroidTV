package io.betterstremio.tv.ui

import androidx.compose.foundation.background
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.NavigationDrawerItemDefaults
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
fun MainScreen(tab: Tab) {
    val nav = navigator()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val stateHolder = rememberSaveableStateHolder()
    val contentFocus = remember { FocusRequester() }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimBrush = Brush.horizontalGradient(listOf(Color(0xF00E0C14), Color(0xAA0E0C14), Color(0x660E0C14))),
        drawerContent = { value ->
            Column(
                Modifier
                    .fillMaxHeight()
                    .background(if (value == DrawerValue.Open) Palette.background.copy(alpha = 0.0f) else Palette.background)
                    .padding(horizontal = 10.dp, vertical = 16.dp),
            ) {
                Row(Modifier.padding(start = 6.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppMark()
                    if (value == DrawerValue.Open) {
                        Spacer(Modifier.width(12.dp))
                        Text("BetterStremio", style = Type.rowTitle)
                    }
                }
                TABS.forEach { entry ->
                    NavigationDrawerItem(
                        selected = entry.tab == tab,
                        onClick = {
                            if (entry.tab != tab) nav.openTab(entry.tab)
                            drawerState.setValue(DrawerValue.Closed)
                            runCatching { contentFocus.requestFocus() }
                        },
                        leadingContent = {
                            Icon(entry.icon, contentDescription = null, tint = if (entry.tab == tab && value != DrawerValue.Open) Palette.accent else Color.Unspecified)
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = Color(0x33FFFFFF),
                            focusedContainerColor = Color(0xFFE8E6F0),
                            focusedContentColor = Color.Black,
                            pressedContainerColor = Color.White,
                            selectedContentColor = Palette.text,
                        ),
                        modifier = Modifier.padding(vertical = 3.dp),
                    ) { Text(entry.label) }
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
            stateHolder.SaveableStateProvider(tab.name) {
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
        }
    }
    LaunchedEffect(tab) { runCatching { contentFocus.requestFocus() } }
}

@Composable
fun AppMark(size: androidx.compose.ui.unit.Dp = 34.dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF8A6CFF), Color(0xFF5B3FD6)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(size * 0.65f))
    }
}

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Type.heroTitle.copy(fontSize = androidx.compose.ui.unit.TextUnit(24f, androidx.compose.ui.unit.TextUnitType.Sp)), modifier = modifier.height(36.dp))
}
