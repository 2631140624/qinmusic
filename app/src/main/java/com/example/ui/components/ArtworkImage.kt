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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.R
import com.example.ui.theme.AmbientDefaultPrimary
import com.example.ui.theme.AmbientDefaultSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    val secondary: Color = AmbientDefaultSecondary
)

@Composable
fun rememberAnimatedAmbientPalette(artworkUrl: String?): AmbientPalette {
    val context = LocalContext.current
    var targetPrimary by remember { mutableStateOf(AmbientDefaultPrimary) }
    var targetSecondary by remember { mutableStateOf(AmbientDefaultSecondary) }

    LaunchedEffect(artworkUrl) {
        if (artworkUrl.isNullOrBlank()) {
            targetPrimary = AmbientDefaultPrimary
            targetSecondary = AmbientDefaultSecondary
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val loader = ImageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .allowHardware(false)
                    .size(200)
                    .build()
                val result = loader.execute(req)
                val bitmap: Bitmap? = (result as? SuccessResult)?.drawable?.let { drawable ->
                    (drawable as? BitmapDrawable)?.bitmap
                }
                bitmap?.let { bmp ->
                    val palette = Palette.from(bmp).generate()
                    val primaryInt = palette.darkVibrantSwatch?.rgb
                        ?: palette.vibrantSwatch?.rgb
                        ?: palette.dominantSwatch?.rgb
                    val secondaryInt = palette.darkMutedSwatch?.rgb
                        ?: palette.mutedSwatch?.rgb
                        ?: palette.dominantSwatch?.rgb
                    if (primaryInt != null && secondaryInt != null) {
                        Color(primaryInt) to Color(secondaryInt)
                    } else null
                }
            }.getOrNull()
        }
        if (extracted != null) {
            targetPrimary = extracted.first
            targetSecondary = extracted.second
        } else {
            targetPrimary = AmbientDefaultPrimary
            targetSecondary = AmbientDefaultSecondary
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
    return AmbientPalette(primary = animatedPrimary, secondary = animatedSecondary)
}
