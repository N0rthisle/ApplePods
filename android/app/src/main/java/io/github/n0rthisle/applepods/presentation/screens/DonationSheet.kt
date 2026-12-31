/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore.Images.Media
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.DetailSheet
import io.github.n0rthisle.applepods.presentation.components.GlassAction
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole.Primary
import top.yukonga.miuix.kmp.nav.runtime.NavProgrammaticEasing
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class DonationMethod(val title: Int, val image: Int, val action: Int) {
    Alipay(R.string.donation_alipay, R.drawable.donation_alipay, R.string.donation_save),
    WeChat(R.string.donation_wechat, R.drawable.donation_wechat, R.string.donation_save_wechat),
}

@Composable
internal fun DonationSheet(show: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf<DonationMethod?>(null) }
    var saving by remember { mutableStateOf(false) }
    var launchAlipay by remember { mutableStateOf(false) }
    val page = updateTransition(selected, label = "捐赠页面")

    // Launch once, after the fallback code has slid into place.
    LaunchedEffect(show, page.currentState, selected, launchAlipay) {
        if (show && launchAlipay && selected == DonationMethod.Alipay && page.currentState == selected) {
            launchAlipay = false
            context.openDonationApp(alipayIntent())
        }
    }

    DetailSheet(
        show = show,
        title = null,
        onDismiss = {
            launchAlipay = false
            selected = null
            onDismiss()
        },
        allowDismiss = !saving,
        actions = {
            AnimatedContent(
                targetState = selected,
                transitionSpec = { fadeIn(tween(145, delayMillis = 70)) togetherWith fadeOut(tween(85)) },
                label = "捐赠操作",
            ) { method ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (method == null) {
                        GlassAction(
                            stringResource(android.R.string.cancel),
                            onDismiss,
                            Modifier.weight(1f),
                            enabled = selected == null,
                        )
                    } else {
                        GlassAction(
                            stringResource(R.string.back),
                            { launchAlipay = false; selected = null },
                            Modifier.weight(1f),
                            enabled = !saving && selected == method,
                        )
                        GlassAction(
                            text = stringResource(method.action),
                            modifier = Modifier.weight(1.6f),
                            enabled = !saving && selected == method,
                            role = Primary,
                            onClick = {
                                saving = true
                                scope.launch {
                                    try {
                                        context.saveAndOpen(method)
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                        )
                    }
                }
            }
        },
    ) {
        page.AnimatedContent(
            modifier = Modifier.fillMaxWidth(),
            transitionSpec = {
                val direction = if (targetState == null) -1 else 1
                val enter = slideInHorizontally(tween(340, easing = NavProgrammaticEasing)) { direction * it / 5 } +
                    fadeIn(tween(210, delayMillis = 35, easing = LinearOutSlowInEasing))
                val exit = slideOutHorizontally(tween(260, easing = NavProgrammaticEasing)) { -direction * it / 5 } +
                    fadeOut(tween(125))
                (enter togetherWith exit).using(SizeTransform { _, _ -> tween(340, easing = NavProgrammaticEasing) })
            },
        ) { method ->
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(method?.title ?: R.string.about_donate_to_developer),
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.SemiBold,
                )
                if (method == null) {
                    Text(
                        text = stringResource(R.string.donation_message),
                        textAlign = TextAlign.Center,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    StyledList {
                        DonationMethod.entries.forEach { option ->
                            StyledListItem(
                                name = stringResource(option.title),
                                enabled = selected == null,
                                onClick = {
                                    launchAlipay = option == DonationMethod.Alipay
                                    selected = option
                                },
                            )
                        }
                    }
                } else {
                    Image(
                        painterResource(method.image),
                        contentDescription = stringResource(method.title),
                        modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private suspend fun Context.saveAndOpen(method: DonationMethod) {
    val saved = withContext(Dispatchers.IO) { saveDonationCode(method) }
    val message = when {
        !saved -> R.string.donation_save_failed
        method == DonationMethod.Alipay -> R.string.donation_saved
        openDonationApp(packageManager.getLaunchIntentForPackage("com.tencent.mm")) -> return
        else -> R.string.donation_wechat_unavailable
    }
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

private fun alipayIntent(): Intent {
    val uri = "alipayqr://platformapi/startapp".toUri().buildUpon()
        .appendQueryParameter("saId", "10000007")
        .appendQueryParameter("qrcode", "https://qr.alipay.com/fkx16163ke8jsnirggu0kf5")
        .build()
    return Intent(Intent.ACTION_VIEW, uri).setPackage("com.eg.android.AlipayGphone")
}

private fun Context.openDonationApp(intent: Intent?): Boolean = try {
    if (intent == null) false else {
        startActivity(intent)
        true
    }
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private fun Context.saveDonationCode(method: DonationMethod): Boolean = runCatching {
    val values = ContentValues().apply {
        put(Media.DISPLAY_NAME, "ApplePods-${method.name}.jpg")
        put(Media.MIME_TYPE, "image/jpeg")
        put(Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ApplePods")
        put(Media.IS_PENDING, 1)
    }
    val uri = checkNotNull(contentResolver.insert(Media.EXTERNAL_CONTENT_URI, values))
    try {
        resources.openRawResource(method.image).use { input ->
            checkNotNull(contentResolver.openOutputStream(uri)).use { output -> input.copyTo(output) }
        }
        check(contentResolver.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null) == 1)
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null)
        throw e
    }
}.isSuccess
