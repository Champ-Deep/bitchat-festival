package com.bitchat.android.festival

import android.view.WindowManager
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitchat.android.core.ui.component.sheet.BitchatBottomSheet
import com.bitchat.android.core.ui.component.sheet.BitchatSheetTitle
import com.bitchat.android.core.ui.component.sheet.BitchatSheetTopBar
import com.bitchat.android.geohash.LocationChannelManager
import com.bitchat.android.ui.ChatViewModel
import kotlinx.coroutines.delay

/** Hosts whichever festival screen is open. Placed once in ChatScreen. */
@Composable
fun FestivalOverlayHost(viewModel: ChatViewModel) {
    val overlay by FestivalKit.overlay.collectAsStateWithLifecycle()
    when (overlay) {
        FestivalKit.Overlay.PANEL -> FestivalPanelSheet(viewModel, onDismiss = FestivalKit::dismiss)
        FestivalKit.Overlay.FINDER -> FestivalFinderSheet(viewModel, onDismiss = FestivalKit::dismiss)
        FestivalKit.Overlay.BEACON -> FestivalBeacon(viewModel, onDismiss = FestivalKit::dismiss)
        FestivalKit.Overlay.NONE -> Unit
    }
}

private fun crewFor(viewModel: ChatViewModel): List<String> {
    val connected = viewModel.connectedPeers.value
    val me = viewModel.meshServiceFacade.myPeerID
    return connected.filter { it != me && runCatching { viewModel.isFavorite(it) }.getOrDefault(false) }.distinct()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FestivalPanelSheet(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val connected by viewModel.connectedPeers.collectAsStateWithLifecycle()
    val nicknames by viewModel.peerNicknames.collectAsStateWithLifecycle()
    val favorites by viewModel.favoritePeers.collectAsStateWithLifecycle()
    var locationOn by remember { mutableStateOf(FestivalKit.locationSharingOn()) }
    var toEveryone by remember { mutableStateOf(false) }
    var customPlace by remember { mutableStateOf("") }
    var lastSent by remember { mutableStateOf<String?>(null) }
    var confirmSos by remember { mutableStateOf(false) }
    val crew = remember(connected, favorites) { crewFor(viewModel) }

    LaunchedEffect(Unit) { FestivalKit.refreshLocationQuietly() }

    fun send(command: String, label: String) {
        viewModel.sendMessage(command)
        lastSent = label
    }

    BitchatBottomSheet(onDismissRequest = onDismiss) {
        BitchatSheetTopBar(onClose = onDismiss, title = { BitchatSheetTitle("festival kit") })
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionLabel("your crew in range")
            if (crew.isEmpty()) {
                Hint("Nobody yet. Star friends in the people list to make them your crew. Crew messages go to each of them as a private message, and iPhones read them like any other message.")
            } else {
                Text(
                    crew.joinToString(", ") { nicknames[it] ?: it.take(8) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (!locationOn) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Hint("Location is off, so meet pins go out as words only.", Modifier.weight(1f))
                    TextButton(onClick = {
                        runCatching { LocationChannelManager.getInstance(context).enableLocationServices() }
                        locationOn = FestivalKit.locationSharingOn()
                        FestivalKit.refreshLocationQuietly()
                    }) { Text("turn on") }
                }
            }

            SectionLabel(if (toEveryone) "drop a pin for everyone nearby" else "meet my crew at")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint("Send to everyone nearby instead of crew", Modifier.weight(1f))
                Switch(checked = toEveryone, onCheckedChange = { toEveryone = it })
            }
            val meetCommand = if (toEveryone) "/pin" else "/meet"
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { send("$meetCommand here", "pin: right where I am") }) { Text("right where I am") }
                FestivalPresets.meetSpots.forEach { spot ->
                    OutlinedButton(onClick = { send("$meetCommand $spot", "pin: $spot") }) { Text(spot.lowercase()) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customPlace,
                    onValueChange = { customPlace = it.take(FestivalText.MAX_NOTE_CHARS) },
                    singleLine = true,
                    label = { Text("somewhere else") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = customPlace.isNotBlank(),
                    onClick = {
                        send("$meetCommand ${customPlace.trim()}", "pin: ${customPlace.trim()}")
                        customPlace = ""
                    }
                ) { Text("send") }
            }

            SectionLabel("tell my crew")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FestivalPresets.statuses.forEach { status ->
                    OutlinedButton(onClick = { send("/crew ${FestivalText.status(status)}", status) }) { Text(status.lowercase()) }
                }
            }

            SectionLabel("find each other")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { FestivalKit.show(FestivalKit.Overlay.FINDER) }, modifier = Modifier.weight(1f)) {
                    Text("hot or cold finder")
                }
                Button(onClick = { FestivalKit.show(FestivalKit.Overlay.BEACON) }, modifier = Modifier.weight(1f)) {
                    Text("spot me screen")
                }
            }
            Button(
                onClick = { confirmSos = true },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth()
            ) { Text("I'm lost, send SOS to my crew") }

            lastSent?.let { Hint("sent: $it. Check the chat for who got it.") }
            Hint("Everything here is a normal bitchat message, so friends on iPhone bitchat get it too. Android festival builds also show distance and direction under pins.")
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmSos) {
        AlertDialog(
            onDismissRequest = { confirmSos = false },
            title = { Text("Send SOS to your crew?") },
            text = { Text("Your crew gets a private message with your location if location is on. Their phones buzz hard.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmSos = false
                    send("/sos", "SOS")
                }) { Text("send SOS") }
            },
            dismissButton = { TextButton(onClick = { confirmSos = false }) { Text("cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FestivalFinderSheet(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val smoothed = remember { mutableStateMapOf<String, Double>() }
    val trends = remember { mutableStateMapOf<String, Proximity.Trend>() }
    var names by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var crew by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        val lastShown = HashMap<String, Int>()
        while (true) {
            val rssi = runCatching { viewModel.meshServiceFacade.getPeerRSSI() }.getOrDefault(emptyMap())
            names = runCatching { viewModel.meshServiceFacade.getPeerNicknames() }.getOrDefault(emptyMap())
            crew = crewFor(viewModel).toSet()
            rssi.forEach { (peer, sample) ->
                if (Proximity.band(sample) == Proximity.Band.UNKNOWN) return@forEach
                val next = Proximity.smooth(smoothed[peer], sample)
                smoothed[peer] = next
                val rounded = next.toInt()
                trends[peer] = Proximity.trend(lastShown[peer], rounded)
                if (trends[peer] != Proximity.Trend.STEADY || lastShown[peer] == null) lastShown[peer] = rounded
            }
            smoothed.keys.toList().filter { it !in rssi.keys }.forEach {
                smoothed.remove(it)
                trends.remove(it)
                lastShown.remove(it)
            }
            delay(1_000)
        }
    }

    BitchatBottomSheet(onDismissRequest = onDismiss) {
        BitchatSheetTopBar(onClose = onDismiss, title = { BitchatSheetTitle("hot or cold finder") })
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Hint("Walk slowly and watch the bars. This uses Bluetooth signal, so it only sees phones in direct range, roughly 10 to 30 m in a crowd. Pockets and bodies weaken it.")
            val rows = smoothed.entries
                .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.key in crew }.thenByDescending { it.value })
            if (rows.isEmpty()) {
                Hint("No direct signal yet. Keep bitchat open on both phones.")
            }
            rows.forEach { (peer, value) ->
                val band = Proximity.band(value.toInt())
                val trend = trends[peer] ?: Proximity.Trend.STEADY
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (peer in crew) "★ " else "") + (names[peer] ?: peer.take(8)),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "${band.label} · ${trend.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SignalBars(band.bars)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SignalBars(bars: Int) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (i in 1..4) {
            Box(
                Modifier
                    .width(6.dp)
                    .height((6 + i * 5).dp)
                    .background(
                        if (i <= bars) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                        RoundedCornerShape(2.dp)
                    )
            )
        }
    }
}

private val beaconColors = listOf(
    Color(0xFFFF2D55), Color(0xFF00E5FF), Color(0xFFFFD60A),
    Color(0xFF30D158), Color(0xFFBF5AF2), Color(0xFFFF9F0A)
)

/** Full-screen colour pulse with your name, held up so friends can spot you in a crowd. */
@Composable
private fun FestivalBeacon(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    val nickname by viewModel.nickname.collectAsStateWithLifecycle()
    val label = FestivalKit.beaconText.ifBlank { nickname }.ifBlank { "here" }
    val base = beaconColors[(label.hashCode() and 0x7fffffff) % beaconColors.size]
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            val previous = window?.attributes?.screenBrightness
            window?.let {
                val attrs = it.attributes
                attrs.screenBrightness = 1f
                it.attributes = attrs
                it.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                window?.let {
                    val attrs = it.attributes
                    attrs.screenBrightness = previous ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    it.attributes = attrs
                    it.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        // Slow pulse (under 1 flash per second) so it is easy on the eyes.
        val transition = rememberInfiniteTransition(label = "beacon")
        val color by transition.animateColor(
            initialValue = base,
            targetValue = Color.White,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "beaconColor"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(color)
                .clickable { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    label.uppercase(),
                    color = Color.Black,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    lineHeight = 68.sp,
                    modifier = Modifier.padding(24.dp)
                )
                Text("hold your phone up · tap to close", color = Color.Black, fontSize = 16.sp)
            }
        }
    }
}

/** Distance and direction under a festival pin, drawn by festival builds only. */
@Composable
fun FestivalMessageHint(content: String, modifier: Modifier = Modifier) {
    val signal = remember(content) { FestivalText.parse(content) }
    val point = signal?.point ?: return
    val me by FestivalKit.myLocation.collectAsStateWithLifecycle()
    LaunchedEffect(point) { if (FestivalKit.myLocation.value == null) FestivalKit.refreshLocationQuietly() }
    val here = me
    val text = if (here != null) {
        val prefix = if (signal.kind == FestivalKind.SOS) "SOS from " else ""
        "↳ $prefix${GeoMath.describe(here, point)}"
    } else {
        "↳ pin shared. Turn on location to see how far."
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (signal.kind == FestivalKind.SOS) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 2.dp, start = 2.dp)
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}
