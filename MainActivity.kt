package com.example.btkm

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private lateinit var hid: HidManager

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) hid.start() else hid.status.value = "Bluetooth permission দরকার"
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hid = HidManager(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                App(hid)
            }
        }
    }

    override fun onDestroy() {
        hid.stop()
        super.onDestroy()
    }
}

class ModState {
    var shift by mutableStateOf(false)
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    fun bits() = (if (ctrl) 1 else 0) or (if (shift) 2 else 0) or (if (alt) 4 else 0)
    fun clear() {
        shift = false
        ctrl = false
        alt = false
    }
}

@Composable
fun App(hid: HidManager) {
    var tab by remember { mutableStateOf(0) }
    val mods = remember { ModState() }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val titles = listOf("Connect", "Touchpad", "Keyboard", "Extra", "Game")
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF121212))
            .statusBarsPadding()
    ) {
        if (!landscape) {
            Text(
                hid.status.value,
                color = if (hid.connected.value) Color(0xFF66BB6A) else Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                textAlign = TextAlign.Center
            )
        }
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
            titles.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        when (tab) {
            0 -> ConnectScreen(hid)
            1 -> TouchpadScreen(hid)
            2 -> KeyboardScreen(hid, mods, landscape)
            3 -> ExtraScreen(hid, mods)
            else -> GameScreen(hid, landscape)
        }
    }
}

@Composable
fun ConnectScreen(hid: HidManager) {
    val ctx = LocalContext.current
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "১) 'Discoverable' চাপো  ২) Samsung-এর Bluetooth সেটিংসে এই ফোন খুঁজে pair করো  " +
                "৩) এখানে Refresh চেপে Samsung বেছে Connect করো।",
            color = Color.LightGray, fontSize = 14.sp
        )
        Text(
            hid.status.value,
            color = if (hid.connected.value) Color(0xFF66BB6A) else Color.White,
            fontSize = 14.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                ctx.startActivity(
                    Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                )
            }) { Text("Discoverable") }
            Button(onClick = { hid.refreshBonded() }) { Text("Refresh") }
            if (hid.connected.value) Button(onClick = { hid.disconnect() }) { Text("Disconnect") }
        }
        hid.bonded.forEach { d ->
            @Suppress("MissingPermission")
            val name = d.name ?: d.address
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF263238), RoundedCornerShape(10.dp))
                    .clickable { hid.connect(d) }
                    .padding(16.dp)
            ) { Text(name, color = Color.White) }
        }
    }
}

// ---------------- Touchpad ----------------

@Composable
fun TouchpadScreen(hid: HidManager) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Touchpad(hid, Modifier.weight(1f).fillMaxWidth())
        Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MouseButton("Left", 1, hid, Modifier.weight(1f))
            MouseButton("Right", 2, hid, Modifier.weight(1f))
        }
    }
}

@Composable
fun MouseButton(label: String, mask: Int, hid: HidManager, modifier: Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .background(Color(0xFF37474F), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    hid.setButton(mask, true)
                    tryAwaitRelease()
                    hid.setButton(mask, false)
                })
            },
        contentAlignment = Alignment.Center
    ) { Text(label, color = Color.White) }
}

@Composable
fun Touchpad(hid: HidManager, modifier: Modifier) {
    val sensitivity = 1.6f      // কার্সর কত দ্রুত চলবে
    val scrollPixels = 18f      // কত pixel নড়লে scroll এক ধাপ
    Box(
        modifier
            .background(Color(0xFF1E1E1E), RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    val t0 = System.currentTimeMillis()
                    var maxPointers = 1
                    var dist = 0f
                    var ax = 0f
                    var ay = 0f
                    var sy = 0f
                    do {
                        val ev = awaitPointerEvent()
                        val down = ev.changes.filter { it.pressed }
                        maxPointers = maxOf(maxPointers, down.size)
                        if (down.size == 1) {
                            val d = down[0].positionChange()
                            dist += abs(d.x) + abs(d.y)
                            ax += d.x * sensitivity
                            ay += d.y * sensitivity
                            val ix = ax.toInt()
                            val iy = ay.toInt()
                            if (ix != 0 || iy != 0) {
                                hid.move(ix, iy)
                                ax -= ix
                                ay -= iy
                            }
                        } else if (down.size >= 2) {
                            val dy = down.map { it.positionChange().y }.average().toFloat()
                            dist += abs(dy)
                            sy += dy / scrollPixels
                            val w = sy.toInt()
                            if (w != 0) {
                                hid.scroll(w)   // উল্টো দিক চাইলে -w করো
                                sy -= w
                            }
                        }
                        ev.changes.forEach { it.consume() }
                    } while (ev.changes.any { it.pressed })

                    // ছোট ট্যাপ = click (১ আঙুল = left, ২ আঙুল = right)
                    if (dist < 12f && System.currentTimeMillis() - t0 < 250) {
                        hid.click(if (maxPointers >= 2) 2 else 1)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text("Touchpad", color = Color(0xFF555555))
    }
}

// ---------------- Keyboard ----------------

private data class Key(val label: String, val shifted: String, val usage: Int, val weight: Float = 1f)

private fun letter(c: Char) = Key(c.toString(), c.uppercase(), 0x04 + (c - 'a'))

private val digitShift = "!@#$%^&*()"
private val digits = (1..10).map { i ->
    val ch = if (i == 10) '0' else ('0' + i)
    Key(ch.toString(), digitShift[i - 1].toString(), if (i == 10) 0x27 else 0x1E + i - 1)
}

private val row0 = listOf(
    Key("Esc", "Esc", 0x29, 1.4f), Key("Tab", "Tab", 0x2B, 1.4f),
    Key("`", "~", 0x35), Key("-", "_", 0x2D), Key("=", "+", 0x2E),
    Key("[", "{", 0x2F), Key("]", "}", 0x30), Key("\\", "|", 0x31),
    Key(";", ":", 0x33), Key("'", "\"", 0x34)
)
private val row1 = digits + Key("⌫", "⌫", 0x2A, 1.5f)
private val row2 = "qwertyuiop".map { letter(it) }
private val row3 = listOf(Key("Caps", "Caps", 0x39, 1.5f)) + "asdfghjkl".map { letter(it) } +
    Key("Enter", "Enter", 0x28, 1.6f)
private val row4 = "zxcvbnm".map { letter(it) } +
    listOf(Key(",", "<", 0x36), Key(".", ">", 0x37), Key("/", "?", 0x38))
private val arrows = listOf(
    Key("←", "←", 0x50), Key("↓", "↓", 0x51), Key("↑", "↑", 0x52), Key("→", "→", 0x4F)
)

/** fill = true হলে (ফোন আড়াআড়ি) কিবোর্ড পুরো স্ক্রিন জুড়ে বড় হয় */
@Composable
fun KeyboardScreen(hid: HidManager, mods: ModState, fill: Boolean) {
    fun press(k: Key) {
        hid.sendKey(mods.bits(), k.usage)
        mods.clear()
    }

    @Composable
    fun KeyRow(keys: List<Key>, rowMod: Modifier, leading: @Composable () -> Unit = {}) {
        Row(rowMod.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            leading()
            keys.forEach { k ->
                KeyBox(if (mods.shift) k.shifted else k.label, false, Modifier.weight(k.weight)) { press(k) }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val rowMod = if (fill) Modifier.weight(1f) else Modifier.height(52.dp)
        KeyRow(row0, rowMod)
        KeyRow(row1, rowMod)
        KeyRow(row2, rowMod)
        KeyRow(row3, rowMod)
        KeyRow(row4, rowMod, leading = {
            KeyBox("Shift", mods.shift, Modifier.weight(1.5f)) { mods.shift = !mods.shift }
        })
        Row(rowMod.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            KeyBox("Ctrl", mods.ctrl, Modifier.weight(1.3f)) { mods.ctrl = !mods.ctrl }
            KeyBox("Alt", mods.alt, Modifier.weight(1.3f)) { mods.alt = !mods.alt }
            KeyBox("Space", false, Modifier.weight(4f)) { press(Key(" ", " ", 0x2C)) }
            arrows.forEach { k -> KeyBox(k.label, false, Modifier.weight(1f)) { press(k) } }
        }
    }
}

// ---------------- Extra: F-keys, navigation, media ----------------

@Composable
fun ExtraScreen(hid: HidManager, mods: ModState) {
    fun key(label: String, usage: Int): Triple<String, Boolean, () -> Unit> =
        Triple(label, false, { hid.sendKey(mods.bits(), usage); mods.clear() })

    fun media(label: String, usage: Int): Triple<String, Boolean, () -> Unit> =
        Triple(label, false, { hid.sendConsumer(usage) })

    fun toggle(label: String, on: Boolean, flip: () -> Unit): Triple<String, Boolean, () -> Unit> =
        Triple(label, on, flip)

    Column(
        Modifier
            .fillMaxSize()
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ActionRow(
            listOf(
                toggle("Shift", mods.shift) { mods.shift = !mods.shift },
                toggle("Ctrl", mods.ctrl) { mods.ctrl = !mods.ctrl },
                toggle("Alt", mods.alt) { mods.alt = !mods.alt }
            )
        )
        ActionRow((1..6).map { key("F$it", 0x3A + it - 1) })
        ActionRow((7..12).map { key("F$it", 0x3A + it - 1) })
        ActionRow(listOf(key("Home", 0x4A), key("End", 0x4D), key("PgUp", 0x4B), key("PgDn", 0x4E)))
        ActionRow(listOf(key("Delete", 0x4C), key("Caps Lock", 0x39)))
        ActionRow(listOf(media("Vol -", 0xEA), media("Vol +", 0xE9), media("Mute", 0xE2)))
        ActionRow(listOf(media("Prev", 0xB6), media("Play/Pause", 0xCD), media("Next", 0xB5)))
    }
}

@Composable
private fun ColumnScope.ActionRow(items: List<Triple<String, Boolean, () -> Unit>>) {
    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (label, active, action) ->
            KeyBox(label, active, Modifier.weight(1f), action)
        }
    }
}

// ---------------- Game: অর্ধেক touchpad + অর্ধেক game key ----------------

private data class GKey(val label: String, val usage: Int, val mod: Int = 0, val weight: Float = 1f)

private fun gl(c: Char) = GKey(c.toString().uppercase(), 0x04 + (c - 'a'))

private val gameRows = listOf(
    listOf(GKey("Esc", 0x29), GKey("1", 0x1E), GKey("2", 0x1F), GKey("3", 0x20), GKey("4", 0x21), GKey("5", 0x22)),
    listOf(GKey("Tab", 0x2B)) + "qwert".map { gl(it) },
    listOf(GKey("Shift", 0, 0x02)) + "asdfg".map { gl(it) },
    listOf(GKey("Ctrl", 0, 0x01)) + "zxcvb".map { gl(it) },
    listOf(GKey("Alt", 0, 0x04), GKey("Space", 0x2C, 0, 3f), gl('m'), GKey("Enter", 0x28))
)

@Composable
fun GameScreen(hid: HidManager, landscape: Boolean) {
    DisposableEffect(Unit) {
        onDispose { hid.releaseAll() }
    }
    if (landscape) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GamePad(hid, Modifier.weight(1f).fillMaxSize())
            GameKeys(hid, Modifier.weight(1f).fillMaxSize())
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GamePad(hid, Modifier.weight(1f).fillMaxWidth())
            GameKeys(hid, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun GamePad(hid: HidManager, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Touchpad(hid, Modifier.weight(1f).fillMaxWidth())
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MouseButton("Left", 1, hid, Modifier.weight(1f))
            MouseButton("Right", 2, hid, Modifier.weight(1f))
        }
    }
}

@Composable
private fun GameKeys(hid: HidManager, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        gameRows.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { k -> HoldKey(k, hid, Modifier.weight(k.weight)) }
            }
        }
    }
}

/** চেপে ধরে রাখলে key চাপা থাকে (দৌড়ানো, ক্রাউচ ইত্যাদির জন্য) */
@Composable
private fun HoldKey(k: GKey, hid: HidManager, modifier: Modifier) {
    var down by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxSize()
            .background(
                if (down) Color(0xFF1976D2) else Color(0xFF37474F),
                RoundedCornerShape(8.dp)
            )
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    down = true
                    if (k.mod != 0) hid.holdMod(k.mod, true) else hid.holdKey(k.usage, true)
                    tryAwaitRelease()
                    if (k.mod != 0) hid.holdMod(k.mod, false) else hid.holdKey(k.usage, false)
                    down = false
                })
            },
        contentAlignment = Alignment.Center
    ) { Text(k.label, color = Color.White, fontSize = 16.sp) }
}

@Composable
private fun KeyBox(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(
                if (active) Color(0xFF1976D2) else Color(0xFF37474F),
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = Color.White, fontSize = 16.sp) }
}
