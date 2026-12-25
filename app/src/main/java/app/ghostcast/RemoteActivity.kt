package app.ghostcast

import android.content.Context
import android.hardware.ConsumerIrManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val KEYS = listOf(
    "Power", "Mute", "Menu",
    "Vol +", "Up", "CH +",
    "Left", "OK", "Right",
    "Vol -", "Down", "CH -",
    "Exit", "Info", "EPG",
    "1", "2", "3", "4", "5", "6", "7", "8", "9",
    "TV/Radio", "0", "Recall"
)

// Common NEC addresses first, then every other 8-bit address
private val ADDRESSES = (listOf(0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0xFF) + (0..255)).distinct()

private fun nec(address: Int, command: Int): IntArray {
    val bytes = intArrayOf(address, address.inv() and 0xFF, command, command.inv() and 0xFF)
    val out = mutableListOf(9000, 4500)
    for (b in bytes) for (i in 0..7) {
        out += 560
        out += if ((b shr i) and 1 == 1) 1690 else 560
    }
    out += 560
    return out.toIntArray()
}

class RemoteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ir = getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
        val prefs = getSharedPreferences("leg_remote", Context.MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Remote(ir, prefs) }
            }
        }
    }
}

@Composable
private fun Remote(ir: ConsumerIrManager?, prefs: android.content.SharedPreferences) {
    var index by remember { mutableIntStateOf(prefs.getInt("pos", 0)) }
    var scanning by remember { mutableStateOf(false) }
    var finder by remember { mutableStateOf(true) }
    var assigning by remember { mutableStateOf(false) }
    var saved by remember { mutableIntStateOf(0) }

    val address = ADDRESSES[index / 256]
    val command = index % 256
    val max = ADDRESSES.size * 256 - 1

    fun send(code: Int) {
        runCatching { ir?.transmit(38000, nec(ADDRESSES[code / 256], code % 256)) }
    }
    fun step(by: Int) {
        index = (index + by).coerceIn(0, max)
        prefs.edit().putInt("pos", index).apply()
        send(index)
    }

    LaunchedEffect(scanning) {
        while (scanning && index < max) {
            step(1)
            delay(350)
        }
        scanning = false
    }

    Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("LEG Remote", style = MaterialTheme.typography.headlineSmall)
        if (ir?.hasIrEmitter() != true) Text("No IR blaster found on this phone.")
        TextButton(onClick = { finder = !finder; scanning = false; assigning = false }) {
            Text(if (finder) "Show remote" else "Show code finder")
        }
        if (finder) {
            Text("Address %02X  Command %02X".format(address, command))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scanning = !scanning; assigning = false }) {
                    Text(if (scanning) "It reacted! Stop" else "Scan")
                }
                OutlinedButton(onClick = { scanning = false; step(-1) }) { Text("Back") }
                OutlinedButton(onClick = { scanning = false; step(1) }) { Text("Next") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scanning = false; send(index) }) { Text("Resend") }
                OutlinedButton(onClick = { scanning = false; index = (index + 256).coerceAtMost(max) }) { Text("Skip address") }
            }
            Button(onClick = { scanning = false; assigning = true }) { Text("Save this code to a button") }
            if (assigning) Text("Tap the button name below:")
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(KEYS) { key ->
                val code = if (saved >= 0) prefs.getInt("key_$key", -1) else -1
                FilledTonalButton(
                    enabled = assigning || code >= 0,
                    onClick = {
                        if (assigning) {
                            prefs.edit().putInt("key_$key", index).apply()
                            assigning = false
                            saved++
                        } else {
                            send(code)
                        }
                    }
                ) { Text(key, maxLines = 1) }
            }
        }
    }
}
