package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.R
import com.example.ui.theme.AmbientDefaultPrimary
import com.example.ui.theme.AmbientDefaultSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val DefaultLyricGlowPrimary = Color(0xFFFFB4C2)
private val DefaultLyricGlowSecondary = Color(0xFFA5C8FF)

@Composable
fun ArtworkImage(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    contentDescription: String = stringResource(R.string.cd_artwork)
) {
    val context = LocalContext.current
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    Box(
        modifier = modifier
            .clip(shape)
            .border(0.5.dp, borderColor, shape)
    ) {
        if (artworkUrl.isNullOrBlank()) {
            Image(
                painter = painterResource(id = R.drawable.img_default_artwork_1795796997676),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .crossfade(true)
                    .build(),
                placeholder = painterResource(id = R.drawable.img_default_artwork_1795796997676),
                error = painterResource(id = R.drawable.img_default_artwork_1795796997676),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

data class AmbientPalette(
    val primary: Color = AmbientDefaultPrimary,
    val secondary: Color = AmbientDefaultSecondary,
    val lyricGlowPrimary: Color = DefaultLyricGlowPrimary,
    val lyricGlowSecondary: Color = DefaultLyricGlowSecondary
)

private data class ExtractedPaletteColors(
    val primary: Color,
    val secondary: Color,
    val lyricGlowPrimary: Color,
    val lyricGlowSecondary: Color
)

@Composable
fun rememberAnimatedAmbientPalette(artworkUrl: String?): AmbientPalette {
    val context = LocalContext.current
    var targetPrimary by remember { mutableStateOf(AmbientDefaultPrimary) }
    var targetSecondary by remember { mutableStateOf(AmbientDefaultSecondary) }
    var targetLyricGlowPrimary by remember { mutableStateOf(DefaultLyricGlowPrimary) }
    var targetLyricGlowSecondary by remember { mutableStateOf(DefaultLyricGlowSecondary) }

    LaunchedEffect(artworkUrl) {
        if (artworkUrl.isNullOrBlank()) {
            targetPrimary = AmbientDefaultPrimary
            targetSecondary = AmbientDefaultSecondary
            targetLyricGlowPrimary = DefaultLyricGlowPrimary
            targetLyricGlowSecondary = DefaultLyricGlowSecondary
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val loader = Coil.imageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .allowHardware(false)
                    .size(200)
                    .build()
                val result = loader.execute(req)
                val bitmap: Bitmap? = (result as? SuccessResult)?.drawable?.let { drawable ->
                    (drawable as? BitmapDrawable)?.bitmap
                        ?: runCatching { drawable.toBitmap(128, 128, Bitmap.Config.ARGB_8888) }.getOrNull()
                }
                bitmap?.let { bmp ->
                    val palette = Palette.from(bmp).maximumColorCount(16).generate()
                    val primaryInt = palette.darkVibrantSwatch?.rgb
                        ?: palette.vibrantSwatch?.rgb
                        ?: palette.dominantSwatch?.rgb
                    val secondaryInt = palette.darkMutedSwatch?.rgb
                        ?: palette.mutedSwatch?.rgb
                        ?: palette.dominantSwatch?.rgb
                    val luminousPrimaryInt = palette.lightVibrantSwatch?.rgb
                        ?: palette.vibrantSwatch?.rgb
                        ?: palette.lightMutedSwatch?.rgb
                        ?: palette.dominantSwatch?.rgb
                    val luminousSecondaryInt = palette.vibrantSwatch?.rgb
                        ?: palette.lightMutedSwatch?.rgb
                        ?: palette.mutedSwatch?.rgb
                        ?: palette.dominantSwatch?.rgb

                    if (primaryInt != null && secondaryInt != null) {
                        val rawGlow1 = Color(luminousPrimaryInt ?: primaryInt)
                        val rawGlow2 = Color(luminousSecondaryInt ?: secondaryInt)
                        // Lift luminance into luminous pastel pearls for crisp legibility over dark frosted backdrops
                        ExtractedPaletteColors(
                            primary = Color(primaryInt),
                            secondary = Color(secondaryInt),
                            lyricGlowPrimary = lerp(rawGlow1, Color.White, 0.38f),
                            lyricGlowSecondary = lerp(rawGlow2, Color.White, 0.26f)
                        )
                    } else {
                        null
                    }
                }
            }.getOrNull()
        }
        if (extracted != null) {
            targetPrimary = extracted.primary
            targetSecondary = extracted.secondary
            targetLyricGlowPrimary = extracted.lyricGlowPrimary
            targetLyricGlowSecondary = extracted.lyricGlowSecondary
        } else {
            targetPrimary = AmbientDefaultPrimary
            targetSecondary = AmbientDefaultSecondary
            targetLyricGlowPrimary = DefaultLyricGlowPrimary
            targetLyricGlowSecondary = DefaultLyricGlowSecondary
        }
    }

    val animatedPrimary by animateColorAsState(
        targetValue = targetPrimary,
        animationSpec = tween(durationMillis = 700),
        label = "ambientPrimary"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = targetSecondary,
        animationSpec = tween(durationMillis = 700),
        label = "ambientSecondary"
    )
    val animatedLyricGlowPrimary by animateColorAsState(
        targetValue = targetLyricGlowPrimary,
        animationSpec = tween(durationMillis = 750),
        label = "ambientLyricGlowPrimary"
    )
    val animatedLyricGlowSecondary by animateColorAsState(
        targetValue = targetLyricGlowSecondary,
        animationSpec = tween(durationMillis = 750),
        label = "ambientLyricGlowSecondary"
    )
    return AmbientPalette(
        primary = animatedPrimary,
        secondary = animatedSecondary,
        lyricGlowPrimary = animatedLyricGlowPrimary,
        lyricGlowSecondary = animatedLyricGlowSecondary
    )
}
