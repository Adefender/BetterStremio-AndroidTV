package io.betterstremio.tv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.stremio.core.Field
import com.stremio.core.models.AddonsWithFilters
import com.stremio.core.types.addon.AddonDescriptor
import io.betterstremio.tv.core.Addons
import io.betterstremio.tv.core.PhonePage
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.configureUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

private val AddonDescriptor.configurable get() = manifest.behaviorHints.configurable || manifest.behaviorHints.configurationRequired
private val AddonDescriptor.isProtected get() = flags?.protected == true

@Composable
fun AddonsScreen() {
    // Read again when the account changes too: whether each add-on is installed comes from there.
    val listVersion by StremioCore.version(Field.ADDONS).collectAsState()
    val accountVersion by StremioCore.version(Field.CTX).collectAsState()
    val addons by produceState<AddonsWithFilters?>(null, listVersion, accountVersion) {
        value = withContext(Dispatchers.Default) { StremioCore.get(Field.ADDONS, AddonsWithFilters) }
    }
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<AddonDescriptor?>(null) }
    var configure by remember { mutableStateOf<AddonDescriptor?>(null) }
    var phone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Addons.show(Addons.INSTALLED) }

    val showsInstalled = addons?.selected?.request?.base.isNullOrEmpty()
    val items = addons?.catalog?.ready?.items.orEmpty()

    Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 24.dp, end = 48.dp)) {
        PageTitle("Addons")
        Spacer(Modifier.height(6.dp))
        Text("Add-ons sync with your account, on every device.", style = Type.meta)
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)) {
            item { ChipButton("Add with phone", onClick = { Addons.show(Addons.INSTALLED); phone = true }) }
            item { ChipButton("Installed", onClick = { Addons.show(Addons.INSTALLED) }, selected = showsInstalled) }
            // The core lists the installed ones here too, with an empty base.
            items(addons?.selectable?.catalogs.orEmpty().filter { it.request.base.isNotEmpty() }) { catalog ->
                ChipButton(catalog.name, onClick = { Addons.show(catalog.request) }, selected = catalog.selected)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (items.isEmpty()) {
            val error = addons?.catalog?.error?.message
            CenteredMessage(if (error != null) "Couldn't load the add-ons: $error" else if (addons?.catalog?.ready == null) "Loading…" else "No add-ons.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                items(items) { addon ->
                    AddonRow(addon) {
                        if (addon.configurable) ChipButton("Configure", onClick = { configure = addon }, selected = true)
                        val present = showsInstalled || addon.installed
                        // One that needs configuring is installed from the link its page gives.
                        if (if (present) !addon.isProtected else !addon.manifest.behaviorHints.configurationRequired) {
                            // The same button for both, so it keeps the focus when it changes.
                            ChipButton(
                                if (present) "Uninstall" else "Install",
                                onClick = { if (present) confirm = addon else Addons.install(addon) },
                                selected = true,
                            )
                        }
                    }
                }
            }
        }
    }

    confirm?.let { addon ->
        DialogCard("Uninstall ${addon.manifest.name}?", onDismiss = { confirm = null }) {
            Text("It is removed from your account on every device.", style = Type.body.copy(color = Palette.textDim))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton("Uninstall", onClick = {
                    Addons.uninstall(addon)
                    confirm = null
                })
                ChipButton("Cancel", onClick = { confirm = null })
            }
        }
    }
    configure?.let { addon ->
        val close = {
            configure = null
            if (addon.installed || showsInstalled) scope.launch { Addons.refresh(addon) }
        }
        QrDialog(
            "Configure ${addon.manifest.name}",
            configureUrl(addon.transportUrl),
            "Scan this with your phone to open the add-on's page, for its settings or to sign in again.\n\n" +
                "If the page ends with an Install button, copy its link and paste it under \"Add with phone\".",
            onDismiss = { close() },
        )
    }
    if (phone) PhoneDialog(onDismiss = { phone = false })
}

@Composable
private fun AddonRow(addon: AddonDescriptor, actions: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.surface, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PosterImage(addon.manifest.logo, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)), ContentScale.Fit, placeholder = Palette.surfaceHigh)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("${addon.manifest.name}  ${addon.manifest.version}", style = Type.label)
            Text(addon.manifest.description.orEmpty(), style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
    }
}

/** The page for the phone, served from here while this is open. */
@Composable
private fun PhoneDialog(onDismiss: () -> Unit) {
    val page = remember {
        runCatching {
            PhonePage(
                addons = {
                    Addons.listed().map { PhonePage.Item(it.manifest.name, it.transportUrl, configureUrl(it.transportUrl).takeIf { _ -> it.configurable }, !it.isProtected) }
                },
                install = { link -> runBlocking { Addons.installFrom(link) } },
                uninstall = { url -> Addons.listed().firstOrNull { it.transportUrl == url && !it.isProtected }?.also { Addons.uninstall(it) }?.manifest?.name },
            )
        }.getOrNull()
    }
    DisposableEffect(page) { onDispose { page?.close() } }
    val address = page?.address
    if (address == null) {
        DialogCard("Add with phone", onDismiss) {
            Text("The TV isn't connected to a network.", style = Type.body.copy(color = Palette.textDim))
            Spacer(Modifier.height(16.dp))
            ChipButton("Close", onClick = onDismiss)
        }
    } else {
        QrDialog(
            "Add with phone",
            address,
            "Scan this with a phone on the same network as the TV. Paste an add-on's link there to install it here.\n\nKeep this open until you're done.",
            onDismiss,
        )
    }
}

@Composable
private fun QrDialog(title: String, content: String, text: String, onDismiss: () -> Unit) {
    val code = remember(content) { qrCode(content) }
    val focus = remember { FocusRequester() }
    DialogCard(title, onDismiss) {
        Row {
            // Its quiet zone is part of the picture; phones need it on a dark screen.
            Image(code.asImageBitmap(), "QR code", Modifier.size(170.dp).background(Color.White), filterQuality = FilterQuality.None)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(text, style = Type.small)
                Spacer(Modifier.height(14.dp))
                ChipButton("Done", onClick = onDismiss, modifier = Modifier.focusRequester(focus))
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

private fun qrCode(content: String): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3))
    val pixels = IntArray(matrix.width * matrix.height) { if (matrix[it % matrix.width, it / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}
