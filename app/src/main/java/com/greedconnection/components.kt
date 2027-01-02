package com.greedconnection

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun cleanfield(
    value: String,
    onvaluechange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iserror: Boolean = false,
    visualtransformation: VisualTransformation = VisualTransformation.None,
    keyboardoptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardactions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null
) {
    val interactions = remember { MutableInteractionSource() }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        errorBorderColor = MaterialTheme.colorScheme.error,
        focusedContainerColor = MaterialTheme.colorScheme.surface,
        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
    )
    val shape = RoundedCornerShape(controlradius)

    BasicTextField(
        value = value,
        onValueChange = onvaluechange,
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        visualTransformation = visualtransformation,
        keyboardOptions = keyboardoptions,
        keyboardActions = keyboardactions,
        interactionSource = interactions,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                visualTransformation = visualtransformation,
                innerTextField = inner,
                label = { Text(label) },
                trailingIcon = trailing,
                singleLine = true,
                enabled = enabled,
                isError = iserror,
                interactionSource = interactions,
                colors = colors,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = enabled,
                        isError = iserror,
                        interactionSource = interactions,
                        colors = colors,
                        shape = shape,
                        focusedBorderThickness = 2.2.dp,
                        unfocusedBorderThickness = outlinewidth
                    )
                }
            )
        }
    )
}

@Composable
fun segmentedtabs(
    items: List<String>,
    selected: Int,
    onselect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(controlradius)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(outlinewidth, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            items.forEachIndexed { index, title ->
                val active = index == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            if (active) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surface
                        )
                        .clickable { onselect(index) }
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (index < items.lastIndex) {
                    Box(
                        modifier = Modifier
                            .width(outlinewidth)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outline)
                    )
                }
            }
        }
    }
}

@Composable
fun qrview(url: String, modifier: Modifier = Modifier) {
    val state by produceState<Pair<Boolean, ImageBitmap?>>(initialValue = false to null, key1 = url) {
        if (value.second == null) value = false to null
        val bmp = withContext(Dispatchers.Default) {
            runCatching {
                val matrix = QRCodeWriter().encode(
                    url,
                    BarcodeFormat.QR_CODE,
                    0,
                    0,
                    mapOf(EncodeHintType.MARGIN to 0)
                )
                val cols = matrix.width
                val rows = matrix.height
                val pixels = IntArray(cols * rows)
                val ink = 0xFF14131A.toInt()
                val paper = 0xFFFFFFFF.toInt()
                var idx = 0
                for (y in 0 until rows) {
                    for (x in 0 until cols) {
                        pixels[idx++] = if (matrix[x, y]) ink else paper
                    }
                }
                val raw = Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888)
                raw.setPixels(pixels, 0, cols, 0, 0, cols, rows)
                raw.asImageBitmap()
            }.getOrNull()
        }
        value = true to bmp
    }
    val done = state.first
    val bitmap = state.second
    if (!done) {
        Box(contentAlignment = Alignment.Center, modifier = modifier) {
            CircularProgressIndicator(
                strokeWidth = 2.5.dp,
                color = Color(0xFF3A364E),
                modifier = Modifier.size(28.dp)
            )
        }
        return
    }
    if (bitmap == null) {
        Box(contentAlignment = Alignment.Center, modifier = modifier) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(32.dp)
            )
        }
        return
    }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        filterQuality = FilterQuality.None,
        modifier = modifier
    )
}

@Composable
fun langbutton(
    current: applang,
    onclick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onclick,
        shape = RoundedCornerShape(controlradius),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(cardborderwidth, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.heightIn(min = 36.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Language,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = current.code,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
fun langmenuoverlay(
    visible: Boolean,
    darktheme: Boolean,
    current: applang,
    topoffset: Int,
    onselect: (applang) -> Unit,
    ondismiss: () -> Unit
) {
    BackHandler(enabled = visible, onBack = ondismiss)
    Box(modifier = Modifier.fillMaxSize()) {
        if (visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = ondismiss
                    )
            )
        }

        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Box(
                contentAlignment = Alignment.TopEnd,
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .padding(top = topoffset.dp, end = 16.dp, bottom = 12.dp)
            ) {
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(150)) +
                        scaleIn(
                            initialScale = 0.84f,
                            transformOrigin = TransformOrigin(1f, 0f),
                            animationSpec = spring(
                                dampingRatio = 0.78f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ) +
                        slideInVertically(
                            initialOffsetY = { -16 },
                            animationSpec = spring(
                                dampingRatio = 0.82f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ),
                    exit = fadeOut(tween(120)) +
                        scaleOut(
                            targetScale = 0.88f,
                            transformOrigin = TransformOrigin(1f, 0f),
                            animationSpec = tween(120)
                        ) +
                        slideOutVertically(
                            targetOffsetY = { -12 },
                            animationSpec = tween(120)
                        )
                ) {
                    val menucolor = if (darktheme) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = menucolor,
                        border = BorderStroke(cardborderwidth, MaterialTheme.colorScheme.outlineVariant),
                        tonalElevation = 4.dp,
                        shadowElevation = 3.dp,
                        modifier = Modifier.widthIn(min = 160.dp, max = 240.dp)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(6.dp)
                        ) {
                            applang.entries.forEach { item ->
                                val selected = item == current
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.secondaryContainer
                                            else Color.Transparent
                                        )
                                        .clickable {
                                            onselect(item)
                                            ondismiss()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
