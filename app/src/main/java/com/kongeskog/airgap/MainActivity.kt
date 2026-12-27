package com.kongeskog.airgap

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.MilitaryTech
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.mudita.mmd.ThemeMMD
import com.mudita.mmd.components.nav_bar.NavigationBarItemMMD
import com.mudita.mmd.components.nav_bar.NavigationBarMMD
import com.mudita.mmd.components.text.TextMMD
import java.time.ZoneId

private data class AirgapTab(
    val title: String,
    val headerTitle: String,
    val icon: ImageVector,
)

private val TABS = listOf(
    AirgapTab("Today", "Airgap", Icons.Outlined.WifiOff),
    AirgapTab("History", "History", Icons.Outlined.BarChart),
    AirgapTab("Ranks", "Ranks", Icons.Outlined.MilitaryTech),
)

class MainActivity : ComponentActivity() {
    private var resumed by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AirgapStore.init(this)
        AirgapStore.refreshHardware(this)
        AirgapService.ensureRunning(this)
        setContent {
            ThemeMMD {
                CompositionLocalProvider(LocalResumed provides resumed) {
                    AirgapAppContent()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        AirgapStore.refreshHardware(this)
        AirgapService.ensureRunning(this)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
    }
}

@Composable
private fun AirgapAppContent() {
    val data by AirgapStore.data.collectAsState()
    val now by rememberAirgapClock(data.activeSession)
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSessions by rememberSaveable { mutableStateOf(false) }
    val sessionsListState = rememberLazyListState()
    val ranksListState = rememberLazyListState()

    val zone = ZoneId.systemDefault()
    val stats = remember(data, now, zone) {
        computeStats(data = data, nowMs = now, zone = zone)
    }

    BackHandler(enabled = showSessions) { showSessions = false }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (showSessions) {
            AppBar(title = "Sessions", onBack = { showSessions = false })
        } else {
            AppBar(TABS[selectedTab].headerTitle)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (showSessions) {
                SessionsScreen(
                    data = data,
                    stats = stats,
                    nowMs = now,
                    onDeleteSession = { id -> AirgapStore.deleteSession(id) },
                    listState = sessionsListState,
                )
            } else {
                when (selectedTab) {
                    0 -> TodayScreen(
                        data = data,
                        stats = stats,
                        nowMs = now,
                    )
                    1 -> HistoryScreen(
                        data = data,
                        stats = stats,
                        nowMs = now,
                        onOpenSessions = { showSessions = true },
                    )
                    else -> RanksScreen(
                        data = data,
                        stats = stats,
                        onSelectGoalMinutes = { mins -> AirgapStore.setDailyGoalMinutes(mins) },
                        listState = ranksListState,
                    )
                }
            }
        }

        NavigationBarMMD {
            TABS.forEachIndexed { index, tab ->
                NavigationBarItemMMD(
                    selected = !showSessions && index == selectedTab,
                    onClick = {
                        showSessions = false
                        selectedTab = index
                    },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { TextMMD(tab.title, maxLines = 1) },
                )
            }
        }
    }
}
