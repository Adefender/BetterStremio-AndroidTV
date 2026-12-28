package io.betterstremio.tv.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.stremio.core.Field
import com.stremio.core.models.AuthLink
import com.stremio.core.runtime.msg.Action
import com.stremio.core.runtime.msg.ActionCtx
import com.stremio.core.types.api.AuthRequest
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.rememberCoreState
import kotlinx.coroutines.delay

/**
 * Log in by code, as the official TV app does: open the link on a phone or computer,
 * log in there, and the TV picks up the account. No password is typed on the TV.
 */
@Composable
fun LoginScreen(onGuest: () -> Unit) {
    val authLink by rememberCoreState(Field.AUTH_LINK) { StremioCore.get(it, AuthLink) }
    val code = authLink?.code?.ready
    val authKey = authLink?.data?.ready?.authKey

    LaunchedEffect(Unit) { Actions.loadAuthLink() }
    LaunchedEffect(code?.code) {
        if (code == null) return@LaunchedEffect
        while (true) {
            delay(3000)
            Actions.readAuthLink()
        }
    }
    LaunchedEffect(authKey) {
        if (authKey.isNullOrEmpty()) return@LaunchedEffect
        StremioCore.dispatch(
            Action(
                type = Action.Type.Ctx(
                    ActionCtx(args = ActionCtx.Args.Authenticate(AuthRequest(type = AuthRequest.Type.LoginWithToken(AuthRequest.LoginWithToken(token = authKey))))),
                ),
            ),
        )
        Actions.unload(Field.AUTH_LINK)
    }

    val qrUrl = code?.qrcode?.takeIf { it.startsWith("http") }
    val qr = remember(code?.qrcode) {
        code?.qrcode?.takeIf { it.isNotBlank() && !it.startsWith("http") }?.let { data ->
            runCatching {
                val bytes = Base64.decode(data.substringAfter("base64,"), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val focus = remember { FocusRequester() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.background),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(420.dp)) {
                AppLogo(Modifier.width(230.dp))
                Spacer(Modifier.height(24.dp))
                Text("Log in to Stremio", style = Type.heroTitle)
                Spacer(Modifier.height(14.dp))
                Text(
                    "On your phone or computer, open the link below (or scan the code), log in, and enter this code. " +
                        "Your add-ons, library and BetterStremio layout come with your account.",
                    style = Type.body.copy(color = Palette.textDim),
                )
                Spacer(Modifier.height(22.dp))
                Text(code?.link ?: "https://link.stremio.com", style = Type.rowTitle.copy(color = Palette.accentSoft))
                Spacer(Modifier.height(18.dp))
                val error = authLink?.code?.error?.message
                when {
                    code != null -> Text(
                        code.code,
                        style = Type.heroTitle.copy(fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Palette.surface)
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                    )
                    error != null -> Text("Couldn't get a code: $error", style = Type.body.copy(color = Color(0xFFFF8A80)))
                    else -> Text("Getting a code…", style = Type.body)
                }
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChipButton("New code", onClick = { Actions.loadAuthLink() }, modifier = Modifier.focusRequester(focus))
                    ChipButton("Continue without an account", onClick = onGuest)
                }
            }
            if (qrUrl != null) {
                Box(
                    Modifier
                        .size(240.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(12.dp),
                ) { PosterImage(qrUrl, Modifier.fillMaxSize(), androidx.compose.ui.layout.ContentScale.Fit) }
            } else if (qr != null) {
                Box(
                    Modifier
                        .size(240.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(12.dp),
                ) { Image(qr, contentDescription = null, modifier = Modifier.fillMaxSize()) }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
