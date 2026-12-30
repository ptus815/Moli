package com.ljyh.mei.ui.screen.pet

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ljyh.mei.constants.AiPetColumnsKey
import com.ljyh.mei.constants.AiPetEnabledKey
import com.ljyh.mei.constants.AiPetImageKey
import com.ljyh.mei.constants.AiPetRowsKey
import com.ljyh.mei.utils.rememberPreference
import java.io.File
import kotlin.math.roundToInt

data class PetConfig(val enabled: Boolean, val imageName: String, val columns: Int, val rows: Int)

@Composable
fun rememberPetConfig(): PetConfig {
    val enabled by rememberPreference(AiPetEnabledKey, false)
    val image by rememberPreference(AiPetImageKey, "")
    val columns by rememberPreference(AiPetColumnsKey, 4)
    val rows by rememberPreference(AiPetRowsKey, 3)
    return PetConfig(enabled, image.substringBefore('?'), columns.coerceIn(1, 16), rows.coerceIn(1, 16))
}

fun petImageFile(context: android.content.Context): File =
    File(context.filesDir, "pet/pet-image.png").apply { parentFile?.mkdirs() }

/** Sprite-sheet pet: frames cycle at ~10fps while [running], frozen otherwise. */
@Composable
fun PetSprite(config: PetConfig, running: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val frames = remember(config.imageName, config.columns, config.rows) {
        val file = petImageFile(context)
        if (!file.isFile) emptyList()
        else runCatching {
            val sheet = BitmapFactory.decodeFile(file.path) ?: return@runCatching emptyList<ImageBitmap>()
            val fw = sheet.width / config.columns
            val fh = sheet.height / config.rows
            if (fw <= 0 || fh <= 0) emptyList()
            else (0 until config.columns * config.rows).map { i ->
                android.graphics.Bitmap.createBitmap(
                    sheet, (i % config.columns) * fw, (i / config.columns) * fh, fw, fh,
                ).asImageBitmap()
            }
        }.getOrDefault(emptyList())
    }
    if (frames.isEmpty()) return
    var frame by remember(frames) { mutableIntStateOf(0) }
    LaunchedEffect(running, frames) {
        if (!running || frames.size == 1) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L || now - last >= 100_000_000L) {
                    if (last != 0L) frame = (frame + 1) % frames.size
                    last = now
                }
            }
        }
    }
    Image(
        bitmap = frames[frame % frames.size],
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

/** Mini pet standing on a progress rail at [fraction]; overlay inside a BoxWithConstraints. */
@Composable
fun PetProgressThumb(config: PetConfig, fraction: Float, running: Boolean, trackWidth: Dp, size: Dp = 28.dp) {
    if (!config.enabled) return
    val density = LocalDensity.current
    val x = with(density) { ((trackWidth - size) * fraction.coerceIn(0f, 1f)).toPx() }
    Box(Modifier.offset { IntOffset(x.roundToInt(), 0) }) {
        PetSprite(config, running, size)
    }
}

/** Floating in-app pet (bottom-end); tap opens the AI chat. */
@Composable
fun FloatingPet(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val config = rememberPetConfig()
    if (!config.enabled) return
    Box(modifier.clickable(onClick = onClick)) {
        PetSprite(config, running = true, size = 56.dp)
    }
}
