package com.greedconnection

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun loginscreen(
    lang: applang,
    text: uitext,
    steam: steamstate,
    onopenlang: () -> Unit,
    onclearerror: () -> Unit,
    onsignin: (String, String) -> Unit,
    onstartqr: () -> Unit,
    onstopqr: () -> Unit,
    onsubmitcode: (String) -> Unit,
    onusecode: () -> Unit,
    oncancelguard: () -> Unit
) {
    val activity = LocalContext.current as? Activity
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showpassword by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (mode == 1 && steam.qrurl == null && !steam.qrloading && !steam.authbusy) {
            onstartqr()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            password = ""
            showpassword = false
            if (activity?.isChangingConfigurations != true) {
                onstopqr()
            }
        }
    }

    val errormsg = errortext(steam.errorkind, steam.errorraw, text)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerpadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerpadding)
                .imePadding()
        ) {
            Column(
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
                    langbutton(current = lang, onclick = onopenlang)
                }

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(cardradius),
                    border = BorderStroke(cardborderwidth, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val h = minOf(maxWidth / (16f / 7.2f), 220.dp)
                        Image(
                            painter = painterResource(id = R.drawable.devi),
                            contentDescription = gametitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(h)
                        )
                    }
                }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = text.signin,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = text.signinsub,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            segmentedtabs(
                items = listOf(text.tabpassword, text.tabqr),
                selected = mode,
                onselect = { picked ->
                    if (!steam.authbusy && picked != mode) {
                        mode = picked
                        onclearerror()
                        if (picked == 1) {
                            password = ""
                            showpassword = false
                            onstartqr()
                        } else {
                            onstopqr()
                        }
                    }
                }
            )

            if (errormsg != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(controlradius),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errormsg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (mode == 0) {
                cleanfield(
                    value = username,
                    onvaluechange = {
                        username = it
                        if (steam.errorkind != null) onclearerror()
                    },
                    label = text.fieldlogin,
                    enabled = !steam.authbusy,
                    keyboardoptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                val dosignin = {
                    val user = username
                    val pass = password
                    if (user.isNotBlank() && pass.isNotEmpty()) {
                        password = ""
                        showpassword = false
                    }
                    onsignin(user, pass)
                }

                cleanfield(
                    value = password,
                    onvaluechange = {
                        password = it
                        if (steam.errorkind != null) onclearerror()
                    },
                    label = text.fieldpassword,
                    enabled = !steam.authbusy,
                    visualtransformation = if (showpassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardoptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    keyboardactions = KeyboardActions(
                        onDone = { if (!steam.authbusy) dosignin() }
                    ),
                    trailing = {
                        IconButton(
                            onClick = { showpassword = !showpassword },
                            enabled = !steam.authbusy
                        ) {
                            Icon(
                                imageVector = if (showpassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = text.fieldpassword
                            )
                        }
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = dosignin,
                    enabled = !steam.authbusy,
                    shape = RoundedCornerShape(controlradius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    if (steam.authbusy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(text.signingin, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text(text.btnlogin, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(cardradius),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(cardborderwidth, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(176.dp)
                                .clip(RoundedCornerShape(controlradius))
                                .background(Color.White)
                                .padding(12.dp)
                        ) {
                            val qr = steam.qrurl
                            if (qr != null) {
                                if (qr.startsWith("https://s.team/")) {
                                    qrview(url = qr, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            } else if (steam.qrloading || steam.authbusy) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.5.dp,
                                    color = qrspinnercolor,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = if (steam.qrloading) text.qrloading else text.qrdesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = onstartqr,
                            enabled = !steam.qrloading && !steam.authbusy,
                            shape = RoundedCornerShape(controlradius),
                            border = BorderStroke(outlinewidth, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                        ) {
                            Text(text.btnrefresh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f, fill = true))
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = text.steamdirect,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            }
        }
    }

    val activeguard = steam.guard
    if (activeguard != null) {
        guarddialog(
            prompt = activeguard,
            text = text,
            onsubmit = onsubmitcode,
            onusecode = onusecode,
            oncancel = oncancelguard
        )
    }
}

@Composable
private fun guarddialog(
    prompt: guardprompt,
    text: uitext,
    onsubmit: (String) -> Unit,
    onusecode: () -> Unit,
    oncancel: () -> Unit
) {
    var code by remember(prompt) { mutableStateOf("") }

    when (prompt) {
        guardprompt.mobileconfirm -> {
            AlertDialog(
                onDismissRequest = oncancel,
                shape = RoundedCornerShape(cardradius),
                title = { Text(text.guardtitle) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = text.guardmobiledesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LinearProgressIndicator(
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = onusecode) {
                        Text(text.guardusecode)
                    }
                },
                dismissButton = {
                    TextButton(onClick = oncancel) {
                        Text(text.btncancel)
                    }
                }
            )
        }

        is guardprompt.devicecode, is guardprompt.emailcode -> {
            val iswrong = if (prompt is guardprompt.emailcode) prompt.wrong else (prompt as guardprompt.devicecode).wrong
            val desc = if (prompt is guardprompt.emailcode) {
                if (prompt.domain.isNotBlank()) "${text.guardemaildesc} (${prompt.domain})"
                else text.guardemaildesc
            } else {
                text.guardcodedesc
            }

            AlertDialog(
                onDismissRequest = oncancel,
                shape = RoundedCornerShape(cardradius),
                title = { Text(text.guardtitle) },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        cleanfield(
                            value = code,
                            onvaluechange = { input ->
                                if (input.length <= 8) code = input.uppercase(Locale.ROOT)
                            },
                            label = text.guardcodehint,
                            iserror = iswrong,
                            keyboardoptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Done
                            ),
                            keyboardactions = KeyboardActions(
                                onDone = { if (code.trim().length >= 5) onsubmit(code) }
                            )
                        )
                        if (iswrong) {
                            Text(
                                text = text.guardwrongcode,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { onsubmit(code) },
                        enabled = code.trim().length >= 5,
                        shape = RoundedCornerShape(controlradius)
                    ) {
                        Text(text.btnconfirm)
                    }
                },
                dismissButton = {
                    TextButton(onClick = oncancel) {
                        Text(text.btncancel)
                    }
                }
            )
        }
    }
}
