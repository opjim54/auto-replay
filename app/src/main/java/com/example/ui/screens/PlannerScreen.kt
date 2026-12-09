package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.CustomAlarmEntity
import com.example.data.local.ScheduledSmsEntity
import com.example.device.DeviceGuardSnapshot
import com.example.service.BuiltinAlarmTone
import com.example.ui.i18n.tr
import com.example.ui.i18n.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerScreen(
    scheduledSms: List<ScheduledSmsEntity>,
    alarms: List<CustomAlarmEntity>,
    onlineTones: List<BuiltinAlarmTone>,
    downloadingTone: Boolean,
    alarmBanner: String?,
    guardSnapshot: DeviceGuardSnapshot,
    onRefreshGuard: () -> Unit,
    onScheduleSms: (recipient: String, pkg: String, label: String, message: String, scheduledAtMillis: Long) -> Unit,
    onSendSmsNow: (ScheduledSmsEntity) -> Unit,
    onDeleteSms: (Long) -> Unit,
    onDismissAlarmBanner: () -> Unit,
    onScheduleAlarm: (
        topic: String,
        notes: String,
        triggerAtMillis: Long,
        repeatDaily: Boolean,
        soundType: String,
        soundName: String,
        soundUriOrKey: String,
        speakTopicTts: Boolean
    ) -> Unit,
    onToggleAlarmEnabled: (CustomAlarmEntity, Boolean) -> Unit,
    onRingAlarmNow: (CustomAlarmEntity) -> Unit,
    onDeleteAlarm: (Long) -> Unit,
    onDownloadOnlineTone: (url: String, name: String, onSuccess: (BuiltinAlarmTone) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        tr("Pending SMS", "পেন্ডিং SMS") + " (${scheduledSms.count { it.status == "PENDING" }})",
        tr("Alarms", "অ্যালার্ম") + " (${alarms.count { it.isEnabled }})"
    )

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = selectedSubTab == idx,
                        onClick = { selectedSubTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                        modifier = Modifier.testTag(if (idx == 0) "planner_tab_sms" else "planner_tab_alarms")
                    ) {
                        Text(label)
                    }
                }
            }

            if (selectedSubTab == 0) {
                PendingSmsTab(
                    scheduledSms = scheduledSms,
                    guardSnapshot = guardSnapshot,
                    onScheduleSms = onScheduleSms,
                    onSendNow = onSendSmsNow,
                    onDeleteSms = onDeleteSms,
                    onRefreshGuard = onRefreshGuard,
                    modifier = Modifier.weight(1f)
                )
            } else {
                AlarmsTab(
                    alarms = alarms,
                    onlineTones = onlineTones,
                    downloadingTone = downloadingTone,
                    alarmBanner = alarmBanner,
                    guardSnapshot = guardSnapshot,
                    onDismissBanner = onDismissAlarmBanner,
                    onScheduleAlarm = onScheduleAlarm,
                    onToggleAlarmEnabled = onToggleAlarmEnabled,
                    onRingNow = onRingAlarmNow,
                    onDeleteAlarm = onDeleteAlarm,
                    onDownloadOnlineTone = onDownloadOnlineTone,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
