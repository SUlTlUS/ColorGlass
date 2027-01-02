package dev.glass.soundbar

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.liquidglass.GlassBackdropProvider
import dev.liquidglass.GlassButton
import dev.liquidglass.GlassDialog
import dev.liquidglass.GlassDialogAction
import dev.liquidglass.backdrop.backdrops.LayerBackdrop
import dev.liquidglass.backdrop.backdrops.layerBackdrop
import dev.liquidglass.backdrop.backdrops.rememberCanvasBackdrop
import dev.liquidglass.backdrop.backdrops.rememberLayerBackdrop
import dev.liquidglass.coui.CouiToolbar
import dev.liquidglass.ios27.Ios27AndroidDesignBehavior
import dev.liquidglass.ios27.Ios27ListRow
import dev.liquidglass.ios27.Ios27ListSection
import dev.liquidglass.ios27.Ios27PageContent
import dev.liquidglass.ios27.Ios27Tokens
import dev.liquidglass.ios27.LocalIos27ListTypography
import dev.liquidglass.ios27.LocalIos27PageColors
import kotlin.math.roundToInt

enum class LiquidGlassFeature(val key: String) {
    VOLUME_PANEL("volume"),
    NOTIFICATION("notification"),
    HEADS_UP("heads_up"),
    FLUID_CLOUD("fluid_cloud"),
    CONTROL_CENTER("control_center"),
    LOCKSCREEN("lockscreen"),
    LAUNCHER("launcher"),
    RECENTS("recents");

    companion object {
        fun fromKey(key: String?): LiquidGlassFeature =
            entries.firstOrNull { it.key == key } ?: NOTIFICATION
    }
}

/**
 * Secondary host Activity for per-feature Liquid Glass switch and parameter controls.
 */
class LiquidGlassFeatureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.isForceDarkAllowed = false
        val feature = LiquidGlassFeature.fromKey(intent.getStringExtra(EXTRA_FEATURE))
        setContent {
            val dark = isSystemInDarkTheme()
            SettingsAppearanceHost(this) {
                CompositionLocalProvider(LocalIos27ListTypography provides SettingsListTypography) {
                    SettingsPageTheme(dark) {
                        ConfigureSoundbarSystemBars(this, dark)
                        LiquidGlassFeaturePage(feature = feature, dark = dark, onBack = { finish() })
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_FEATURE = "liquid_glass_feature"

        fun createIntent(context: Context, feature: LiquidGlassFeature): Intent =
            Intent(context, LiquidGlassFeatureActivity::class.java)
                .putExtra(EXTRA_FEATURE, feature.key)
    }
}

@Composable
private fun LiquidGlassFeaturePage(feature: LiquidGlassFeature, dark: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalIos27PageColors.current
    val native = LocalSettingsAppearance.current.native != null
    val systemDensity = LocalDensity.current
    val topInset = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val scrollState = rememberScrollState()
    val pageBackdrop = if (native) {
        rememberCanvasBackdrop { drawRect(colors.page) }
    } else {
        rememberLayerBackdrop { drawRect(colors.page); drawContent() }
    }

    var settings by remember { mutableStateOf(PanelSettings.local(context)) }
    val banner = feature == LiquidGlassFeature.HEADS_UP
    var ccPctColorVisible by rememberSaveable { mutableStateOf(false) }
    var ccPctColorRequest by rememberSaveable { mutableIntStateOf(0) }
    var clockFormatDialogVisible by rememberSaveable { mutableStateOf(false) }
    var clockFormatDraft by rememberSaveable { mutableStateOf("") }
    var carrierDialogVisible by rememberSaveable { mutableStateOf(false) }
    var carrierDraft by rememberSaveable { mutableStateOf("") }
    fun saveSettings(value: PanelSettings) {
        settings = value
        PanelSettings.save(context, value)
    }
    DisposableEffect(Unit) {
        val listener: () -> Unit = { settings = PanelSettings.local(context) }
        PanelSettings.addLocalListener(listener)
        onDispose { PanelSettings.removeLocalListener(listener) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            postTestHeadsUpNotification(context)
        } else {
            Toast.makeText(context, R.string.test_heads_up_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }
    val triggerTestHeadsUp: () -> Unit = {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            postTestHeadsUpNotification(context)
        } else {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val titleRes = when (feature) {
        LiquidGlassFeature.VOLUME_PANEL -> R.string.volume_panel_title
        LiquidGlassFeature.NOTIFICATION -> R.string.notification_liquid_glass_title
        LiquidGlassFeature.HEADS_UP -> R.string.heads_up_liquid_glass_title
        LiquidGlassFeature.FLUID_CLOUD -> R.string.fluid_cloud_liquid_glass_title
        LiquidGlassFeature.CONTROL_CENTER -> R.string.control_center_liquid_glass_title
        LiquidGlassFeature.LOCKSCREEN -> R.string.lockscreen_liquid_glass_title
        LiquidGlassFeature.LAUNCHER -> R.string.launcher_liquid_glass_title
        LiquidGlassFeature.RECENTS -> R.string.recents_liquid_glass_title
    }
    val title = stringResource(titleRes)
    val backLabel = stringResource(R.string.cd_back)

    Box(
        Modifier.fillMaxSize().background(colors.page)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        Ios27AndroidDesignBehavior(systemDensity) {
            Box(Modifier.fillMaxSize()) {
                val source = if (native) Modifier else Modifier.layerBackdrop(pageBackdrop as LayerBackdrop)
                Box(Modifier.fillMaxSize().background(colors.page).then(source)) {
                    Ios27PageContent(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(top = topInset + 64.dp, bottom = 32.dp),
                    ) {
                        Spacer(Modifier.height(10.dp))
                        val openFeatureGlass: () -> Unit = {
                            context.startActivity(
                                LiquidGlassActivity.createIntent(
                                    context,
                                    LiquidGlassConfigTarget.fromFeature(feature),
                                ),
                            )
                        }
                        when (feature) {
                            LiquidGlassFeature.VOLUME_PANEL -> {
                                Ios27ListSection {
                                    SettingSwitchRow(
                                        title = stringResource(R.string.volume_panel_title),
                                        checked = settings.liquidGlassMaterial,
                                    ) { saveSettings(settings.copy(liquidGlassMaterial = it)) }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_liquid_glass_params)) {
                                    Ios27ListRow(
                                        title = stringResource(R.string.liquid_glass_page_title),
                                        detail = featureLiquidGlassDetail(settings, feature),
                                        onClick = openFeatureGlass,
                                    )
                                }
                                FeatureRadiusSection(settings, feature, ::saveSettings)
                            }
                            LiquidGlassFeature.NOTIFICATION -> {
                                Ios27ListSection {
                                    SettingSwitchRow(
                                        title = stringResource(R.string.notification_liquid_glass_title),
                                        checked = settings.notificationLiquidGlass,
                                    ) { saveSettings(settings.copy(notificationLiquidGlass = it)) }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_liquid_glass_params)) {
                                    Ios27ListRow(
                                        title = stringResource(R.string.liquid_glass_page_title),
                                        detail = featureLiquidGlassDetail(settings, feature),
                                        onClick = openFeatureGlass,
                                    )
                                }
                                FeatureRadiusSection(settings, feature, ::saveSettings)
                                ShadeBackdropControlsSection(
                                    settings = settings,
                                    title = stringResource(R.string.shared_shade_backdrop),
                                    onChange = ::saveSettings,
                                )
                            }
                            LiquidGlassFeature.CONTROL_CENTER -> {
                                Ios27ListSection {
                                    val toggleRows = buildList<Int> {
                                        add(0)
                                        add(1)
                                        if (settings.controlCenterLiquidGlass) {
                                            add(2)
                                            add(3)
                                            add(4)
                                        }
                                    }
                                    SettingsListRows(toggleRows) { idx ->
                                        when (idx) {
                                            0 -> SettingSwitchRow(
                                                title = stringResource(R.string.control_center_liquid_glass_title),
                                                checked = settings.controlCenterLiquidGlass,
                                            ) { saveSettings(settings.copy(controlCenterLiquidGlass = it)) }
                                            1 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_round_small_tiles),
                                                checked = settings.controlCenterRoundSmallTiles,
                                            ) { saveSettings(settings.copy(controlCenterRoundSmallTiles = it)) }
                                            2 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_top_buttons_glass),
                                                checked = settings.controlCenterTopButtonsGlass,
                                            ) { saveSettings(settings.copy(controlCenterTopButtonsGlass = it)) }
                                            3 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_sliders_and_devices_glass),
                                                checked = settings.controlCenterSlidersAndDevicesGlass,
                                            ) { saveSettings(settings.copy(controlCenterSlidersAndDevicesGlass = it)) }
                                            else -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_secondary_pages_glass),
                                                checked = settings.controlCenterSecondaryPagesGlass,
                                            ) { saveSettings(settings.copy(controlCenterSecondaryPagesGlass = it)) }
                                        }
                                    }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_liquid_glass_params)) {
                                    Ios27ListRow(
                                        title = stringResource(R.string.liquid_glass_page_title),
                                        detail = featureLiquidGlassDetail(settings, feature),
                                        onClick = openFeatureGlass,
                                    )
                                }
                                FeatureRadiusSection(settings, feature, ::saveSettings)
                                ShadeBackdropControlsSection(
                                    settings = settings,
                                    title = stringResource(R.string.shared_shade_backdrop),
                                    onChange = ::saveSettings,
                                )
                                Ios27ListSection(title = stringResource(R.string.section_control_center_header)) {
                                    val headerRows = buildList<Int> {
                                        add(0)
                                        if (!settings.hideControlCenterCarrier) add(1)
                                        add(2)
                                        add(3)
                                    }
                                    SettingsListRows(headerRows) { idx ->
                                        when (idx) {
                                            0 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_hide_control_center_carrier),
                                                checked = settings.hideControlCenterCarrier,
                                            ) { saveSettings(settings.copy(hideControlCenterCarrier = it)) }
                                            1 -> Ios27ListRow(
                                                title = stringResource(R.string.row_custom_control_center_carrier),
                                                detail = settings.customControlCenterCarrier.ifBlank {
                                                    stringResource(R.string.control_center_clock_format_default)
                                                },
                                                onClick = {
                                                    carrierDraft = settings.customControlCenterCarrier
                                                    carrierDialogVisible = true
                                                },
                                            )
                                            2 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_hide_control_center_edit_button),
                                                checked = settings.hideControlCenterEditButton,
                                            ) { saveSettings(settings.copy(hideControlCenterEditButton = it)) }
                                            else -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_hide_control_center_settings_button),
                                                checked = settings.hideControlCenterSettingsButton,
                                            ) { saveSettings(settings.copy(hideControlCenterSettingsButton = it)) }
                                        }
                                    }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_control_center_clock)) {
                                    SettingsListRows(listOf(0, 1, 2, 3)) { idx ->
                                        when (idx) {
                                            0 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_status_bar_clock_enabled),
                                                checked = settings.statusBarClockEnabled,
                                            ) { saveSettings(settings.copy(statusBarClockEnabled = it)) }
                                            1 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_clock_show_seconds),
                                                checked = settings.controlCenterClockShowSeconds,
                                            ) { saveSettings(settings.copy(controlCenterClockShowSeconds = it)) }
                                            2 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_clock_center_colon),
                                                checked = settings.controlCenterClockCenterColon,
                                            ) { saveSettings(settings.copy(controlCenterClockCenterColon = it)) }
                                            else -> Ios27ListRow(
                                                title = stringResource(R.string.row_control_center_clock_format),
                                                detail = settings.controlCenterClockFormat.replace("\n", " · ").ifBlank {
                                                    stringResource(R.string.control_center_clock_format_default)
                                                },
                                                onClick = {
                                                    clockFormatDraft = settings.controlCenterClockFormat
                                                    clockFormatDialogVisible = true
                                                },
                                            )
                                        }
                                    }
                                }
                                var ccPctOpacity by remember(settings.controlCenterPercentageOpacity) {
                                    mutableStateOf(settings.controlCenterPercentageOpacity)
                                }
                                var ccSliderOpacity by remember(settings.controlCenterSliderOpacity) {
                                    mutableStateOf(settings.controlCenterSliderOpacity)
                                }
                                val showCcPctControls = settings.showControlCenterBrightnessPercentage ||
                                    settings.showControlCenterVolumePercentage
                                Ios27ListSection(title = stringResource(R.string.section_control_center_sliders)) {
                                    val ccRows = buildList<Int> {
                                        add(0)
                                        add(1)
                                        if (showCcPctControls) {
                                            add(2)
                                            add(3)
                                            if (settings.controlCenterPercentageColor != null) add(4)
                                        }
                                        add(5)
                                    }
                                    SettingsListRows(ccRows) { idx ->
                                        when (idx) {
                                            0 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_brightness_percentage),
                                                checked = settings.showControlCenterBrightnessPercentage,
                                            ) { saveSettings(settings.copy(showControlCenterBrightnessPercentage = it)) }
                                            1 -> SettingSwitchRow(
                                                title = stringResource(R.string.switch_control_center_volume_percentage),
                                                checked = settings.showControlCenterVolumePercentage,
                                            ) { saveSettings(settings.copy(showControlCenterVolumePercentage = it)) }
                                            2 -> SettingsSlider(
                                                title = stringResource(
                                                    R.string.slider_control_center_percentage_opacity,
                                                    (ccPctOpacity * 100f).roundToInt(),
                                                ),
                                                value = ccPctOpacity,
                                                defaultValue = PanelSettings.DEFAULT_VOLUME_PERCENTAGE_OPACITY,
                                                onValueChange = { ccPctOpacity = it },
                                                onValueChangeFinished = {
                                                    saveSettings(settings.copy(controlCenterPercentageOpacity = ccPctOpacity))
                                                },
                                                onReset = {
                                                    ccPctOpacity = PanelSettings.DEFAULT_VOLUME_PERCENTAGE_OPACITY
                                                    saveSettings(
                                                        settings.copy(
                                                            controlCenterPercentageOpacity = PanelSettings.DEFAULT_VOLUME_PERCENTAGE_OPACITY,
                                                        ),
                                                    )
                                                },
                                            )
                                            3 -> PercentageTextColorRow(
                                                title = stringResource(R.string.row_control_center_percentage_color),
                                                color = settings.controlCenterPercentageColor,
                                                defaultLabel = stringResource(R.string.percentage_color_default_white),
                                                onClick = {
                                                    ccPctColorRequest++
                                                    ccPctColorVisible = true
                                                },
                                            )
                                            4 -> Ios27ListRow(
                                                title = stringResource(R.string.percentage_color_reset),
                                                disclosure = false,
                                                onClick = { saveSettings(settings.copy(controlCenterPercentageColor = null)) },
                                            )
                                            else -> SettingsSlider(
                                                title = stringResource(
                                                    R.string.slider_control_center_opacity,
                                                    (ccSliderOpacity * 100f).roundToInt(),
                                                ),
                                                value = ccSliderOpacity,
                                                defaultValue = PanelSettings.DEFAULT_CONTROL_CENTER_SLIDER_OPACITY,
                                                onValueChange = { ccSliderOpacity = it },
                                                onValueChangeFinished = {
                                                    saveSettings(settings.copy(controlCenterSliderOpacity = ccSliderOpacity))
                                                },
                                                onReset = {
                                                    ccSliderOpacity = PanelSettings.DEFAULT_CONTROL_CENTER_SLIDER_OPACITY
                                                    saveSettings(
                                                        settings.copy(
                                                            controlCenterSliderOpacity = PanelSettings.DEFAULT_CONTROL_CENTER_SLIDER_OPACITY,
                                                        ),
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            LiquidGlassFeature.HEADS_UP, LiquidGlassFeature.FLUID_CLOUD -> {
                                Ios27ListSection {
                                    SettingSwitchRow(
                                        title = title,
                                        checked = if (banner) settings.headsUpLiquidGlass else settings.fluidCloudLiquidGlass,
                                    ) { enabled ->
                                        saveSettings(if (banner) settings.copy(headsUpLiquidGlass = enabled)
                                            else settings.copy(fluidCloudLiquidGlass = enabled))
                                    }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_liquid_glass_params)) {
                                    SettingsListRows(if (banner) listOf(0, 1) else listOf(0)) { idx ->
                                        when (idx) {
                                            0 -> Ios27ListRow(
                                                title = stringResource(R.string.liquid_glass_page_title),
                                                detail = featureLiquidGlassDetail(settings, feature),
                                                onClick = openFeatureGlass,
                                            )
                                            else -> Ios27ListRow(
                                                title = stringResource(R.string.test_heads_up_action),
                                                onClick = triggerTestHeadsUp,
                                            )
                                        }
                                    }
                                }
                                FeatureRadiusSection(settings, feature, ::saveSettings)
                                if (!banner) {
                                    var editPlayer by rememberSaveable { mutableStateOf(true) }
                                    CloudEffectSection(
                                        player = editPlayer,
                                        onTargetChange = { editPlayer = it },
                                        effects = if (editPlayer) settings.fluidCloudEffect else settings.otherFluidCloudEffect,
                                    ) {
                                        saveSettings(if (editPlayer) settings.copy(fluidCloudEffect = it)
                                            else settings.copy(otherFluidCloudEffect = it))
                                    }
                                }
                            }
                            LiquidGlassFeature.LOCKSCREEN -> {
                                Ios27ListSection {
                                    SettingSwitchRow(
                                        title = stringResource(R.string.lockscreen_liquid_glass_title),
                                        checked = settings.lockscreenLiquidGlass,
                                    ) { saveSettings(settings.copy(lockscreenLiquidGlass = it)) }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_liquid_glass_params)) {
                                    Ios27ListRow(
                                        title = stringResource(R.string.liquid_glass_page_title),
                                        detail = featureLiquidGlassDetail(settings, feature),
                                        onClick = openFeatureGlass,
                                    )
                                }
                                FeatureRadiusSection(settings, feature, ::saveSettings)
                            }
                            LiquidGlassFeature.LAUNCHER -> {
                                Ios27ListSection {
                                    SettingSwitchRow(
                                        title = stringResource(R.string.launcher_liquid_glass_title),
                                        checked = settings.launcherLiquidGlass,
                                    ) { saveSettings(settings.copy(launcherLiquidGlass = it)) }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_liquid_glass_params)) {
                                    Ios27ListRow(
                                        title = stringResource(R.string.liquid_glass_page_title),
                                        detail = featureLiquidGlassDetail(settings, feature),
                                        onClick = openFeatureGlass,
                                    )
                                }
                                FeatureRadiusSection(settings, feature, ::saveSettings)
                            }
                            LiquidGlassFeature.RECENTS -> {
                                Ios27ListSection {
                                    SettingSwitchRow(
                                        title = stringResource(R.string.recents_liquid_glass_title),
                                        checked = settings.recentsLiquidGlass,
                                    ) { saveSettings(settings.copy(recentsLiquidGlass = it)) }
                                }
                                Ios27ListSection(title = stringResource(R.string.section_liquid_glass_params)) {
                                    Ios27ListRow(
                                        title = stringResource(R.string.liquid_glass_page_title),
                                        detail = featureLiquidGlassDetail(settings, feature),
                                        onClick = openFeatureGlass,
                                    )
                                }
                                FeatureRadiusSection(settings, feature, ::saveSettings)
                                ShadeBackdropControlsSection(
                                    title = stringResource(R.string.recents_backdrop_title),
                                    settings = settings.copy(
                                        shadeOverlayTone = settings.recentsBackdropTone,
                                        shadeBackdropOpacity = settings.recentsBackdropOpacity,
                                        shadeBlurScale = settings.recentsBackdropBlurScale,
                                    ),
                                ) { backdrop ->
                                    saveSettings(settings.copy(
                                        recentsBackdropTone = backdrop.shadeOverlayTone,
                                        recentsBackdropOpacity = backdrop.shadeBackdropOpacity,
                                        recentsBackdropBlurScale = backdrop.shadeBlurScale,
                                    ))
                                }
                            }
                        }
                    }
                }
                SettingsTopProgressiveBlur(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    backdrop = if (native) null else pageBackdrop,
                    scrollState = scrollState,
                    isLightTheme = !dark,
                    surfaceColor = colors.page,
                    appBarHeight = topInset,
                )
                if (native) {
                    CouiToolbar(
                        title = title,
                        onNavigationClick = onBack,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(top = topInset),
                    )
                } else {
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(top = topInset + 6.dp, start = 16.dp, end = 16.dp)
                            .height(44.dp),
                    ) {
                        GlassButton(
                            onClick = onBack,
                            backdrop = pageBackdrop,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .size(44.dp)
                                .semantics { contentDescription = backLabel },
                            height = 44.dp,
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = null,
                                tint = colors.label,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Text(
                            text = title,
                            color = colors.label,
                            style = Ios27Tokens.Type.Headline,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
                androidx.compose.runtime.key(ccPctColorRequest) {
                    PercentageTextColorPicker(
                        visible = ccPctColorVisible,
                        initialColor = settings.controlCenterPercentageColor,
                        dark = dark,
                        backdrop = pageBackdrop,
                        onSave = { saveSettings(settings.copy(controlCenterPercentageColor = it)) },
                        onDismiss = { ccPctColorVisible = false },
                    )
                }
                val cancelText = stringResource(R.string.dialog_cancel)
                val clearText = stringResource(R.string.control_center_clock_format_clear)
                val confirmText = stringResource(R.string.liquid_glass_save_preset_confirm)
                val formatTitle = stringResource(R.string.row_control_center_clock_format)
                val formatHint = stringResource(R.string.control_center_clock_format_hint)
                val formatPlaceholder = stringResource(R.string.control_center_clock_format_placeholder)
                val formatPresetsLabel = stringResource(R.string.control_center_clock_format_presets)
                val formatTokensLabel = stringResource(R.string.control_center_clock_format_tokens)
                val newlineLabel = stringResource(R.string.control_center_clock_format_newline)
                val dialogActions = buildList {
                    add(GlassDialogAction(cancelText, onClick = { clockFormatDialogVisible = false }))
                    if (clockFormatDraft.isNotBlank() || settings.controlCenterClockFormat.isNotBlank()) {
                        add(
                            GlassDialogAction(clearText, onClick = {
                                clockFormatDraft = ""
                                saveSettings(settings.copy(controlCenterClockFormat = ""))
                                clockFormatDialogVisible = false
                            }),
                        )
                    }
                    add(
                        GlassDialogAction(confirmText, onClick = {
                            saveSettings(
                                settings.copy(
                                    controlCenterClockFormat = ControlCenterClockPolicy.sanitizeFormat(clockFormatDraft),
                                ),
                            )
                            clockFormatDialogVisible = false
                        }),
                    )
                }
                val presets = listOf(
                    "00:07" to "HH:mm",
                    "00:07:32" to "HH:mm:ss",
                    stringResource(R.string.control_center_clock_preset_ampm) to "a hh:mm",
                    stringResource(R.string.control_center_clock_preset_date) to "MM/dd E HH:mm",
                    stringResource(R.string.control_center_clock_preset_weather) to "HH:mm {weather} {temp}°",
                    stringResource(R.string.control_center_clock_preset_weather_range) to "HH:mm {weather} {low}~{high}°",
                    stringResource(R.string.control_center_clock_preset_multiline_label) to
                        stringResource(R.string.control_center_clock_preset_multiline_pattern),
                )
                val sampleWeather = ClockWeatherSnapshot.SAMPLE.copy(
                    weather = stringResource(R.string.control_center_clock_sample_weather),
                    city = stringResource(R.string.control_center_clock_sample_city),
                )
                val tokens = listOf(
                    "HH" to "HH",
                    "hh" to "hh",
                    "mm" to "mm",
                    "ss" to "ss",
                    "yy" to "yy",
                    "MM" to "MM",
                    "dd" to "dd",
                    "E" to "E",
                    "{feel}" to "{feel}",
                    "{temp}" to "{temp}",
                    "{weather}" to "{weather}",
                    "{low}~{high}" to "{low}~{high}",
                    "{city}" to "{city}",
                    newlineLabel to "\n",
                )
                GlassBackdropProvider(pageBackdrop) {
                    GlassDialog(
                        visible = clockFormatDialogVisible,
                        dark = dark,
                        title = formatTitle,
                        onDismissRequest = { clockFormatDialogVisible = false },
                        actions = dialogActions,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val preview = ControlCenterClockPolicy.previewFormat(
                                pattern = clockFormatDraft,
                                centerColon = settings.controlCenterClockCenterColon,
                                weather = sampleWeather,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f))
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = preview,
                                    color = colors.label,
                                    style = Ios27Tokens.Type.Body.copy(lineHeight = 20.sp),
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                if (clockFormatDraft.isEmpty()) {
                                    Text(
                                        text = formatPlaceholder,
                                        color = colors.secondaryLabel,
                                        style = Ios27Tokens.Type.Body,
                                    )
                                }
                                BasicTextField(
                                    value = clockFormatDraft,
                                    onValueChange = { next ->
                                        clockFormatDraft = next
                                            .replace("\r\n", "\n")
                                            .replace('\r', '\n')
                                            .take(ControlCenterClockPolicy.MAX_FORMAT_LENGTH)
                                    },
                                    singleLine = false,
                                    minLines = 2,
                                    maxLines = ControlCenterClockPolicy.MAX_LINES,
                                    textStyle = Ios27Tokens.Type.Body.copy(color = colors.label),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = formatHint,
                                color = colors.secondaryLabel,
                                style = Ios27Tokens.Type.Footnote,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = formatPresetsLabel,
                                color = colors.secondaryLabel,
                                style = Ios27Tokens.Type.Footnote,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                presets.forEach { (label, value) ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(colors.accent.copy(alpha = if (dark) 0.22f else 0.14f))
                                            .clickable { clockFormatDraft = value }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            color = colors.accent,
                                            style = Ios27Tokens.Type.Footnote,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = formatTokensLabel,
                                color = colors.secondaryLabel,
                                style = Ios27Tokens.Type.Footnote,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                tokens.forEach { (label, insert) ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f))
                                            .clickable {
                                                val next = clockFormatDraft + insert
                                                if (next.length <= ControlCenterClockPolicy.MAX_FORMAT_LENGTH) {
                                                    clockFormatDraft = next
                                                }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            color = colors.label,
                                            style = Ios27Tokens.Type.Footnote,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val carrierTitle = stringResource(R.string.row_custom_control_center_carrier)
                val carrierHint = stringResource(R.string.custom_control_center_carrier_hint)
                val carrierPlaceholder = stringResource(R.string.custom_control_center_carrier_placeholder)
                val carrierActions = buildList {
                    add(GlassDialogAction(cancelText, onClick = { carrierDialogVisible = false }))
                    if (carrierDraft.isNotBlank() || settings.customControlCenterCarrier.isNotBlank()) {
                        add(
                            GlassDialogAction(clearText, onClick = {
                                carrierDraft = ""
                                saveSettings(settings.copy(customControlCenterCarrier = ""))
                                carrierDialogVisible = false
                            }),
                        )
                    }
                    add(
                        GlassDialogAction(confirmText, onClick = {
                            saveSettings(
                                settings.copy(
                                    customControlCenterCarrier = ControlCenterCarrierPolicy.sanitizeCarrierName(carrierDraft),
                                ),
                            )
                            carrierDialogVisible = false
                        }),
                    )
                }
                GlassBackdropProvider(pageBackdrop) {
                    GlassDialog(
                        visible = carrierDialogVisible,
                        dark = dark,
                        title = carrierTitle,
                        onDismissRequest = { carrierDialogVisible = false },
                        actions = carrierActions,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = carrierHint,
                                color = colors.secondaryLabel,
                                style = Ios27Tokens.Type.Footnote,
                            )
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                if (carrierDraft.isEmpty()) {
                                    Text(
                                        text = carrierPlaceholder,
                                        color = colors.secondaryLabel,
                                        style = Ios27Tokens.Type.Body,
                                    )
                                }
                                BasicTextField(
                                    value = carrierDraft,
                                    onValueChange = { next ->
                                        carrierDraft = next
                                            .replace("\r", "")
                                            .replace("\n", "")
                                            .take(ControlCenterCarrierPolicy.MAX_CARRIER_LENGTH)
                                    },
                                    singleLine = true,
                                    textStyle = Ios27Tokens.Type.Body.copy(color = colors.label),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.bottomDotsPreview() = drawWithCache {
    val dots = Path()
    val pitch = size.width / 33f
    for (row in 0..6) {
        val y = size.height - (row + 1) * pitch * 0.5f
        for (column in 0..32) {
            val x = (column + 0.5f * (row % 2)) * pitch
            val u = column / 33f
            val center = 1.7f + 1.2f * kotlin.math.sin(8f * u)
            val falloff = (1f - kotlin.math.abs(row - center) / 4f).coerceAtLeast(0f)
            val r = pitch * 0.26f * falloff * kotlin.math.sin(u * 3.141593f)
            if (r <= 0f || x < pitch * 2 || x > size.width - pitch * 2) continue
            dots.moveTo(x, y - r)
            dots.lineTo(x + r, y)
            dots.lineTo(x, y + r)
            dots.lineTo(x - r, y)
            dots.close()
        }
    }
    onDrawWithContent {
        drawContent()
        drawPath(dots, Color(0xAFBD72CB))
    }
}

@Composable
private fun CloudEffectSection(
    player: Boolean,
    onTargetChange: (Boolean) -> Unit,
    effects: CardEffects,
    onChange: (CardEffects) -> Unit,
) {
    val colors = LocalIos27PageColors.current
    val targets = listOf(stringResource(R.string.cloud_player), stringResource(R.string.cloud_other))
    val selected = if (player) 0 else 1
    Ios27ListSection {
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            targets.forEachIndexed { index, label ->
                val active = index == selected
                Box(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .background(if (active) colors.accent else colors.label.copy(alpha = 0.06f))
                        .selectable(active, role = Role.Tab) { onTargetChange(index == 0) }
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (active) Color.White else colors.label,
                        style = Ios27Tokens.Type.Subheadline,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        CardEffectPicker(1, CardEffects.gradients, effects.gradient) {
            onChange(effects.copy(gradient = it))
        }
        CardEffectPicker(2, CardEffects.dotOptions, effects.dots) {
            onChange(effects.copy(dots = it))
        }
    }
}

@Composable
private fun CardEffectPicker(group: Int, options: List<CardEffect>, selected: CardEffect, onSelect: (CardEffect) -> Unit) {
    val colors = LocalIos27PageColors.current
    val shape = RoundedCornerShape(16.dp)
    Column {
        Text(
            text = stringResource(R.string.card_effect_title, group),
            modifier = Modifier.padding(start = 16.dp, top = 12.dp),
            color = colors.secondaryLabel,
            style = Ios27Tokens.Type.Subheadline,
        )
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            options.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { option ->
                        val active = option == selected
                        val preview = when (option) {
                            CardEffect.NONE -> R.drawable.card_effect_none
                            CardEffect.BLACK -> R.drawable.card_effect_black
                            CardEffect.GLOW -> R.drawable.card_effect_glow
                            CardEffect.DOTS -> R.drawable.card_effect_none
                            CardEffect.DOTS_RIPPLE -> R.drawable.card_effect_dots_ripple
                        }
                        Column(
                            modifier = Modifier.weight(1f)
                                .clip(shape)
                                .background(if (active) colors.accent.copy(alpha = 0.08f) else colors.label.copy(alpha = 0.04f))
                                .border(
                                    if (active) 2.dp else 1.dp,
                                    if (active) colors.accent else colors.label.copy(alpha = 0.08f),
                                    shape,
                                )
                                .selectable(active, role = Role.RadioButton) { if (!active) onSelect(option) }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Image(
                                painter = painterResource(preview),
                                contentDescription = null,
                                modifier = Modifier.fillMaxWidth().aspectRatio(720f / 176f)
                                    .then(if (option == CardEffect.DOTS) Modifier.bottomDotsPreview() else Modifier),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Canvas(Modifier.size(16.dp)) {
                                    val stroke = 1.5.dp.toPx()
                                    drawCircle(
                                        if (active) colors.accent else colors.secondaryLabel,
                                        radius = (size.minDimension - stroke) / 2f,
                                        style = Stroke(stroke),
                                    )
                                    if (active) drawCircle(colors.accent, radius = 4.dp.toPx())
                                }
                                Text(
                                    text = stringResource(option.label),
                                    color = if (active) colors.accent else colors.label,
                                    style = Ios27Tokens.Type.Subheadline,
                                )
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private const val TEST_HEADS_UP_CHANNEL_ID = "soundbar_heads_up_test"

private fun postTestHeadsUpNotification(context: Context) {
    val nm = context.getSystemService(NotificationManager::class.java) ?: return
    val channel = NotificationChannel(
        TEST_HEADS_UP_CHANNEL_ID,
        context.getString(R.string.test_heads_up_notif_channel),
        NotificationManager.IMPORTANCE_HIGH,
    ).apply {
        enableVibration(true)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }
    nm.createNotificationChannel(channel)
    val launchIntent = Intent(context, LiquidGlassFeatureActivity::class.java).apply {
        putExtra("liquid_glass_feature", LiquidGlassFeature.HEADS_UP.key)
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val contentIntent = PendingIntent.getActivity(
        context,
        0,
        launchIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = Notification.Builder(context, TEST_HEADS_UP_CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(context.getString(R.string.test_heads_up_notif_title))
        .setContentText(context.getString(R.string.test_heads_up_notif_body))
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setContentIntent(contentIntent)
        .setAutoCancel(true)
        .build()
    nm.notify((System.currentTimeMillis() and 0x7FFFFFFF).toInt(), notification)
}
