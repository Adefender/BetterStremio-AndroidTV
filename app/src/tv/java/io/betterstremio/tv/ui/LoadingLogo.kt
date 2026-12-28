package io.betterstremio.tv.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage

/** The title's logo, slowly breathing while its stream loads; its name when it has no logo. */
@Composable
fun LoadingLogo(logo: String?, name: String, background: String?, modifier: Modifier = Modifier) {
    val breathing = breathing()
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (background != null) {
            PosterImage(background, Modifier.fillMaxSize(), ContentScale.Crop, placeholder = Color.Black)
            Box(Modifier.fillMaxSize().background(Color(0xB3000000)))
        }
        var failed by remember(logo) { mutableStateOf(logo == null) }
        if (failed) {
            Text(name, style = Type.heroTitle, textAlign = TextAlign.Center, modifier = breathing.padding(horizontal = 80.dp))
        } else {
            AsyncImage(
                model = logo,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                modifier = breathing.width(340.dp).height(130.dp),
            )
        }
    }
}

/** The app's own logo while it starts. */
@Composable
fun StartingLogo() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppLogo(breathing().width(320.dp)) }
}

/** Fades and grows slowly, back and forth. */
@Composable
private fun breathing(): Modifier {
    val breath by rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )
    // Read in the layer block, so each frame only redraws and nothing recomposes.
    return Modifier.graphicsLayer {
        alpha = 0.45f + 0.55f * breath
        scaleX = 0.96f + 0.08f * breath
        scaleY = scaleX
    }
}
