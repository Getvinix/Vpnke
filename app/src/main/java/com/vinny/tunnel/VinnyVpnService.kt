package com.vinny.tunnel

import android.app.*
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Proxy

class VinnyVpnService : VpnService() {

    private var boxService: Any? = null
    private var tunFd: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "DISCONNECT") {
            stopVpn()
            return START_NOT_STICKY
        }

        val name = intent?.getStringExtra("name") ?: "Server"
        val type = intent?.getStringExtra("type") ?: "SSH"
        startForeground(1, notification(name, type))

        Thread {
            try {
                startSingBox(intent!!)
                Log.i("VinnyTunnel", "sing-box started")
            } catch (e: Exception) {
                Log.e("VinnyTunnel", "Failed", e)
                stopVpn()
            }
        }.start()

        return START_STICKY
    }

    private fun startSingBox(intent: Intent) {
        val libbox = Class.forName("io.nekohasekai.libbox.Libbox")

        // Libbox.setup(...)
        try {
            val setup = libbox.methods.first { it.name == "setup" }
            val args = setup.parameterTypes.map { param ->
                when {
                    param == String::class.java -> filesDir.absolutePath
                    param == Boolean::class.javaPrimitiveType -> false
                    param == Int::class.javaPrimitiveType -> 0
                    param == Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            }.toTypedArray()
            // paths: base, working, temp
            var stringIndex = 0
            val paths = listOf(
                filesDir.absolutePath,
                File(filesDir, "working").apply { mkdirs() }.absolutePath,
                cacheDir.absolutePath
            )
            for (i in args.indices) {
                if (setup.parameterTypes[i] == String::class.java && stringIndex < paths.size) {
                    args[i] = paths[stringIndex++]
                }
            }
            setup.invoke(null, *args)
        } catch (e: Exception) {
            Log.w("VinnyTunnel", "setup skipped: ${e.message}")
        }

        val platformInterfaceClass =
            Class.forName("io.nekohasekai.libbox.PlatformInterface")

        val platform = Proxy.newProxyInstance(
            platformInterfaceClass.classLoader,
            arrayOf(platformInterfaceClass)
        ) { _, method, args ->
            when (method.name) {
                "openTun" -> openTun()
                "autoDetectInterfaceControl" -> {
                    protect(args[0] as Int)
                    null
                }
                "usePlatformAutoDetectInterfaceControl" -> true
                "useProcFS" -> false
                "underNetworkExtension" -> false
                "includeAllNetworks" -> false
                "writeLog" -> {
                    Log.i("sing-box", args?.getOrNull(0)?.toString() ?: "")
                    null
                }
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    String::class.java -> ""
                    else -> null
                }
            }
        }

        val config = buildConfig(intent)
        Log.i("VinnyTunnel", config)

        val newService = libbox.methods.first { it.name == "newService" }
        boxService = newService.invoke(null, config, platform)
        boxService!!.javaClass.getMethod("start").invoke(boxService)
    }

    private fun openTun(): Int {
        val builder = Builder()
            .setSession("Vinny Tunnel")
            .setMtu(1500)
            .addAddress("172.19.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .addDisallowedApplication(packageName)

        tunFd = builder.establish() ?: error("VPN permission imekataliwa")
        return tunFd!!.fd
    }

    private fun buildConfig(intent: Intent): String {
        val type = intent.getStringExtra("type") ?: "SSH"
        val host = intent.getStringExtra("host") ?: ""
        val port = intent.getStringExtra("port")?.toIntOrNull() ?: 443
        val username = intent.getStringExtra("username") ?: ""
        val password = intent.getStringExtra("password") ?: ""
        val uuid = intent.getStringExtra("uuid") ?: ""
        val sni = intent.getStringExtra("sni") ?: ""

        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)

            when (type) {
                "SSH" -> {
                    put("type", "ssh")
                    put("user", username)
                    put("password", password)
                }
                "VLESS" -> {
                    put("type", "vless")
                    put("uuid", uuid)
                    put("tls", tlsJson(host, sni))
                }
                "VMESS" -> {
                    put("type", "vmess")
                    put("uuid", uuid)
                    put("security", "auto")
                    put("alter_id", 0)
                    put("tls", tlsJson(host, sni))
                }
            }
        }

        val config = JSONObject().apply {
            put("log", JSONObject().put("level", "info"))
            put("dns", JSONObject().apply {
                put("servers", JSONArray().put(
                    JSONObject()
                        .put("type", "udp")
                        .put("tag", "dns")
                        .put("server", "8.8.8.8")
                        .put("detour", "proxy")
                ))
                put("final", "dns")
            })
            put("inbounds", JSONArray().put(
                JSONObject()
                    .put("type", "tun")
                    .put("tag", "tun-in")
                    .put("address", JSONArray().put("172.19.0.1/30"))
                    .put("mtu", 1500)
                    .put("auto_route", true)
                    .put("strict_route", true)
                    .put("stack", "system")
            ))
            put("outbounds", JSONArray()
                .put(outbound)
                .put(JSONObject().put("type", "direct").put("tag", "direct"))
            )
            put("route", JSONObject().apply {
                put("final", "proxy")
                put("auto_detect_interface", true)
                put("default_domain_resolver", "dns")
            })
        }

        return config.toString()
    }

    private fun tlsJson(host: String, sni: String): JSONObject {
        return JSONObject()
            .put("enabled", true)
            .put("server_name", sni.ifBlank { host })
            .put("insecure", false)
    }

    private fun notification(name: String, type: String): Notification {
        val channelId = "vinny_tunnel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId, "Vinny Tunnel", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val disconnectIntent = PendingIntent.getService(
            this, 1,
            Intent(this, VinnyVpnService::class.java).setAction("DISCONNECT"),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Vinny Tunnel")
            .setContentText("Connected • $name • $type")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, "DISCONNECT", disconnectIntent)
            .build()
    }

    private fun stopVpn() {
        try {
            boxService?.javaClass?.getMethod("close")?.invoke(boxService)
        } catch (e: Exception) {}
        boxService = null

        try { tunFd?.close() } catch (e: Exception) {}
        tunFd = null

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }
}
