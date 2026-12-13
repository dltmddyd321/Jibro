package com.windrr.jibrro.presentation.activity

import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import android.os.Build
import android.os.PowerManager
import android.net.Uri
import android.content.Intent
import android.app.NotificationManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.windrr.jibrro.data.model.Destination
import com.windrr.jibrro.data.model.SubwayStation
import com.windrr.jibrro.domain.commute.TransitMode
import com.windrr.jibrro.infrastructure.AlertFeature
import com.windrr.jibrro.presentation.commute.TransitIcon
import com.windrr.jibrro.presentation.component.AlarmPermissionModal
import com.windrr.jibrro.presentation.component.FeatureHeader
import com.windrr.jibrro.presentation.component.JibrroSubpage
import com.windrr.jibrro.presentation.component.rememberAlertPermissions
import kotlinx.coroutines.launch

@Composable
internal fun DestinationAlertScreen(
    stations: List<SubwayStation>,
    destination: Destination?,
    onSave: suspend (Destination?) -> Boolean,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val permissions = rememberAlertPermissions(AlertFeature.DESTINATION)
    var query by rememberSaveable { mutableStateOf("") }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    var requestingPermissions by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var confirmingReplace by remember { mutableStateOf<Destination?>(null) }
    val groups = remember(stations) { stations.groupBy { it.name } }
    val keyword = query.trim().removeSuffix("역").ifBlank { query.trim() }
    val matches = remember(groups, keyword) {
        groups.entries.filter { (name, values) ->
            name.contains(keyword, ignoreCase = true) ||
                values.any { it.station_nm_eng.orEmpty().contains(keyword, ignoreCase = true) }
        }
    }

    fun save(value: Destination?) {
        saving = true
        failed = false
        scope.launch {
            if (onSave(value)) onBack()
            else {
                saving = false
                failed = true
            }
        }
    }

    val selectedStation = selectedName?.let { groups[it]?.firstOrNull() }
    val pending = selectedStation?.let { Destination(it.bldn_id, it.name, it.lat, it.lng) }
    JibrroSubpage("목적지 알림", onBack) { innerPadding ->
        if (requestingPermissions) {
            AlarmPermissionModal(
                feature = AlertFeature.DESTINATION,
                onGranted = {
                    requestingPermissions = false
                    (pending ?: destination)?.let { save(it) }
                },
                onDismiss = { requestingPermissions = false }
            )
        }

        fun start(selected: Destination) {
            if (permissions.ready) save(selected) else requestingPermissions = true
        }
        confirmingReplace?.let { selected ->
            AlertDialog(
                onDismissRequest = { confirmingReplace = null },
                title = { Text("목적지를 바꿀까요?") },
                text = {
                    Text("이미 ${stationName(destination?.name.orEmpty())} 목적지 알림이 설정되어 있어요.\n취소하고 ${stationName(selected.name)}으로 새로 설정하시겠습니까?")
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmingReplace = null
                        start(selected)
                    }) { Text("새로 설정") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmingReplace = null }) { Text("취소") }
                }
            )
        }

        val colors = MaterialTheme.colorScheme
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().padding(innerPadding).imePadding()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    FeatureHeader("내릴 역을 골라요", "3정거장 전부터 알려주고,\n다음 역이 내릴 역이면 알람으로 깨워요.")
                }
                item { FullScreenAlarmHint() }
                item { BatteryUnrestrictedHint() }
                if (destination != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.outlineVariant)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                destination?.let {
                                    Text("현재 목적지", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                                    Text(it.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    if (!permissions.ready) {
                                        Text("권한을 허용하면 목적지 알림을 받을 수 있어요.", style = MaterialTheme.typography.bodySmall)
                                        TextButton(onClick = { requestingPermissions = true }, enabled = !saving) {
                                            Text("권한 설정")
                                        }
                                    }
                                    TextButton(onClick = { save(null) }, enabled = !saving) { Text("목적지 알림 끄기") }
                                }
                                if (failed) Text("목적지 설정을 저장하지 못했어요.", color = colors.error)
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true,
                        label = { Text("목적지 역 검색") }
                    )
                }
                if (matches.isEmpty()) item { Text("검색 결과가 없어요.", color = colors.onSurfaceVariant) }
                items(matches, key = { it.key }) { (name, values) ->
                    val line = values.flatMap { it.line.split('/') }.map(String::trim).distinct().joinToString(" / ")
                    val selected = (selectedName ?: destination?.name) == name
                    Surface(
                        shape = RoundedCornerShape(15.dp),
                        color = if (selected) colors.primaryContainer else colors.surface,
                        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = selected,
                                enabled = !saving,
                                role = Role.RadioButton,
                                onClick = {
                                    selectedName = name
                                    focus.clearFocus()
                                }
                            ).padding(horizontal = 13.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(shape = RoundedCornerShape(8.dp), color = colors.primaryContainer) {
                                Box(Modifier.size(33.dp), contentAlignment = Alignment.Center) {
                                    TransitIcon(TransitMode.SUBWAY, colors.onPrimaryContainer, Modifier.size(19.dp))
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(line, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            RadioButton(selected = selected, onClick = null)
                        }
                    }
                }
            }
            pending?.let { selected ->
                Surface(color = colors.surface, tonalElevation = 2.dp) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Button(
                            onClick = {
                                // Only one destination can be set; replacing it needs the rider's OK.
                                if (destination != null && destination.name != selected.name) confirmingReplace = selected
                                else start(selected)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !saving
                        ) { Text("${selected.name} 알림 시작") }
                        if (failed && destination == null) {
                            Text("목적지 설정을 저장하지 못했어요.", color = colors.error)
                        }
                    }
                }
            }
        }
    }
}

/** "모란" → "모란역"; always ends in 역, so "으로" reads naturally after it. */
private fun stationName(name: String) = if (name.endsWith("역")) name else "${name}역"

/**
 * Battery optimization can stop the tracking service on long rides (Samsung's "sleeping apps"
 * especially). Asks the rider to set the app's battery use to unrestricted.
 */
@Composable
private fun BatteryUnrestrictedHint() {
    val context = LocalContext.current
    var unrestricted by remember { mutableStateOf(true) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            unrestricted = context.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName)
        }
    }
    if (unrestricted) return
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("배터리 사용을 '제한 없음'으로 바꿔 주세요", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "오래 이동하는 동안 휴대폰이 배터리를 아끼려고 목적지 알림을 멈출 수 있어요. 앱 정보 → 배터리에서 '제한 없음'을 골라 주세요.",
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                )
            }) { Text("설정하러 가기") }
        }
    }
}

/** Android 14+ may block the lock-screen alarm screen; offer the setting when it does. */
@Composable
private fun FullScreenAlarmHint() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(true) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            allowed = context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        }
    }
    if (allowed) return
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("잠금화면 알람 화면이 꺼져 있어요", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "허용하면 내릴 역 직전에 잠금화면 위로 큰 알람 화면이 떠요. 허용하지 않아도 알람 소리와 진동은 울려요.",
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
                )
            }) { Text("허용하러 가기") }
        }
    }
}
