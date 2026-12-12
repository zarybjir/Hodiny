package cz.stihnuto.panel.tapo

import android.util.Log
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Najde hub topení v domácí síti, když změnil IP adresu (router mu po výpadku přidělil jinou).
 *
 * 1. Zeptá se celé sítě stejně jako aplikace TP-Link (UDP na port 20002) — zařízení Tapo/Kasa
 *    odpoví svým typem a adresou.
 * 2. Když nikdo neodpoví (router vysílání do sítě blokuje), projde adresy v domácí síti a hledá,
 *    kdo má otevřený port 80.
 *
 * Kandidát se ověří přihlášením k hubu (jen zabezpečeným protokolem KLAP, který heslo neposílá),
 * takže se hodiny nikdy nepřipojí k cizímu zařízení a nikomu cizímu neprozradí heslo.
 */
object HubFinder {
    // dotaz na zařízení Tapo/Kasa (stejný jako v knihovně python-kasa)
    private val QUERY = hex("020000010000000000000000463cb5d3")

    class Found(val ip: String, val via: String)

    /** Vrátí adresu hubu, ke kterému se dá přihlásit, nebo null. Běží několik vteřin — volat na pozadí. */
    fun find(user: String, pass: String, skip: String? = null): Found? {
        val local = localNetwork() ?: return null
        // 1) dotaz do celé sítě: huby dopředu
        val answered = broadcast(local)
        val ordered = answered.sortedByDescending { it.second }.map { it.first }.filter { it != skip }
        for (ip in ordered) if (verify(ip, user, pass)) return Found(ip, "odpověď na dotaz do sítě")
        // 2) projít adresy v síti, kdo poslouchá na portu 80
        val open = scan(local).filter { it != skip && it !in ordered && it != local.self }
        for (ip in open) if (verify(ip, user, pass)) return Found(ip, "prohledání sítě")
        return null
    }

    private class Net(val self: String, val base: Int, val prefix: Int, val broadcastAddr: InetAddress)

    /** Adresa hodin v domácí síti a její rozsah (u velkých sítí jen /24 kolem hodin). */
    private fun localNetwork(): Net? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("p2p") }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { nif -> nif.interfaceAddresses.filter { it.address is Inet4Address }.map { it } }
            .firstOrNull { TapoHub.isHomeAddress(it.address.hostAddress ?: "") }
            ?.let { ia ->
                val ip = ia.address.hostAddress!!
                val v = toInt(ip)
                val prefix = ia.networkPrefixLength.toInt().coerceIn(24, 30)
                val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
                Net(ip, v and mask, prefix, ia.broadcast ?: InetAddress.getByName(fromInt((v and mask) or mask.inv())))
            }
    } catch (e: Exception) {
        Log.w("Panel", "hub: síť", e); null
    }

    /** Pošle dotaz do sítě a sbírá odpovědi ~2 s. Vrací (IP, je to hub). */
    private fun broadcast(net: Net): List<Pair<String, Boolean>> {
        val out = LinkedHashMap<String, Boolean>()
        try {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 400
                repeat(2) {
                    s.send(DatagramPacket(QUERY, QUERY.size, net.broadcastAddr, 20002))
                    try { s.send(DatagramPacket(QUERY, QUERY.size, InetAddress.getByName("255.255.255.255"), 20002)) } catch (_: Exception) {}
                }
                val buf = ByteArray(4096)
                val end = System.currentTimeMillis() + 2000
                while (System.currentTimeMillis() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (e: java.net.SocketTimeoutException) { continue }
                    val ip = p.address.hostAddress ?: continue
                    if (!TapoHub.isHomeAddress(ip)) continue
                    // za 16bajtovou hlavičkou je JSON s typem zařízení
                    val hub = try {
                        val j = JSONObject(String(buf, 16, (p.length - 16).coerceAtLeast(0), Charsets.UTF_8))
                        j.optJSONObject("result")?.optString("device_type").orEmpty().contains("HUB", true)
                    } catch (e: Exception) { false }
                    out[ip] = (out[ip] ?: false) || hub
                }
            }
        } catch (e: Exception) {
            Log.w("Panel", "hub: dotaz do sítě", e)
        }
        return out.map { it.key to it.value }
    }

    /** Projde rozsah sítě (nejvýš 254 adres) a vrátí ty, kde je otevřený port 80. */
    private fun scan(net: Net): List<String> {
        val count = ((1 shl (32 - net.prefix)) - 2).coerceIn(1, 254)
        val pool = Executors.newFixedThreadPool(32)
        try {
            val tasks = (1..count).map { i ->
                val ip = fromInt(net.base + i)
                Callable {
                    try {
                        Socket().use { it.connect(InetSocketAddress(ip, 80), 350) }; ip
                    } catch (e: Exception) { null }
                }
            }
            return pool.invokeAll(tasks, 20, TimeUnit.SECONDS).mapNotNull { f -> try { f.get() } catch (e: Exception) { null } }
        } finally {
            pool.shutdownNow()
        }
    }

    /** Je na adrese hub, ke kterému se dá přihlásit naším účtem? Jen KLAP — heslo se neposílá. */
    private fun verify(ip: String, user: String, pass: String): Boolean = try {
        TapoHub(ip, user, pass, klapOnly = true).children()
        true
    } catch (e: Exception) {
        false
    }

    private fun toInt(ip: String) = ip.split('.').fold(0) { acc, p -> (acc shl 8) or p.toInt() }
    private fun fromInt(v: Int) = "${(v ushr 24) and 255}.${(v ushr 16) and 255}.${(v ushr 8) and 255}.${v and 255}"
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
