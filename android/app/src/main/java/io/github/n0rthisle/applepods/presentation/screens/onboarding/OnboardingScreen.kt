package io.github.n0rthisle.applepods.presentation.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.BuildConfig
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.screens.AppIcon
import io.github.n0rthisle.applepods.presentation.screens.AppName
import io.github.n0rthisle.applepods.presentation.theme.ApplePodsTheme
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.glass
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassShadow
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Gift
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.nav.runtime.NavProgrammaticEasing
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class Step {
    Welcome, Notice, Permissions, Activation, Finish;

    val hasLargeBrand get() = this == Welcome || this == Finish
    val hasRefreshAction get() = this == Permissions || this == Activation
}

@Stable
internal data class GuideMotion(
    val heading: Modifier,
    val body: Modifier,
    val controls: Modifier,
    val backdrop: Backdrop?,
    val contentDepth: Modifier = Modifier,
    val refreshModifier: Modifier = Modifier,
    val hideRefresh: Boolean = false,
)

private val header = Modifier.padding(horizontal = 16.dp).widthIn(max = 520.dp)
    .fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)

@Composable
fun OnboardingScreen(onExit: (() -> Unit)? = null, onOnboardingComplete: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(Step.Welcome) }
    var acknowledged by rememberSaveable { mutableStateOf(false) }
    var confirmSkip by rememberSaveable { mutableStateOf(false) }
    var confirmingSkip by remember { mutableStateOf(false) }
    var skippedToFinish by remember { mutableStateOf(false) }
    val skipAnchor = rememberGlassPopupAnchor()
    var leaving by remember { mutableStateOf(false) }
    val canGoBack = step != Step.Welcome || onExit != null
    fun back() {
        if (leaving || confirmingSkip) return
        if (confirmSkip) {
            confirmSkip = false
            return
        }
        if (step == Step.Welcome) onExit?.invoke() else step = Step.entries[step.ordinal - 1]
    }
    // Let GlassTransformPopup's predictive back handler own dismissal while the skip popup is open.
    BackHandler(enabled = canGoBack && !confirmSkip && !confirmingSkip) { back() }

    val exit = remember { Animatable(0f) }
    val confirmExit = remember { Animatable(0f) }
    val complete by rememberUpdatedState(onOnboardingComplete)
    LaunchedEffect(leaving) {
        if (leaving) {
            exit.animateTo(1f, tween(180))
            complete()
        }
    }
    LaunchedEffect(confirmingSkip) {
        if (confirmingSkip) {
            confirmExit.snapTo(0f)
            confirmExit.animateTo(1f, tween(150, easing = LinearOutSlowInEasing))
            confirmSkip = false
            confirmingSkip = false
            confirmExit.snapTo(0f)
        }
    }
    LaunchedEffect(step) {
        if (step == Step.Activation) {
            skippedToFinish = false
        } else if (!confirmingSkip) {
            confirmSkip = false
        }
    }
    val colors = MiuixTheme.colorScheme
    val arrowRotation = animateFloatAsState(
        if (step == Step.Welcome) -180f else 0f, tween(370, easing = NavProgrammaticEasing), label = "返回箭头",
    )
    val skipDepth by animateFloatAsState(
        targetValue = if (confirmSkip && !confirmingSkip && step == Step.Activation) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f),
        label = "跳过景深",
    )
    val pages = updateTransition(step, label = "引导页")
    val controlBackdrop = if (isRuntimeShaderSupported()) rememberLayerBackdrop(backgroundColor = colors.surface) else null
    val activationVisible = step == Step.Activation || pages.currentState == Step.Activation || confirmingSkip
    val activationBackdrop = if (activationVisible && isRuntimeShaderSupported()) {
        rememberLayerBackdrop(backgroundColor = colors.surface)
    } else null
    SharedTransitionLayout(
        Modifier.fillMaxSize().background(colors.surface).graphicsLayer {
            alpha = 1f - exit.value
            scaleX = 1f + 0.035f * exit.value
            scaleY = scaleX
            renderEffect = guideBlur(exit.value * 8.dp.toPx())
        },
    ) {
        // The controls sit over the plain guide surface. Never sample the glass itself.
        if (controlBackdrop != null) {
            Spacer(Modifier.fillMaxSize().layerBackdrop(controlBackdrop).background(colors.surface))
        }
        pages.AnimatedContent(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
        ) { page ->
            val visibility = this
            val forward = pages.targetState > pages.currentState
            val fromWelcome = pages.currentState == Step.Welcome && pages.targetState != Step.Welcome
            val next = {
                if (step == page && !leaving) {
                    if (page == Step.Finish) leaving = true else step = Step.entries[page.ordinal + 1]
                }
            }
            // Move the icon up first and down last so it clears the title during the transition.
            val icon = if (page.hasLargeBrand) {
                brandBounds("icon", visibility, if (pages.targetState.hasLargeBrand) 500 else 415)
            } else Modifier
            val name = if (page.hasLargeBrand) {
                brandBounds("name", visibility, if (pages.targetState.hasLargeBrand) 415 else 500)
            } else Modifier
            val arrow = if (page == Step.Welcome) {
                Modifier.sharedElement(
                    rememberSharedContentState("navigation"), visibility,
                    boundsTransform = BoundsTransform { _, _ -> tween(390, easing = NavProgrammaticEasing) },
                )
            } else Modifier
            val delay = if (fromWelcome) 210 else 60
            val sharedActions =
                page.hasRefreshAction && pages.currentState.hasRefreshAction && pages.targetState.hasRefreshAction
            val controls = Modifier.animateEnterExit(
                enter = if (sharedActions) {
                    EnterTransition.None
                } else {
                    fadeIn(tween(180, delayMillis = if (fromWelcome) 260 else 30))
                },
                exit = if (sharedActions) ExitTransition.None else fadeOut(tween(125)),
            )
            val leavingViaSkip = page == Step.Activation && (confirmingSkip || (step == Step.Finish && skippedToFinish))
            val activationControls = if (leavingViaSkip) {
                // Keep bottom controls hidden while dissolving directly from the popup into Finish.
                Modifier.graphicsLayer { alpha = 0f }
            } else Modifier
            val refreshHidden = page == Step.Activation && (confirmSkip || leavingViaSkip)
            val refreshAlpha by animateFloatAsState(
                targetValue = if (refreshHidden) 0f else 1f,
                animationSpec = if (refreshHidden) tween(110) else tween(180, delayMillis = 75, easing = LinearOutSlowInEasing),
                label = "重新检测显隐",
            )
            val refreshScale by animateFloatAsState(
                targetValue = if (refreshHidden) 0.92f else 1f,
                animationSpec = if (refreshHidden) tween(130) else spring(dampingRatio = 0.85f, stiffness = 460f),
                label = "重新检测缩放",
            )
            val depthModifier = if (page == Step.Activation && skipDepth > 0.001f) {
                Modifier.graphicsLayer {
                    val s = 1f - 0.032f * skipDepth
                    scaleX = s
                    scaleY = s
                    renderEffect = guideBlur(skipDepth * 3.5.dp.toPx())
                }
            } else Modifier
            val motion = GuideMotion(
                backdrop = controlBackdrop,
                heading = contentMotion(forward, delay, travel = 8f),
                body = contentMotion(forward, delay + 38, travel = 26f),
                controls = when (page) {
                    Step.Welcome -> arrow
                    Step.Permissions, Step.Activation -> Modifier.sharedElement(
                        rememberSharedContentState("permissionActions"),
                        visibility,
                        renderInOverlayDuringTransition = false,
                    ).then(controls).then(activationControls)
                    else -> controls
                },
                contentDepth = depthModifier,
                refreshModifier = if (page == Step.Activation && (refreshHidden || refreshAlpha < 0.999f || refreshScale < 0.999f)) {
                    Modifier.graphicsLayer {
                        alpha = refreshAlpha
                        scaleX = refreshScale
                        scaleY = refreshScale
                    }
                } else Modifier,
                hideRefresh = refreshHidden,
            )
            val backdrop = activationBackdrop.takeIf { page == Step.Activation }
            Column(
                Modifier.fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                    .then(if (confirmSkip) Modifier.clearAndSetSemantics {} else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(header)
                Box(Modifier.weight(1f).widthIn(max = 552.dp).fillMaxWidth()) {
                    when (page) {
                        Step.Welcome -> GuidePage(
                            onContinue = next, motion = motion,
                            arrowRotation = arrowRotation,
                        ) {
                            Image(
                                painterResource(R.drawable.airpods_pro_2_buds), "AirPods 耳机",
                                icon.fillMaxWidth(0.84f).height(174.dp),
                            )
                            Spacer(Modifier.height(28.dp))
                            AppName(name)
                            Text(
                                stringResource(R.string.app_description), motion.body.padding(top = 6.dp),
                                style = MiuixTheme.textStyles.body1, textAlign = TextAlign.Center,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                        Step.Notice -> GuidePage(
                            onContinue = next, enabled = acknowledged, motion = motion,
                            heading = { GuideTitle(MiuixIcons.Symbol.Gift.toImageVector(), "免费声明") },
                        ) {
                            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                                Text("ApplePods 完全免费", style = MiuixTheme.textStyles.headline1)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "使用所有功能都无需付费、订阅或购买激活码。请勿向第三方支付解锁费用。",
                                    style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Acknowledgement(acknowledged) { acknowledged = it }
                        }
                        Step.Permissions -> PermissionsPage(motion, next)
                        Step.Activation -> ActivationPage(
                            motion, skipAnchor,
                            onSkip = { if (step == page) confirmSkip = true },
                            onForward = next,
                        )
                        Step.Finish -> GuidePage(onContinue = next, finish = true, motion = motion) {
                            Box(icon) { AppIcon(72.dp) }
                            Spacer(Modifier.height(16.dp))
                            AppName(name)
                            Column(motion.body.padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("设置完成", style = MiuixTheme.textStyles.title3)
                                GuideSummary(BuildConfig.VERSION_NAME)
                            }
                        }
                    }
                }
            }
        }
        // Keep the top header and counter mounted across middle steps so they never crossfade with themselves.
        val headerDepth = if (skipDepth > 0.001f) {
            Modifier.graphicsLayer {
                val s = 1f - 0.032f * skipDepth
                scaleX = s
                scaleY = s
                renderEffect = guideBlur(skipDepth * 3.5.dp.toPx())
            }
        } else Modifier
        Box(
            Modifier.fillMaxWidth().safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                header.then(headerDepth)
                    .then(if (confirmSkip) Modifier.clearAndSetSemantics {} else Modifier),
            ) {
                pages.AnimatedVisibility(
                    visible = { it != Step.Welcome },
                    modifier = Modifier.align(Alignment.CenterStart),
                    enter = EnterTransition.None,
                    exit = ExitTransition.None,
                ) {
                    val backArrow = Modifier.sharedElement(
                        rememberSharedContentState("navigation"), this,
                        boundsTransform = BoundsTransform { _, _ -> tween(390, easing = NavProgrammaticEasing) },
                    )
                    GuideArrow(controlBackdrop, arrowRotation, "返回", backArrow) {
                        if (step != Step.Welcome) back()
                    }
                }
                pages.AnimatedVisibility(
                    visible = { !it.hasLargeBrand },
                    modifier = Modifier.align(Alignment.Center),
                    enter = EnterTransition.None,
                    exit = ExitTransition.None,
                ) {
                    Row(
                        Modifier.padding(horizontal = 64.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            brandBounds(
                                "icon", this@AnimatedVisibility,
                                if (pages.targetState.hasLargeBrand) 500 else 415,
                            ),
                        ) { AppIcon(28.dp) }
                        Text(
                            stringResource(R.string.app_name),
                            brandBounds(
                                "name", this@AnimatedVisibility,
                                if (pages.targetState.hasLargeBrand) 415 else 500,
                            ),
                            style = MiuixTheme.textStyles.headline1,
                            color = colors.onSurface,
                        )
                    }
                }
            }
            Box(
                header.graphicsLayer {
                    if (skipDepth > 0.001f) {
                        val s = 1f - 0.032f * skipDepth
                        scaleX = s
                        scaleY = s
                        alpha = 1f - 0.35f * skipDepth
                        renderEffect = guideBlur(skipDepth * 2.5.dp.toPx())
                    }
                },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(
                    "${step.ordinal + 1} / ${Step.entries.size}",
                    Modifier.guideGlass(controlBackdrop, 16.dp, colors.onSurface).widthIn(min = 56.dp)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                    style = MiuixTheme.textStyles.footnote1.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
        // Dismissal morphs back to the capsule; confirming dissolves directly into the finish step.
        if (step == Step.Activation || confirmingSkip) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val v = confirmExit.value
                    if (v > 0f) {
                        alpha = 1f - v
                        scaleX = 1f + 0.03f * v
                        scaleY = scaleX
                        renderEffect = guideBlur(v * 8.dp.toPx())
                    }
                },
            ) {
                SkipRootPopup(
                    show = confirmSkip,
                    anchor = skipAnchor,
                    backdrop = activationBackdrop,
                    onDismiss = { if (!confirmingSkip) confirmSkip = false },
                    onConfirm = {
                        if (confirmSkip && !confirmingSkip && step == Step.Activation) {
                            skippedToFinish = true
                            confirmingSkip = true
                            step = Step.Finish
                        }
                    },
                )
            }
        }
    }
}

internal const val GuideGlassAlpha = 0.68f

private fun Modifier.guideRim(
    corner: Dp,
    tint: Color,
    textOffset: Dp = 0.dp,
    arrowRotation: State<Float>? = null,
) = drawWithCache {
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = minOf(corner.toPx(), size.minDimension / 2f)
    val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
    val shift = textOffset.toPx() * direction
    val color = lerp(tint, Color.White, if (tint.luminance() < 0.08f) 0.68f else 0.22f)
    val focus = if (arrowRotation == null) Offset(center.x + shift, 0f)
        else Offset(center.x - direction * radius, center.y)
    fun reflection(at: Offset, spread: Float) = Brush.radialGradient(
        0f to color.copy(alpha = 0.52f * tint.alpha),
        0.55f to color.copy(alpha = 0.19f * tint.alpha),
        1f to color.copy(alpha = 0f),
        center = at, radius = spread.coerceAtLeast(1f),
    )
    val highlight = reflection(focus, center.x - abs(shift))
    val echo = reflection(center * 2f - focus, center.x * 0.85f)
    val rim = Stroke(0.9.dp.toPx())
    val glow = Stroke(2.4.dp.toPx())
    onDrawWithContent {
        drawContent()
        fun reflect(brush: Brush, stroke: Stroke, alpha: Float) {
            val inset = stroke.width / 2
            drawRoundRect(
                brush, Offset(inset, inset), Size(size.width - stroke.width, size.height - stroke.width),
                CornerRadius(radius - inset), alpha = alpha, style = stroke,
            )
        }
        rotate(arrowRotation?.value ?: 0f) {
            reflect(highlight, glow, 0.2f)
            reflect(highlight, rim, 1f)
            reflect(echo, rim, 0.42f)
        }
    }
}

@Composable
private fun Modifier.guideGlass(backdrop: Backdrop?, radius: Dp, tint: Color, textOffset: Dp = 0.dp): Modifier {
    val panel = guideRim(radius, tint, textOffset)
    if (backdrop == null) return panel.background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = GuideGlassAlpha), CircleShape)
    val shape = remember(radius) { GlassShape(radius) }
    return panel.glassShadow(shape, GlassShadows.Low).glass(
        backdrop = backdrop, shape = shape, alpha = GuideGlassAlpha,
        material = GlassBottomSheetDefaults.material(),
        stroke = GlassBottomSheetDefaults.stroke(),
        shading = false,
    )
}

@Composable
private fun GuideArrow(
    backdrop: Backdrop?,
    rotation: State<Float>,
    description: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val tint = MiuixTheme.colorScheme.onSurface
    GlassIconButton(
        onClick = onClick, modifier = modifier.guideRim(24.dp, tint, arrowRotation = rotation),
        backdrop = backdrop, surfaceAlpha = GuideGlassAlpha,
        material = GlassBottomSheetDefaults.material(), stroke = GlassBottomSheetDefaults.stroke(),
        shadow = GlassShadows.Low,
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, description, Modifier.graphicsLayer { rotationZ = rotation.value }, tint = tint)
    }
}

@Composable
private fun SharedTransitionScope.brandBounds(key: String, visibility: AnimatedVisibilityScope, duration: Int): Modifier =
    Modifier.sharedBounds(
        rememberSharedContentState(key), visibility,
        boundsTransform = BoundsTransform { _, _ -> tween(duration, easing = NavProgrammaticEasing) },
        resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(120, delayMillis = 60)),
    )

private fun guideBlur(radius: Float) = if (radius < 0.5f) null else BlurEffect(radius, radius, TileMode.Decal)

@Composable
private fun AnimatedContentScope.contentMotion(forward: Boolean, delay: Int, travel: Float): Modifier {
    val progress = transition.animateFloat(
        transitionSpec = {
            if (targetState == EnterExitState.Visible) tween(360, delayMillis = delay, easing = LinearOutSlowInEasing)
            else tween(115)
        },
        label = "引导内容",
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> 1f
            EnterExitState.Visible -> 0f
            EnterExitState.PostExit -> -1f
        }
    }
    return Modifier.graphicsLayer {
        val value = progress.value
        val distance = abs(value)
        alpha = 1f - distance
        translationX = (if (forward) travel else -travel).dp.toPx() * value
        translationY = 12.dp.toPx() * distance
        scaleX = 1f - distance * 0.035f
        scaleY = scaleX
        renderEffect = guideBlur(distance * 10.dp.toPx())
    }
}

@Composable
internal fun GuideButton(
    onClick: () -> Unit,
    modifier: Modifier,
    backdrop: Backdrop?,
    enabled: Boolean = true,
    textOffset: Dp = 0.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val foreground = MiuixTheme.colorScheme.onSurface
    val colors = GlassDialogButtonDefaults.buttonColors().copy(
        color = Color.Transparent, disabledColor = Color.Transparent,
        contentColor = foreground, disabledContentColor = foreground.copy(alpha = 0.55f),
    )
    val tint = if (enabled) colors.contentColor else colors.disabledContentColor
    GlassDialogButton(
        onClick = onClick, enabled = enabled, colors = colors,
        modifier = modifier.guideGlass(backdrop, 24.dp, tint, textOffset),
        cornerRadius = 24.dp, minHeight = 48.dp, insideMargin = PaddingValues(horizontal = 8.dp),
        content = content,
    )
}

@Composable
internal fun GuidePage(
    onContinue: () -> Unit,
    motion: GuideMotion,
    heading: (@Composable () -> Unit)? = null,
    arrowRotation: State<Float>? = null,
    finish: Boolean = false,
    label: String = if (finish) "进入 ApplePods" else "继续",
    skipAnchor: GlassPopupAnchor? = null,
    enabled: Boolean = true,
    onRefresh: (() -> Unit)? = null,
    checking: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).fillMaxWidth().then(motion.contentDepth).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 34.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (heading == null) {
                Arrangement.spacedBy(0.dp, BiasAlignment.Vertical(-0.3f))
            } else Arrangement.Top,
        ) {
            if (heading == null) {
                content()
            } else {
                Column(motion.heading, horizontalAlignment = Alignment.CenterHorizontally) { heading() }
                Column(motion.body.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, content = content)
            }
        }
        if (arrowRotation != null) {
            GuideArrow(
                motion.backdrop, arrowRotation, "继续",
                Modifier.padding(top = 10.dp, bottom = 22.dp).then(motion.controls), onClick = onContinue,
            )
            return@Column
        }
        Row(
            motion.controls.padding(horizontal = 16.dp).widthIn(
                max = when {
                    onRefresh != null -> SkipPopupWidth
                    finish -> 176.dp
                    else -> 124.dp
                },
            ).fillMaxWidth()
                .padding(top = 10.dp, bottom = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // A centered label-and-icon row shifts the label by half the icon and gap.
            val iconSpace = 24.dp
            if (onRefresh != null) {
                var turns by remember { mutableIntStateOf(0) }
                val angle by animateFloatAsState(turns * 360f, tween(450), label = "重新检测")
                GuideButton(
                    onClick = { turns++; onRefresh() },
                    modifier = Modifier.weight(1f).then(motion.refreshModifier), backdrop = motion.backdrop,
                    enabled = !checking && !motion.hideRefresh, textOffset = iconSpace / 2,
                ) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(18.dp).rotate(angle))
                    Spacer(Modifier.width(iconSpace - 18.dp))
                    Text(if (checking) "检测中…" else "重新检测", style = MiuixTheme.textStyles.body1)
                }
            }
            val anchor = if (skipAnchor == null) Modifier else Modifier.glassPopupAnchor(skipAnchor, 24.dp, floating = true)
            GuideButton(
                onClick = onContinue, modifier = Modifier.weight(1f).then(anchor), backdrop = motion.backdrop,
                enabled = enabled && !checking, textOffset = if (finish) 0.dp else -iconSpace / 2,
            ) {
                GuideActionLabel(label, finish)
            }
        }
    }
}

@Composable
internal fun GuideActionLabel(label: String, finish: Boolean = false) {
    Text(label, style = MiuixTheme.textStyles.body1)
    if (!finish) {
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp))
    }
}

@Composable
internal fun GuideTitle(icon: ImageVector, title: String) {
    Icon(icon, null, Modifier.size(64.dp), tint = MiuixTheme.colorScheme.onSurface)
    Spacer(Modifier.height(20.dp))
    Text(title, style = MiuixTheme.textStyles.title2, textAlign = TextAlign.Center)
    Spacer(Modifier.height(38.dp))
}

@Composable
internal fun GuideSummary(text: String) {
    Text(
        text, Modifier.padding(top = 12.dp), style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center,
    )
}

@Composable
private fun Acknowledgement(checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (checked) colors.onSurface.copy(alpha = 0.18f) else colors.surfaceVariant)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "我已阅读并了解免费声明", Modifier.weight(1f),
            color = colors.onSurface, style = MiuixTheme.textStyles.body1,
        )
        val circle = Modifier.size(24.dp)
        if (checked) {
            Icon(Icons.Default.Check, null, circle.background(colors.onSurface, CircleShape).padding(3.dp), tint = colors.surface)
        } else {
            Spacer(circle.border(1.5.dp, colors.onSurfaceVariantSummary, CircleShape))
        }
    }
}

@Preview(name = "引导 · 浅色", showBackground = true)
@Composable
private fun OnboardingLightPreview() {
    ApplePodsTheme(darkTheme = false) { OnboardingScreen {} }
}

@Preview(name = "引导 · 深色", showBackground = true)
@Composable
private fun OnboardingDarkPreview() {
    ApplePodsTheme(darkTheme = true) { OnboardingScreen {} }
}
