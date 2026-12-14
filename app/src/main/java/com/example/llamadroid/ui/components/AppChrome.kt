package com.example.llamadroid.ui.components

import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import com.example.llamadroid.ui.walkthrough.FeatureGuideAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.llamadroid.ui.theme.sprites.AppSpriteKey
import com.example.llamadroid.R
import com.example.llamadroid.ui.theme.LocalAppVisualStyle
import com.example.llamadroid.ui.theme.PixelCornerShape

object AppChromeDefaults {
    val ScreenPadding = 20.dp
    val SectionSpacing = 16.dp
    // Soft Studio shapes stay available as plain constants for non-composable callers.
    val SoftStudioCardShape = RoundedCornerShape(24.dp)
    val SoftStudioInnerCardShape = RoundedCornerShape(16.dp)
    val SoftStudioCompactShape = RoundedCornerShape(12.dp)
    private val PixelCardShape = PixelCornerShape(4.dp, 3)
    private val PixelInnerCardShape = PixelCornerShape(3.dp, 3)
    private val PixelCompactShape = PixelCornerShape(2.dp, 3)

    // Theme-aware: stepped 8-bit corners while the pixel theme is active.
    val CardShape: Shape
        @Composable @ReadOnlyComposable
        get() = if (LocalAppVisualStyle.current.isPixel) PixelCardShape else SoftStudioCardShape
    val InnerCardShape: Shape
        @Composable @ReadOnlyComposable
        get() = if (LocalAppVisualStyle.current.isPixel) PixelInnerCardShape else SoftStudioInnerCardShape
    val CompactShape: Shape
        @Composable @ReadOnlyComposable
        get() = if (LocalAppVisualStyle.current.isPixel) PixelCompactShape else SoftStudioCompactShape

    /** Chunky 2 dp outline used by shared cards in pixel mode; null in Soft Studio. */
    @Composable
    @ReadOnlyComposable
    fun pixelCardBorder(): BorderStroke? =
        if (LocalAppVisualStyle.current.isPixel) BorderStroke(2.dp, MaterialTheme.colorScheme.outline) else null
    // Soft Studio uses tonal surfaces and outlines to establish hierarchy;
    // elevation remains available to callers as a token but does not add a
    // shadow to the shared chrome.
    val CardElevation = 0.dp
    val HeroElevation = 0.dp
}

@Composable
fun rememberAppPageBrush(): Brush {
    // Keep the Brush return type for source compatibility with existing
    // feature screens while making the page treatment a single semantic tone.
    val tone = MaterialTheme.colorScheme.background
    return SolidColor(tone)
}

@Composable
fun AppPageBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(rememberAppPageBrush()),
        content = content
    )
}

/**
 * Shared flat page shell. IME padding is applied once at the outer scaffold;
 * feature content receives an already inset page surface and should not add a
 * second keyboard inset. Navigation and bottom-bar insets are consumed by the
 * page surface before the feature body is composed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreenScaffold(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    AppScreenScaffoldFrame(
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.walkthroughTarget("back")) {
                            AppIcon(
                                icon = Icons.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                sprite = AppSpriteKey.BACK
                            )
                        }
                    }
                },
                actions = {
                    FeatureGuideAction()
                    actions()
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                )
            )
        },
        modifier = modifier,
        bottomBar = bottomBar,
        content = content
    )
}

/**
 * Variant with a caller-supplied top bar (e.g. the Harness chat header). Shares the IME and
 * inset handling of the title-based overload.
 */
@Composable
fun AppScreenScaffold(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    AppScreenScaffoldFrame(topBar = topBar, modifier = modifier, bottomBar = bottomBar, content = content)
}

@Composable
private fun AppScreenScaffoldFrame(
    topBar: @Composable () -> Unit,
    modifier: Modifier,
    bottomBar: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        modifier = modifier.imePadding(),
        containerColor = Color.Transparent,
        topBar = topBar,
        bottomBar = bottomBar
    ) { padding ->
        AppPageBackground(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
        ) {
            content(PaddingValues())
        }
    }
}

@Composable
fun AppContentColumn(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = AppChromeDefaults.ScreenPadding,
    topPadding: Dp = 8.dp,
    bottomPadding: Dp = AppChromeDefaults.ScreenPadding,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(AppChromeDefaults.SectionSpacing),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 0.dp)
            .padding(top = topPadding, bottom = bottomPadding),
        verticalArrangement = verticalArrangement,
        content = content
    )
}

@Composable
fun AppPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    eyebrow: String? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!eyebrow.isNullOrBlank()) {
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun AppSectionCard(
    modifier: Modifier = Modifier,
    shape: Shape = AppChromeDefaults.CardShape,
    containerColor: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
    tonalAccent: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = AppChromeDefaults.pixelCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = AppChromeDefaults.CardElevation)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
fun AppHeroCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    badgeColor: Color = MaterialTheme.colorScheme.primaryContainer,
    gradientColors: List<Color> = listOf(
        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
        MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    ),
    icon: ImageVector? = null,
    iconContentDescription: String? = null,
    sprite: AppSpriteKey? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = AppChromeDefaults.CardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = AppChromeDefaults.pixelCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = AppChromeDefaults.HeroElevation)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (icon != null) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    AppIcon(
                        icon = icon,
                        contentDescription = iconContentDescription,
                        modifier = Modifier.padding(if (LocalAppVisualStyle.current.isPixel) 8.dp else 12.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        sprite = sprite
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!badge.isNullOrBlank()) {
                    Surface(
                        color = badgeColor,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = badge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            content?.invoke(this)
        }
    }
}

@Composable
fun AppSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        )
        if (!supporting.isNullOrBlank()) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AppEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null,
    sprite: AppSpriteKey? = null
) {
    AppSectionCard(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (icon != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    val pixel = LocalAppVisualStyle.current.isPixel
                    AppIcon(
                        icon = icon,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(12.dp)
                            .size(if (pixel) 32.dp else 28.dp),
                        tint = MaterialTheme.colorScheme.primary,
                        sprite = sprite ?: AppSpriteKey.STATE_EMPTY
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            action?.invoke()
        }
    }
}

@Composable
fun AppInfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End
        )
    }
}

@Composable
fun AppInsetDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

/** Icon treatment of [AppHubRow]. */
enum class AppHubRowStyle {
    /** 36 dp rounded tile behind the icon, compact padding (Home links). */
    Tile,

    /** Bare 24 dp (32 dp in pixel themes) icon (Library, Settings). */
    Plain,

    /** 48 dp tile, larger paddings and text (Model hub feature cards). */
    Large
}

/**
 * Shared hub list row used by Home, Library, Models, Settings and Chats. [extra] is laid out under the
 * subtitle (chips, storage counts); [trailing] sits before the optional chevron.
 */
@Composable
fun AppHubRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    sprite: AppSpriteKey? = null,
    style: AppHubRowStyle = AppHubRowStyle.Tile,
    showChevron: Boolean = true,
    titleMaxLines: Int = 2,
    trailing: (@Composable () -> Unit)? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null
) {
    val large = style == AppHubRowStyle.Large
    val isPixel = LocalAppVisualStyle.current.isPixel
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = if (large) RoundedCornerShape(20.dp) else AppChromeDefaults.InnerCardShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (large) 18.dp else 14.dp,
                    vertical = if (large) 18.dp else 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (icon != null) {
                when (style) {
                    AppHubRowStyle.Plain -> AppIcon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(if (isPixel) 32.dp else 24.dp),
                        sprite = sprite
                    )
                    AppHubRowStyle.Tile -> Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(11.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                    ) {
                        AppIcon(
                            icon,
                            contentDescription = null,
                            modifier = Modifier.padding(if (isPixel) 4.dp else 8.dp),
                            tint = MaterialTheme.colorScheme.primary,
                            sprite = sprite
                        )
                    }
                    AppHubRowStyle.Large -> Surface(
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.74f)
                    ) {
                        AppIcon(
                            icon,
                            contentDescription = null,
                            modifier = Modifier.padding(if (isPixel) 8.dp else 12.dp),
                            tint = MaterialTheme.colorScheme.primary,
                            sprite = sprite
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (large) 4.dp else 2.dp)
            ) {
                Text(
                    text = title,
                    style = if (large) {
                        MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    } else {
                        MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium)
                    },
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (large) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                extra?.invoke(this)
            }
            trailing?.invoke()
            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
