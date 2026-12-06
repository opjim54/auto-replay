package com.example.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.ActiveAlarmBus
import com.example.service.AlarmRingingService
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EchoPilotTheme
import com.example.ui.theme.EmeraldSignal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmRingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            km.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        enableEdgeToEdge()
        setContent {
            EchoPilotTheme(darkTheme = true) {
                val ringing by ActiveAlarmBus.ringing.collectAsStateWithLifecycle()

                LaunchedEffect(ringing.isRinging) {
                    if (!ringing.isRinging && ringing.alarmId == -1L) {
                        // Dismissed or stopped from notification
                        finish()
                    }
                }

                val pulseTransition = rememberInfiniteTransition(label = "alarm_pulse")
                val scale by pulseTransition.animateFloat(
                    initialValue = 0.94f,
                    targetValue = 1.12f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(650),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "pulse_scale"
                )

                val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.background,
                                    MaterialTheme.colorScheme.surface
                                )
                            )
                        )
                        .safeDrawingPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .scale(scale)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Alarm,
                                contentDescription = "Alarm Ringing",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(60.dp)
                            )
                        }

                        Text(
                            text = timeStr,
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = ringing.topic,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                if (ringing.notes.isNotBlank()) {
                                    Text(
                                        text = ringing.notes,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                Text(
                                    text = "Sound: ${ringing.soundName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldSignal
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    startService(
                                        Intent(this@AlarmRingActivity, AlarmRingingService::class.java).apply {
                                            action = AlarmRingingService.ACTION_SNOOZE
                                            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, 5)
                                        }
                                    )
                                    finish()
                                },
                                modifier = Modifier.weight(1f).height(54.dp).testTag("alarm_snooze_5m_btn")
                            ) {
                                Icon(Icons.Filled.Snooze, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Snooze 5m")
                            }
                            OutlinedButton(
                                onClick = {
                                    startService(
                                        Intent(this@AlarmRingActivity, AlarmRingingService::class.java).apply {
                                            action = AlarmRingingService.ACTION_SNOOZE
                                            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, 10)
                                        }
                                    )
                                    finish()
                                },
                                modifier = Modifier.weight(1f).height(54.dp).testTag("alarm_snooze_10m_btn")
                            ) {
                                Icon(Icons.Filled.Snooze, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Snooze 10m")
                            }
                        }

                        Button(
                            onClick = {
                                startService(
                                    Intent(this@AlarmRingActivity, AlarmRingingService::class.java).apply {
                                        action = AlarmRingingService.ACTION_DISMISS
                                    }
                                )
                                finish()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CoralAlert),
                            modifier = Modifier.fillMaxWidth().height(58.dp).testTag("alarm_dismiss_btn")
                        ) {
                            Icon(Icons.Filled.AlarmOff, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Dismiss Alarm", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}
