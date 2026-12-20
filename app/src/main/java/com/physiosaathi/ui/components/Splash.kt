package com.physiosaathi.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.physiosaathi.R
import com.physiosaathi.ui.theme.StatusColors
import kotlinx.coroutines.delay

/** How long the name stays up. Long enough to read, short enough not to be in the way. */
private const val SPLASH_MS = 1100L

/**
 * The app's name, on its own, when the app opens.
 *
 * NOT the design this came from, and deliberately. That one fills the screen with the brand
 * colour and puts the name in white on top of it; here the brand colour is a red that
 * Theme.kt keeps for one thing only, the STOP-PAIN button, and a red screen on every single
 * launch is the surest way to make that red ordinary. The name is drawn in the brand red on
 * the app's own dark background instead, which is the same idea without spending the one
 * signal the app cannot afford to weaken.
 *
 * It also does not hold anything up: the app is already loading underneath, and [onDone]
 * fires on a timer rather than waiting for anything.
 */
@Composable
fun SplashOverlay(onDone: () -> Unit) {
    var visible by remember { mutableStateOf(true) }
    val fade by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "splash",
    )

    LaunchedEffect(Unit) {
        delay(SPLASH_MS)
        visible = false
        delay(260)
        onDone()
    }

    Box(
        Modifier
            .fillMaxSize()
            .alpha(fade)
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                tint = StatusColors.brand,
                modifier = Modifier.size(96.dp),
            )
            Text(
                stringResource(R.string.app_name).uppercase(),
                color = StatusColors.brand,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 3.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}
