package com.aistra.hail.ui.about

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.R
import com.aistra.hail.app.AppUsageHistory
import com.aistra.hail.ui.main.MainFragment
import com.aistra.hail.ui.theme.AppTheme
import com.aistra.hail.utils.HPackages
import java.text.SimpleDateFormat
import java.util.Date

class UsageStatisticsFragment : MainFragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AppTheme {
                    UsageStatisticsScreen(AppUsageHistory.read())
                }
            }
        }

    @Composable
    private fun UsageStatisticsScreen(events: List<AppUsageHistory.Event>) {
        val stats = remember(events) {
            events.groupBy(AppUsageHistory.Event::packageName).values
                .map(::AppStats)
                .sortedByDescending { it.latestEvent }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = dimensionResource(R.dimen.padding_medium))
        ) {
            item {
                Spacer(modifier = Modifier.height(dimensionResource(R.dimen.padding_medium)))
                if (events.isNotEmpty()) {
                    Summary(events)
                    Spacer(modifier = Modifier.height(dimensionResource(R.dimen.padding_medium)))
                }
            }
            if (stats.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.usage_statistics_empty),
                        modifier = Modifier.fillMaxWidth().padding(vertical = dimensionResource(R.dimen.padding_large)),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                items(stats, key = { it.packageName }) { AppStatistics(it) }
                item { Spacer(modifier = Modifier.height(dimensionResource(R.dimen.padding_medium))) }
            }
        }
    }

    @Composable
    private fun Summary(events: List<AppUsageHistory.Event>) {
        val launches = events.count { it.action == AppUsageHistory.Action.LAUNCH }
        val freezes = events.count { it.action == AppUsageHistory.Action.FREEZE }
        val unfreezes = events.count { it.action == AppUsageHistory.Action.UNFREEZE }
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(dimensionResource(R.dimen.padding_medium)),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.padding_small))
            ) {
                Text(
                    text = stringResource(R.string.usage_statistics_total, events.size),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(stringResource(R.string.usage_statistics_launches, launches))
                Text(stringResource(R.string.usage_statistics_freezes, freezes))
                Text(stringResource(R.string.usage_statistics_unfreezes, unfreezes))
            }
        }
    }

    @Composable
    private fun AppStatistics(stats: AppStats) {
        val name = HPackages.getApplicationInfoOrNull(stats.packageName)?.loadLabel(app.packageManager)?.toString()
            ?: stats.packageName
        OutlinedCard(modifier = Modifier.fillMaxWidth().padding(bottom = dimensionResource(R.dimen.padding_medium))) {
            Column(
                modifier = Modifier.padding(dimensionResource(R.dimen.padding_medium)),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.padding_small))
            ) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(stats.packageName, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text(stringResource(R.string.usage_statistics_launches, stats.launches))
                Text(stringResource(R.string.usage_statistics_freezes, stats.freezes))
                Text(stringResource(R.string.usage_statistics_unfreezes, stats.unfreezes))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.usage_statistics_manual, stats.manual))
                    Text(stringResource(R.string.usage_statistics_auto, stats.auto))
                }
                Text(stringResource(R.string.usage_statistics_last_launch, formatTime(stats.lastLaunch)))
                Text(stringResource(R.string.usage_statistics_last_freeze, formatTime(stats.lastFreeze)))
                Text(stringResource(R.string.usage_statistics_last_unfreeze, formatTime(stats.lastUnfreeze)))
            }
        }
    }

    private class AppStats(events: List<AppUsageHistory.Event>) {
        val packageName = events.first().packageName
        val launches = events.count { it.action == AppUsageHistory.Action.LAUNCH }
        val freezes = events.count { it.action == AppUsageHistory.Action.FREEZE }
        val unfreezes = events.count { it.action == AppUsageHistory.Action.UNFREEZE }
        val manual = events.count {
            it.action != AppUsageHistory.Action.LAUNCH && it.method == AppUsageHistory.Method.MANUAL
        }
        val auto = events.count {
            it.action != AppUsageHistory.Action.LAUNCH && it.method == AppUsageHistory.Method.AUTO
        }
        val lastLaunch = events.filter { it.action == AppUsageHistory.Action.LAUNCH }.maxOfOrNull { it.timestamp }
        val lastFreeze = events.filter { it.action == AppUsageHistory.Action.FREEZE }.maxOfOrNull { it.timestamp }
        val lastUnfreeze = events.filter { it.action == AppUsageHistory.Action.UNFREEZE }.maxOfOrNull { it.timestamp }
        val latestEvent = events.maxOf { it.timestamp }
    }

    private fun formatTime(timestamp: Long?): String = timestamp?.let {
        SimpleDateFormat.getDateTimeInstance().format(Date(it))
    } ?: "-"
}
