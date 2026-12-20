package com.ashcastle.duckyslicer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.delay

internal data class LocalPrinter(val name: String, val url: String)

// A DNS-SD advertisement is an untrusted address suggestion. Never use a TXT hostname,
// API token or arbitrary URI. Only allow a local address and simple reverse-proxy segments.
internal fun localPrinterCandidate(
    label: String,
    addresses: List<InetAddress>,
    port: Int,
    prefix: String?,
): LocalPrinter? {
    if (port !in 1..65535) return null
    val ip = addresses.sortedBy { if (it is Inet4Address) 0 else 1 }.firstOrNull {
        !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isMulticastAddress &&
            (it is Inet4Address && (it.isSiteLocalAddress || it.isLinkLocalAddress) ||
                it.address.size == 16 && (it.address[0].toInt() and 0xfe) == 0xfc)
    } ?: return null
    val host = ip.hostAddress?.substringBefore('%') ?: return null
    val path = prefix.orEmpty().trim('/').takeIf { value ->
        value.length <= 192 && (value.isEmpty() || value.split('/').all { part ->
            part.isNotEmpty() && part != "." && part != ".." &&
                part.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_.~" }
        })
    } ?: return null
    val name = label.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
        .trim().take(100).ifBlank { host }
    val ipLiteral = if (ip is Inet4Address) host else "[$host]"
    return LocalPrinter(name, "http://$ipLiteral:$port" + if (path.isBlank()) "" else "/$path")
}

private val RemoteDeviceKind.serviceType: String get() = when (this) {
    RemoteDeviceKind.KLIPPER -> "_moonraker._tcp."
    RemoteDeviceKind.OCTOPRINT -> "_octoprint._tcp."
}

// Android 8 through 13 allow one in-flight resolution. Keep callbacks and shutdown
// on the main thread and ignore late results when the dialog, tab or activity changes.
@Suppress("DEPRECATION")
private class PrinterBrowseSession(
    context: Context,
    private val kind: RemoteDeviceKind,
    private val update: (List<LocalPrinter>) -> Unit,
    private val unavailable: () -> Unit,
) : NsdManager.DiscoveryListener {
    private val manager = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val pending = linkedMapOf<String, NsdServiceInfo>()
    private val found = linkedMapOf<String, LocalPrinter>()
    private var resolving: NsdServiceInfo? = null
    private var active = false

    fun start() {
        val service = manager ?: return unavailable()
        active = true
        try {
            service.discoverServices(kind.serviceType, NsdManager.PROTOCOL_DNS_SD, this)
        } catch (_: RuntimeException) {
            active = false
            unavailable()
        }
    }

    fun stop() {
        if (!active) return
        active = false
        pending.clear()
        found.clear()
        runCatching { manager?.stopServiceDiscovery(this) }
    }

    override fun onDiscoveryStarted(type: String) = Unit
    override fun onDiscoveryStopped(type: String) = Unit
    override fun onStopDiscoveryFailed(type: String, error: Int) = Unit

    override fun onStartDiscoveryFailed(type: String, error: Int) {
        main.post {
            if (active) {
                stop()
                unavailable()
            }
        }
    }

    override fun onServiceFound(info: NsdServiceInfo) {
        main.post {
            val key = info.serviceName ?: return@post
            if (!active || key in found || key in pending || found.size + pending.size >= 24) return@post
            pending[key] = info
            next()
        }
    }

    override fun onServiceLost(info: NsdServiceInfo) {
        main.post {
            if (active) {
                pending.remove(info.serviceName)
                if (found.remove(info.serviceName) != null) publish()
            }
        }
    }

    private fun publish() = update(found.values.distinctBy { it.url }.sortedBy { it.name })

    private fun next() {
        if (!active || resolving != null) return
        val info = pending.values.firstOrNull() ?: return
        resolving = info
        fun complete(result: NsdServiceInfo?) {
            main.post {
                if (!active || resolving !== info) return@post
                resolving = null
                if (pending[info.serviceName] === info) {
                    pending.remove(info.serviceName)
                    if (result != null) {
                        val addresses = if (Build.VERSION.SDK_INT >= 34) result.hostAddresses else listOfNotNull(result.host)
                        val key = if (kind == RemoteDeviceKind.KLIPPER) "route_prefix" else "path"
                        val path = result.attributes[key]?.toString(Charsets.UTF_8)
                        localPrinterCandidate(info.serviceName, addresses, result.port, path)?.let {
                            found[info.serviceName] = it
                            publish()
                        }
                    }
                }
                next()
            }
        }
        try {
            manager?.resolveService(info, object : NsdManager.ResolveListener {
                override fun onServiceResolved(result: NsdServiceInfo) = complete(result)
                override fun onResolveFailed(service: NsdServiceInfo, error: Int) = complete(null)
            })
        } catch (_: RuntimeException) {
            complete(null)
        }
    }
}

@Composable
internal fun FindLocalPrinter(kind: RemoteDeviceKind, onSelect: (LocalPrinter) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var searching by remember(kind) { mutableStateOf(false) }
    var finished by remember(kind) { mutableStateOf(false) }
    var unavailable by remember(kind) { mutableStateOf(false) }
    var choices by remember(kind) { mutableStateOf(emptyList<LocalPrinter>()) }
    if (searching) {
        DisposableEffect(kind, owner, context) {
            val session = PrinterBrowseSession(context, kind, { choices = it }) {
                unavailable = true
                searching = false
            }
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) {
                    session.stop()
                    searching = false
                    choices = emptyList()
                }
            }
            owner.lifecycle.addObserver(observer)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) session.start()
            else searching = false
            onDispose {
                session.stop()
                owner.lifecycle.removeObserver(observer)
            }
        }
        LaunchedEffect(kind) {
            delay(10_000)
            searching = false
            finished = true
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(if (searching) R.string.lan_searching else R.string.lan_find),
            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = DuckyPalette.text, fontWeight = FontWeight.SemiBold,
        )
        TextButton(onClick = {
            if (!searching) choices = emptyList()
            finished = false
            unavailable = false
            searching = !searching
        }) { Text(stringResource(if (searching) R.string.lan_stop else R.string.lan_search)) }
    }
    if (unavailable || finished && choices.isEmpty()) {
        AssistNote(stringResource(if (unavailable) R.string.lan_unavailable else R.string.lan_no_results))
    }
    if (choices.isNotEmpty()) {
        AssistNote(stringResource(R.string.lan_pick_hint))
        choices.forEach { candidate ->
            Surface(
                onClick = {
                    searching = false
                    choices = emptyList()
                    finished = false
                    onSelect(candidate)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                color = DuckyPalette.raised, shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(horizontal = 15.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(candidate.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Medium, color = DuckyPalette.text)
                    Text(candidate.url, color = DuckyPalette.textMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
