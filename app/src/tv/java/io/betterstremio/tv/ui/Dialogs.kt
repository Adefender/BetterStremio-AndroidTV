package io.betterstremio.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

@Composable
fun DialogCard(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(420.dp)
                .background(Palette.surface, RoundedCornerShape(16.dp))
                .padding(24.dp),
        ) {
            Text(title, style = Type.rowTitle)
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

/** Pick one option; the current one is focused first. */
@Composable
fun OptionsDialog(title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    DialogCard(title, onDismiss) {
        // The dialog's window puts the focus on the first option when it opens.
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(windowFocused) {
            if (!windowFocused) return@LaunchedEffect
            repeat(3) {
                runCatching { focus.requestFocus() }
                delay(50)
            }
        }
        val list = rememberLazyListState(options.indexOfFirst { it.first == selected }.coerceAtLeast(0))
        LazyColumn(Modifier.heightIn(max = 380.dp), list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(options.size) { index ->
                val (value, label) = options[index]
                Surface(
                    onClick = { onPick(value) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (value == selected) Modifier.focusRequester(focus) else Modifier),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (value == selected) Palette.surfaceHigh else Color.Transparent,
                        contentColor = Palette.text,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black,
                    ),
                ) {
                    Text((if (value == selected) "✓  " else "") + label, style = Type.label.copy(color = Color.Unspecified), modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                }
            }
        }
    }
}

/** A text box: OK opens the on-screen keyboard, its Search/Done key confirms. */
@Composable
fun TextEntryDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit, placeholder: String = "", imeAction: ImeAction = ImeAction.Search) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    DialogCard(title, onDismiss) {
        val focusManager = LocalFocusManager.current
        BasicTextField(
            value = value,
            onValueChange = { value = it },
            singleLine = true,
            textStyle = Type.rowTitle,
            cursorBrush = SolidColor(Palette.accentSoft),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(onSearch = { onDone(value.text.trim()) }, onDone = { onDone(value.text.trim()) }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused }
                // The text field would keep Down for its cursor; it leads to the buttons.
                .onPreviewKeyEvent { event ->
                    val down = event.key == Key.DirectionDown
                    if (down && event.type == KeyEventType.KeyDown) focusManager.moveFocus(FocusDirection.Down)
                    down
                }
                .background(Palette.background, RoundedCornerShape(10.dp))
                .border(2.dp, if (focused) Palette.accentSoft else Palette.surfaceHigh, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            decorationBox = { inner ->
                Box {
                    if (value.text.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, style = Type.rowTitle.copy(color = Palette.textFaint))
                    inner()
                }
            },
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChipButton("OK", onClick = { onDone(value.text.trim()) })
            ChipButton("Clear", onClick = { onDone("") })
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
