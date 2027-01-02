package com.greedconnection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class achievemententry(
    val title: String,
    val detail: String,
    val unlocked: Boolean,
    val hidden: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun launcherscreen(
    settings: usersettings,
    text: uitext,
    steam: steamstate,
    notifsgranted: Boolean,
    onopenlang: () -> Unit,
    onchangetheme: (themepref) -> Unit,
    onchangeaspect: (aspectmode) -> Unit,
    onchangeres: (resmode) -> Unit,
    onchangeorient: (orientmode) -> Unit,
    onchangescale: (Int) -> Unit,
    ontogglecutout: (Boolean) -> Unit,
    ontoggleawake: (Boolean) -> Unit,
    ontogglememsaver: (Boolean) -> Unit,
    ontogglegestures: (Boolean) -> Unit,
    ontogglenotifs: (Boolean) -> Unit,
    ontogglewifionly: (Boolean) -> Unit,
    ontogglecloudsaves: (Boolean) -> Unit,
    oninstall: () -> Unit,
    onpause: () -> Unit,
    oncancel: () -> Unit,
    onplay: () -> Unit,
    onverify: () -> Unit,
    onconsumeverify: () -> Unit,
    onuninstall: ((Boolean) -> Unit) -> Unit,
    onrefreshsteam: () -> Unit,
    onreconnect: () -> Unit,
    onsignout: () -> Unit,
    snackmessage: String? = null,
    onconsumesnack: () -> Unit = {}
) {
    var showsettings by rememberSaveable { mutableStateOf(false) }
    var showachievements by rememberSaveable { mutableStateOf(false) }
    var showuninstallconfirm by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val latesttext by rememberUpdatedState(text)

    LaunchedEffect(Unit) {
        downloadhub.state
            .map { it.verifyresult }
            .distinctUntilChanged()
            .collect { res ->
                if (res != null) {
                    onconsumeverify()
                    val t = latesttext
                    scope.launch {
                        snackbar.showSnackbar(if (res) t.snackverifyok else t.snackverifyfail)
                    }
                }
            }
    }

    LaunchedEffect(snackmessage) {
        val msg = snackmessage ?: return@LaunchedEffect
        onconsumesnack()
        scope.launch { snackbar.showSnackbar(msg) }
    }

    val displayname = steam.personaname.ifBlank { steam.accountname }
    val connlabel = when (steam.connection) {
        connstate.connected -> if (steam.owned == true) text.inlibrary else if (steam.owned == false) text.nolicense else text.connconnected
        connstate.connecting -> text.connconnecting
        connstate.offline -> text.connoffline
    }
    val achlabel = if (steam.achtotal > 0) "${steam.achdone} / ${steam.achtotal}" else "—"
    val cloudlabel = when {
        !settings.cloudsaves -> text.clouddisabled
        steam.cloudfiles == null -> "—"
        steam.cloudfiles == 0 -> text.cloudempty
        steam.cloudfiles == 1 -> text.cloudfileone
        else -> runCatching { String.format(Locale.US, text.cloudfilesfmt, steam.cloudfiles) }.getOrDefault("${steam.cloudfiles}")
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbar) }
    ) { innerpadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerpadding)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                ) {
                    Text(
                        text = stringResource(R.string.appname),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { showsettings = true },
                            shape = RoundedCornerShape(controlradius),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(cardborderwidth, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = text.settings,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        langbutton(current = settings.lang, onclick = onopenlang)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(cardradius),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(cardborderwidth, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val h = minOf(maxWidth / (16f / 9f), 240.dp)
                            Image(
                                painter = painterResource(id = R.drawable.devi),
                                contentDescription = gametitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(h)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
                            Text(
                                text = gametitle,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Spacer(modifier = Modifier.height(2.dp))

                            Text(
                                text = "でびるコネクショん · AppID $targetappid",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            actionblock(
                                settings = settings,
                                text = text,
                                steam = steam,
                                oninstall = oninstall,
                                onpause = onpause,
                                oncancel = oncancel,
                                onplay = onplay,
                                onrefresh = {
                                    if (steam.connection == connstate.offline) {
                                        onreconnect()
                                    } else {
                                        onrefreshsteam()
                                    }
                                }
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(cardradius),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(cardborderwidth, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        inforow(
                            icon = Icons.Outlined.AccountCircle,
                            title = displayname,
                            value = connlabel,
                            onclick = if (steam.connection == connstate.offline) onreconnect else null
                        )
                        rowdivider()
                        inforow(
                            icon = Icons.Outlined.Schedule,
                            title = text.playtime,
                            value = formatplaytime(steam.playtimemins, text.playtimeunit)
                        )
                        rowdivider()
                        inforow(
                            icon = Icons.Outlined.EmojiEvents,
                            title = text.achievements,
                            value = achlabel,
                            chevron = true,
                            onclick = { showachievements = true }
                        )
                        rowdivider()
                        inforow(
                            icon = Icons.Outlined.CloudDone,
                            title = text.steamcloud,
                            value = cloudlabel
                        )
                    }
                }
            }
        }
    }

    if (showsettings) {
        settingssheethost(
            settings = settings,
            text = text,
            accountname = displayname,
            steamid = steam.steamid,
            notifsgranted = notifsgranted,
            ondismiss = { showsettings = false },
            onchangetheme = onchangetheme,
            onchangeaspect = onchangeaspect,
            onchangeres = onchangeres,
            onchangeorient = onchangeorient,
            onchangescale = onchangescale,
            ontogglecutout = ontogglecutout,
            ontoggleawake = ontoggleawake,
            ontogglememsaver = ontogglememsaver,
            ontogglegestures = ontogglegestures,
            ontogglenotifs = ontogglenotifs,
            ontogglewifionly = ontogglewifionly,
            ontogglecloudsaves = ontogglecloudsaves,
            onverify = {
                showsettings = false
                onverify()
            },
            onuninstall = {
                showsettings = false
                showuninstallconfirm = true
            },
            onrefresh = {
                showsettings = false
                if (steam.connection == connstate.offline) {
                    onreconnect()
                } else if (steam.connection == connstate.connected) {
                    onrefreshsteam()
                    scope.launch { snackbar.showSnackbar(text.snackrefreshed) }
                }
            },
            onsignout = {
                showsettings = false
                onsignout()
            }
        )
    }

    if (showuninstallconfirm) {
        AlertDialog(
            onDismissRequest = { showuninstallconfirm = false },
            shape = RoundedCornerShape(cardradius),
            title = { Text(text.removefiles) },
            text = { Text(text.removeconfirm) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showuninstallconfirm = false
                        onuninstall { ok ->
                            scope.launch {
                                snackbar.showSnackbar(if (ok) text.snackremoved else text.snackremovefail)
                            }
                        }
                    }
                ) {
                    Text(text.btnconfirm, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showuninstallconfirm = false }) {
                    Text(text.btncancel)
                }
            }
        )
    }

    if (showachievements) {
        val achsheetstate = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showachievements = false },
            sheetState = achsheetstate,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            achievementssheet(text = text, steam = steam)
        }
    }
}

@Composable
private fun actionblock(
    settings: usersettings,
    text: uitext,
    steam: steamstate,
    oninstall: () -> Unit,
    onpause: () -> Unit,
    oncancel: () -> Unit,
    onplay: () -> Unit,
    onrefresh: () -> Unit
) {
    val download by downloadhub.state.collectAsStateWithLifecycle()
    if (steam.owned == null) {
        val waitingsync = steam.connection != connstate.offline && (steam.connection == connstate.connecting || steam.syncing)
        Text(
            text = if (waitingsync) text.checkinglib else text.connoffline,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        if (!waitingsync) {
            OutlinedButton(
                onClick = onrefresh,
                shape = RoundedCornerShape(controlradius),
                border = BorderStroke(outlinewidth, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
            ) {
                Text(text.btnrefreshlib, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            LinearProgressIndicator(
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        }
        return
    }

    if (!steam.owned) {
        Surface(
            shape = RoundedCornerShape(controlradius),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = text.notownedmsg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onrefresh,
            enabled = !steam.syncing,
            shape = RoundedCornerShape(controlradius),
            border = BorderStroke(outlinewidth, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
        ) {
            Text(text.btnrefreshlib, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }

    when (download.phase) {
        dlphase.notinstalled -> {
            Button(
                onClick = oninstall,
                shape = RoundedCornerShape(controlradius),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text.btninstall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${settings.lang.gamelabel} · ${text.bginstallnote}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        dlphase.preparing -> {
            Text(
                text = text.dlpreparing,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (download.bytestotal > 0L && download.bytesdone > 0L) {
                LinearProgressIndicator(
                    progress = { download.progress },
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            } else {
                LinearProgressIndicator(
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = oncancel,
                shape = RoundedCornerShape(controlradius),
                border = BorderStroke(outlinewidth, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
            ) {
                Text(text.btncancel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        dlphase.downloading, dlphase.paused, dlphase.waitingwifi -> {
            val pct = (download.progress * 100f).toInt().coerceIn(0, 100)
            val label = when (download.phase) {
                dlphase.paused -> text.dlpaused
                dlphase.waitingwifi -> text.dlwaitingwifi
                else -> text.dldownloading
            }
            val donegb = formatgb(download.bytesdone)
            val sizeinfo = if (download.bytestotal > 0L) "$donegb / ${formatgb(download.bytestotal)} GB" else "$donegb GB"
            val meta = if (download.phase == dlphase.downloading) {
                "$sizeinfo · ${formatmbs(download.speedbps)}"
            } else {
                sizeinfo
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            LinearProgressIndicator(
                progress = { download.progress },
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val isactive = download.phase == dlphase.downloading
                FilledTonalButton(
                    onClick = if (isactive) onpause else oninstall,
                    shape = RoundedCornerShape(controlradius),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                ) {
                    Text(if (isactive) text.btnpause else text.btnresume, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = oncancel,
                    shape = RoundedCornerShape(controlradius),
                    border = BorderStroke(outlinewidth, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                ) {
                    Text(text.btncancel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        dlphase.error -> {
            Surface(
                shape = RoundedCornerShape(controlradius),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = download.errormsg ?: text.errnetwork,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = oninstall,
                    shape = RoundedCornerShape(controlradius),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                ) {
                    Text(text.btnretry, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = oncancel,
                    shape = RoundedCornerShape(controlradius),
                    border = BorderStroke(outlinewidth, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                ) {
                    Text(text.btncancel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        dlphase.installed -> {
            val langmismatch = steam.installeddepot > 0 && steam.installeddepot != settings.lang.depotid
            val instlang = applang.bydepot(steam.installeddepot)?.gamelabel ?: settings.lang.gamelabel
            if (steam.updateavailable || langmismatch) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onplay,
                        shape = RoundedCornerShape(controlradius),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text.btnplay, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = oninstall,
                        shape = RoundedCornerShape(controlradius),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (langmismatch) text.btnapplyshort else text.btnupdate, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Button(
                    onClick = onplay,
                    shape = RoundedCornerShape(controlradius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text.btnplay, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            val gb = if (download.bytestotal > 0L) " · ${formatgb(download.bytestotal)} GB" else ""
            Text(
                text = "${text.readycaption} · $instlang$gb",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun inforow(
    icon: ImageVector,
    title: String,
    value: String,
    chevron: Boolean = false,
    onclick: (() -> Unit)? = null
) {
    val basemodifier = Modifier.fillMaxWidth()
    val rowmodifier = if (onclick != null) basemodifier.clickable(onClick = onclick) else basemodifier

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = rowmodifier.padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp)
        )
        if (chevron) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun rowdivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        modifier = Modifier.padding(horizontal = 14.dp)
    )
}

@Composable
private fun settingssheet(
    settings: usersettings,
    text: uitext,
    accountname: String,
    steamid: Long,
    installed: Boolean,
    verifying: Boolean,
    notifsgranted: Boolean,
    onchangetheme: (themepref) -> Unit,
    onchangeaspect: (aspectmode) -> Unit,
    onchangeres: (resmode) -> Unit,
    onchangeorient: (orientmode) -> Unit,
    onchangescale: (Int) -> Unit,
    ontogglecutout: (Boolean) -> Unit,
    ontoggleawake: (Boolean) -> Unit,
    ontogglememsaver: (Boolean) -> Unit,
    ontogglegestures: (Boolean) -> Unit,
    ontogglenotifs: (Boolean) -> Unit,
    ontogglewifionly: (Boolean) -> Unit,
    ontogglecloudsaves: (Boolean) -> Unit,
    onverify: () -> Unit,
    onuninstall: () -> Unit,
    onrefresh: () -> Unit,
    onsignout: () -> Unit
) {
    val subline = if (steamid > 0L) "Steam · $accountname · $steamid" else "Steam · $accountname"
    val themeindex = when (settings.theme) {
        themepref.system -> 0
        themepref.light -> 1
        themepref.dark -> 2
    }
    val aspectindex = when (settings.aspect) {
        aspectmode.fit -> 0
        aspectmode.fill -> 1
        aspectmode.stretch -> 2
    }
    val resindex = when (settings.resolution) {
        resmode.native -> 0
        resmode.balanced -> 1
        resmode.low -> 2
    }
    val orientindex = when (settings.orientation) {
        orientmode.auto -> 0
        orientmode.landscape -> 1
        orientmode.portrait -> 2
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Text(
            text = text.settings,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )

        Text(
            text = subline,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = text.secdisplay,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = text.aspectlabel,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        segmentedtabs(
            items = listOf(text.aspectfit, text.aspectfill, text.aspectstretch),
            selected = aspectindex,
            onselect = { idx ->
                onchangeaspect(
                    when (idx) {
                        1 -> aspectmode.fill
                        2 -> aspectmode.stretch
                        else -> aspectmode.fit
                    }
                )
            },
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = text.reslabel,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        segmentedtabs(
            items = listOf(text.resnative, text.resbalanced, text.reslow),
            selected = resindex,
            onselect = { idx ->
                onchangeres(
                    when (idx) {
                        1 -> resmode.balanced
                        2 -> resmode.low
                        else -> resmode.native
                    }
                )
            },
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = text.orientlabel,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        segmentedtabs(
            items = listOf(text.orientauto, text.orientland, text.orientport),
            selected = orientindex,
            onselect = { idx ->
                onchangeorient(
                    when (idx) {
                        1 -> orientmode.landscape
                        2 -> orientmode.portrait
                        else -> orientmode.auto
                    }
                )
            },
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(12.dp))

        var sliderval by remember(settings.scalepercent) { mutableFloatStateOf(settings.scalepercent.toFloat()) }
        val shownpct = ((sliderval / 5f).roundToInt() * 5).coerceIn(75, 115)

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Text(
                text = text.scalelabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "$shownpct%",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Slider(
            value = sliderval,
            onValueChange = { v -> sliderval = v },
            onValueChangeFinished = {
                val snapped = ((sliderval / 5f).roundToInt() * 5).coerceIn(75, 115)
                sliderval = snapped.toFloat()
                if (snapped != settings.scalepercent) onchangescale(snapped)
            },
            valueRange = 75f..115f,
            steps = 7,
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        settingtoggle(
            title = text.cutouttitle,
            subtitle = text.cutoutsub,
            checked = settings.usecutout,
            onchecked = ontogglecutout
        )

        settingtoggle(
            title = text.awaketitle,
            subtitle = text.awakesub,
            checked = settings.keepawake,
            onchecked = ontoggleawake
        )

        settingtoggle(
            title = text.memsavertitle,
            subtitle = text.memsaversub,
            checked = settings.memorysaver,
            onchecked = ontogglememsaver
        )

        settingtoggle(
            title = text.gesturestitle,
            subtitle = text.gesturessub,
            checked = settings.touchgestures,
            onchecked = ontogglegestures
        )

        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )

        Text(
            text = text.secapp,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = text.themelabel,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(6.dp))

        segmentedtabs(
            items = listOf(text.themesystem, text.themelight, text.themedark),
            selected = themeindex,
            onselect = { idx ->
                val picked = when (idx) {
                    1 -> themepref.light
                    2 -> themepref.dark
                    else -> themepref.system
                }
                onchangetheme(picked)
            },
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        settingtoggle(
            title = text.notifstitle,
            subtitle = if (notifsgranted && settings.notifsenabled) text.notifsallowed else text.notifsneeded,
            checked = notifsgranted && settings.notifsenabled,
            onchecked = ontogglenotifs
        )

        settingtoggle(
            title = text.wifionlytitle,
            subtitle = text.wifionlysub,
            checked = settings.wifionly,
            onchecked = ontogglewifionly
        )

        settingtoggle(
            title = text.cloudtoggle,
            subtitle = text.cloudtogglesub,
            checked = settings.cloudsaves,
            onchecked = ontogglecloudsaves
        )

        if (installed) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            sheetaction(
                icon = Icons.Outlined.VerifiedUser,
                label = if (verifying) "${text.verifyfiles}..." else text.verifyfiles,
                enabled = !verifying,
                onclick = onverify
            )
            sheetaction(
                icon = Icons.Outlined.DeleteOutline,
                label = text.removefiles,
                enabled = !verifying,
                onclick = onuninstall
            )
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )

        sheetaction(
            icon = Icons.Outlined.Refresh,
            label = text.syncsteam,
            onclick = onrefresh
        )

        sheetaction(
            icon = Icons.AutoMirrored.Outlined.Logout,
            label = text.signout,
            destructive = true,
            onclick = onsignout
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun settingssheethost(
    settings: usersettings,
    text: uitext,
    accountname: String,
    steamid: Long,
    notifsgranted: Boolean,
    ondismiss: () -> Unit,
    onchangetheme: (themepref) -> Unit,
    onchangeaspect: (aspectmode) -> Unit,
    onchangeres: (resmode) -> Unit,
    onchangeorient: (orientmode) -> Unit,
    onchangescale: (Int) -> Unit,
    ontogglecutout: (Boolean) -> Unit,
    ontoggleawake: (Boolean) -> Unit,
    ontogglememsaver: (Boolean) -> Unit,
    ontogglegestures: (Boolean) -> Unit,
    ontogglenotifs: (Boolean) -> Unit,
    ontogglewifionly: (Boolean) -> Unit,
    ontogglecloudsaves: (Boolean) -> Unit,
    onverify: () -> Unit,
    onuninstall: () -> Unit,
    onrefresh: () -> Unit,
    onsignout: () -> Unit
) {
    val sheetstate = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dlflags by remember {
        downloadhub.state
            .map { (it.phase == dlphase.installed) to it.verifying }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = (downloadhub.state.value.phase == dlphase.installed) to downloadhub.state.value.verifying)
    ModalBottomSheet(
        onDismissRequest = ondismiss,
        sheetState = sheetstate,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        settingssheet(
            settings = settings,
            text = text,
            accountname = accountname,
            steamid = steamid,
            installed = dlflags.first,
            verifying = dlflags.second,
            notifsgranted = notifsgranted,
            onchangetheme = onchangetheme,
            onchangeaspect = onchangeaspect,
            onchangeres = onchangeres,
            onchangeorient = onchangeorient,
            onchangescale = onchangescale,
            ontogglecutout = ontogglecutout,
            ontoggleawake = ontoggleawake,
            ontogglememsaver = ontogglememsaver,
            ontogglegestures = ontogglegestures,
            ontogglenotifs = ontogglenotifs,
            ontogglewifionly = ontogglewifionly,
            ontogglecloudsaves = ontogglecloudsaves,
            onverify = onverify,
            onuninstall = onuninstall,
            onrefresh = onrefresh,
            onsignout = onsignout
        )
    }
}

@Composable
private fun settingtoggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onchecked: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onchecked)
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null
        )
    }
}

@Composable
private fun sheetaction(
    icon: ImageVector,
    label: String,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onclick: () -> Unit
) {
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onclick)
            .padding(horizontal = 20.dp, vertical = 13.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tint
        )
    }
}

@Composable
private fun achievementssheet(text: uitext, steam: steamstate) {
    val ratio = if (steam.achtotal > 0) steam.achdone.toFloat() / steam.achtotal.toFloat() else 0f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = text.achievements,
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = if (steam.achtotal > 0) "${steam.achdone} / ${steam.achtotal}" else "—",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { ratio.coerceIn(0f, 1f) },
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (steam.achievements.isEmpty()) {
            Text(
                text = text.noachievements,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 18.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                itemsIndexed(
                    items = steam.achievements,
                    key = { index, item -> "${item.title}_$index" }
                ) { index, item ->
                    val desc = if (item.hidden && !item.unlocked && item.detail.isBlank()) {
                        text.hiddenach
                    } else {
                        item.detail.ifBlank { if (item.hidden) text.hiddenach else "" }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 9.dp)
                    ) {
                        Icon(
                            imageVector = if (item.unlocked) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = if (item.unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (item.unlocked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (desc.isNotBlank()) {
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (index < steam.achievements.lastIndex) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                    }
                }
            }
        }
    }
}
