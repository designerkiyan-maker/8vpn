package ir.mrkiyan.eligius

import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.produceState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Newest-release direct download: GitHub serves the newest release's asset at this fixed URL. */
const val DOWNLOAD_URL = "https://wp.mrkiyan.ir/download"
const val RELEASES_URL = "https://github.com/designerkiyan-maker/8vpn/releases/latest"

/** Device-aware download page (GitHub Pages): detects the phone's ABI and serves the matching APK. */
const val PAGES_URL = "https://wp.mrkiyan.ir/download"

@Composable
fun LogsScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val logs by Engine.logs.collectAsStateWithLifecycle()
    val text = logs.joinToString("\n")
    Page(stringResource(R.string.logs), back, actions = {
        IconBtn(Ico.COPY, {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("eligius-log", text))
            Toast.makeText(ctx, R.string.copied, Toast.LENGTH_SHORT).show()
        })
        IconBtn(Ico.SHARE, {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            ctx.startActivity(Intent.createChooser(i, null))
        })
        IconBtn(Ico.TRASH, { Engine.logs.value = emptyList() }, tint = c.error)
    }) {
        if (logs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon8(Ico.LOGS, c.outline, 44.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.no_logs), color = c.onSurfaceVariant)
                }
            }
        } else {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(c.surfaceContainer)) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp)) {
                    items(logs.size) { i ->
                        LogLine(logs[logs.size - 1 - i])
                    }
                }
            }
        }
    }
}

@Composable
private fun LogLine(line: String) {
    val c = MaterialTheme.colorScheme
    val hasStamp = line.length > 9 && line[2] == ':' && line[5] == ':'
    val bad = line.contains("error", true) || line.contains("fail", true)
    val body = if (bad) c.error else c.onSurface
    val annotated = buildAnnotatedString {
        if (hasStamp) {
            withStyle(SpanStyle(color = c.onSurfaceVariant)) { append(line.substring(0, 8)) }
            withStyle(SpanStyle(color = body)) { append(line.substring(8)) }
        } else {
            withStyle(SpanStyle(color = body)) { append(line) }
        }
    }
    Text(annotated, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 16.sp, modifier = Modifier.padding(vertical = 3.dp))
}

@Composable
fun AccountScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var upd by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }

    var pendingUpdate by remember { mutableStateOf<Updater.Info?>(null) }
    // P9.2.1 (owner directive): logout asks first.
    var confirmLogout by remember { mutableStateOf(false) }
    val session by AuthStore.flow.collectAsStateWithLifecycle()
    val profile by AuthStore.profile.collectAsStateWithLifecycle()
    val usage by Engine.usage.collectAsStateWithLifecycle()
    val usageServer by AuthStore.usageServer.collectAsStateWithLifecycle()
    val totalRxLive by Engine.totalRx.collectAsStateWithLifecycle()
    val totalTxLive by Engine.totalTx.collectAsStateWithLifecycle()
    val st by Engine.status.collectAsStateWithLifecycle()
    val liveNow = st.phase == Phase.CONNECTED
    val liveDur = Engine.sessionStartWallMs?.let { System.currentTimeMillis() - it } ?: 0L
    LaunchedEffect(session?.token) { if (session?.token != null) AuthStore.fetchUsage() }
    // Lifetime is server-authoritative when available (survives updates/reinstalls);
    // local Engine.usage is the fallback for form-login sessions.
    val lRx = usageServer?.rxBytes ?: usage.rxBytes
    val lTx = usageServer?.txBytes ?: usage.txBytes
    val lDur = usageServer?.durationMs ?: usage.durationMs
    val lSessions = usageServer?.sessions ?: usage.sessions
    LaunchedEffect(session?.token) { if (session?.token != null) AuthStore.fetchProfile() }

    fun performUpdate(info: Updater.Info) {
        scope.launch {
            upd = UpdateState.Downloading(0)
            val file = File(ctx.cacheDir, "updates/eligius-update.apk")
            Updater.download(listOf(info.apkUrl, info.apkUrlFallback), file) { pct -> upd = UpdateState.Downloading(pct) }.fold(
                onSuccess = {
                    upd = UpdateState.Idle
                    if (!Updater.launchInstall(ctx, file)) upd = UpdateState.DownloadFailed
                },
                onFailure = { upd = UpdateState.DownloadFailed }
            )
        }
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val info = pendingUpdate
        pendingUpdate = null
        if (info != null && Updater.canInstall(ctx)) performUpdate(info)
    }

    fun startUpdate(info: Updater.Info) {
        // Android 8+: installing needs the one-time "allow from this source" grant — ask for it
        // before spending the download, then continue automatically when the user returns.
        if (!Updater.canInstall(ctx)) {
            pendingUpdate = info
            installPermissionLauncher.launch(Updater.unknownSourcesIntent(ctx))
        } else {
            performUpdate(info)
        }
    }
    Page(stringResource(R.string.account), back) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(84.dp).clip(CircleShape).background(LocalExtra.current.gradient),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        (profile?.name ?: session?.user ?: "E").take(1).uppercase(),
                        fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(profile?.name?.ifEmpty { session?.user } ?: session?.user ?: "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "@" + (profile?.username?.ifEmpty { session?.username } ?: session?.username ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.height(6.dp))
                Box(Modifier.clip(RoundedCornerShape(50)).background(c.primary.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text("v" + BuildConfig.VERSION_NAME, color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            AppCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    InfoRow(stringResource(R.string.profile_email), profile?.email?.ifEmpty { session?.email }?.ifEmpty { "—" } ?: "—")
                    profile?.registered?.takeIf { it.isNotEmpty() }?.let {
                        InfoRow(stringResource(R.string.profile_member_since), it.take(10))
                    }
                    profile?.role?.takeIf { it.isNotEmpty() }?.let {
                        InfoRow(stringResource(R.string.profile_role), it.replaceFirstChar { ch -> ch.uppercase() })
                    }
                    InfoRow(stringResource(R.string.app_version), BuildConfig.VERSION_NAME)
                    InfoRow(stringResource(R.string.core_version), "2.4.0")
                    InfoRow(stringResource(R.string.tunnel_version), "2.19.0")
                }
            }
            AppCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(R.string.usage_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = c.primary)
                    InfoRow(stringResource(R.string.download), fmtBytes(lRx + (if (liveNow) totalRxLive else 0L)))
                    InfoRow(stringResource(R.string.upload), fmtBytes(lTx + (if (liveNow) totalTxLive else 0L)))
                    InfoRow(stringResource(R.string.duration), formatDuration(lDur + (if (liveNow) liveDur else 0L)))
                    InfoRow(stringResource(R.string.usage_sessions), "${lSessions + (if (liveNow) 1 else 0)}")
                }
            }
            if (Updater.ENABLED) {
                UpdateRow(
                    st = upd,
                    onCheck = {
                        if (upd != UpdateState.Checking) {
                            upd = UpdateState.Checking
                            scope.launch {
                                upd = Updater.check().fold(
                                    onSuccess = { if (it.newer) UpdateState.Available(it) else UpdateState.UpToDate },
                                    onFailure = { UpdateState.Failed }
                                )
                            }
                        }
                    },
                    onUpdate = { info -> startUpdate(info) }
                )
            }
            ShareQrCard()
            // P9.2.4: loyalty wallet + referral (invite code, credits, bind).
            LoyaltyCard()
            DevicesCard()
            // P9.2.1 (owner directive): ALL state-changing operations ask first —
            // logout disconnects the tunnel and drops the session.
            Button(
                onClick = { confirmLogout = true },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.error.copy(alpha = 0.12f), contentColor = c.error)
            ) { Text(stringResource(R.string.logout), fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(96.dp))

            // P9.2.1 (owner directive): logout confirmation — the tunnel is
            // stopped and the session dropped, so it must never fire blindly.
            if (confirmLogout) {
                AlertDialog(
                    onDismissRequest = { confirmLogout = false },
                    title = { Text(stringResource(R.string.logout), fontWeight = FontWeight.Bold) },
                    text = { Text("آیا مطمئن هستید که می‌خواهید از حساب کاربری خود خارج شوید؟") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmLogout = false
                            TunnelService.stop(ctx)   // disconnect before dropping the session
                            AuthStore.logout()
                        }) {
                            Text("بله، خارج می‌شوم", fontWeight = FontWeight.Bold, color = c.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmLogout = false }) { Text("انصراف") }
                    }
                )
            }
        }
    }
}

/** Share card: the always-newest GitHub download link as a QR code, plus the system share sheet. */
@Composable
private fun ShareQrCard() {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    AppCard {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.share_title), style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, color = c.primary
            )
            // A QR only scans reliably with strong contrast, so it renders dark-on-white in every theme.
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(8.dp)) {
                Canvas(Modifier.size(176.dp)) {
                    val cell = size.width / QR_SIZE
                    for (r in 0 until QR_SIZE) for (col in 0 until QR_SIZE) {
                        if (QR_MODULES[r * QR_SIZE + col] == '1') {
                            drawRect(
                                Color.Black,
                                topLeft = Offset(col * cell, r * cell),
                                // slight overlap so adjacent modules never leave a hairline gap
                                size = Size(cell + 0.6f, cell + 0.6f)
                            )
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.share_qr_hint), style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, textAlign = TextAlign.Center
            )
            Button(
                onClick = {
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TITLE, "Eligius VPN")
                        .putExtra(Intent.EXTRA_TEXT, "Eligius VPN — Beyond Boundaries.\n$PAGES_URL")
                    ctx.startActivity(Intent.createChooser(i, null))
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text(stringResource(R.string.share_app), fontWeight = FontWeight.SemiBold) }
        }
    }
}

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data object Failed : UpdateState
    data object DownloadFailed : UpdateState
    data class Available(val info: Updater.Info) : UpdateState
    data class Downloading(val pct: Int) : UpdateState
}

@Composable
private fun UpdateRow(st: UpdateState, onCheck: () -> Unit, onUpdate: (Updater.Info) -> Unit) {
    val c = MaterialTheme.colorScheme
    val busy = st is UpdateState.Downloading
    val accent = st is UpdateState.Available || busy
    val title = when (st) {
        is UpdateState.Available -> stringResource(R.string.update_available, st.info.version)
        is UpdateState.Downloading -> stringResource(R.string.update_downloading, st.pct)
        else -> stringResource(R.string.update_check)
    }
    val sub = when (st) {
        UpdateState.Idle -> stringResource(R.string.update_tap)
        UpdateState.Checking -> stringResource(R.string.update_checking)
        UpdateState.UpToDate -> stringResource(R.string.update_latest)
        UpdateState.Failed -> stringResource(R.string.update_failed)
        UpdateState.DownloadFailed -> stringResource(R.string.update_download_failed)
        is UpdateState.Available -> stringResource(R.string.update_now)
        is UpdateState.Downloading -> stringResource(R.string.update_install_hint)
    }
    AppCard(
        Modifier.clip(RoundedCornerShape(22.dp))
            .clickable(enabled = !busy && st !is UpdateState.Checking) {
                when (st) {
                    is UpdateState.Available -> onUpdate(st.info)
                    UpdateState.Checking, is UpdateState.Downloading -> { /* running */ }
                    else -> onCheck()
                }
            }
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(c.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon8(if (accent) Ico.DOWN else Ico.REFRESH, c.primary, 22.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(sub, fontSize = 12.sp, color = if (st == UpdateState.Failed || st is UpdateState.DownloadFailed) c.error else if (accent) c.primary else c.onSurfaceVariant)
            }
        }
        if (st is UpdateState.Downloading) {
            LinearProgressIndicator(
                progress = { st.pct / 100f },
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).fillMaxWidth(),
                trackColor = c.surfaceContainerHigh
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(value, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LinkRow(ico: Ico, title: String, sub: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    AppCard(Modifier.clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(c.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon8(ico, c.primary, 22.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(sub, fontSize = 12.sp, color = c.onSurfaceVariant, fontFamily = FontFamily.Monospace)
            }
            Icon8(Ico.CHEVRON, c.onSurfaceVariant, 20.dp, Modifier.rotate(-90f))
        }
    }
}

private data class AppItem(val label: String, val pkg: String)

private val iconCache = android.util.LruCache<String, ImageBitmap>(200)

/** The app's real launcher icon (loaded off the main thread and cached); the first letter shows until it is ready. */
@Composable
private fun AppIcon(pkg: String, label: String) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val icon by produceState<ImageBitmap?>(iconCache.get(pkg), pkg) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
            }?.also { iconCache.put(pkg, it) }
        }
    }
    val bmp = icon
    if (bmp != null) {
        Image(bmp, contentDescription = label, modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)))
    } else {
        Box(Modifier.size(38.dp).clip(CircleShape).background(c.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Text(label.take(1).uppercase(), color = c.primary, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun SplitScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val s by SettingsStore.flow.collectAsStateWithLifecycle()
    var apps by remember { mutableStateOf<List<AppItem>>(emptyList()) }
    var q by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(i, 0)
                .map { AppItem(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .filter { it.pkg != ctx.packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
    }

    Page(stringResource(R.string.split_tunnel), back) {
        SearchField(q, { q = it }, stringResource(R.string.search))
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.split_summary, s.splitApps.size), style = MaterialTheme.typography.labelLarge,
            color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )
        val shown = apps.filter { q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true) }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(shown, key = { it.pkg }) { a ->
                val checked = a.pkg in s.splitApps
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(if (checked) c.primary.copy(alpha = 0.12f) else c.surfaceContainer)
                        .clickable {
                            SettingsStore.update { it.copy(splitApps = if (checked) it.splitApps - a.pkg else it.splitApps + a.pkg) }
                        }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIcon(a.pkg, a.label)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(a.label, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                        Text(a.pkg, fontSize = 11.sp, maxLines = 1, color = c.onSurfaceVariant)
                    }
                    Checkbox(checked = checked, onCheckedChange = null)
                }
            }
        }
    }
}
