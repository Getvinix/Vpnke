package com.vinny.tunnel

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.widget.*

data class Server(
    val name: String,
    val type: String,
    val host: String,
    val port: String,
    val username: String,
    val password: String,
    val uuid: String,
    val sni: String
)

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var serverSpinner: Spinner
    private var servers = mutableListOf<Server>()
    private var connected = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
            setBackgroundColor(Color.parseColor("#0B1220"))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        root.addView(TextView(this).apply {
            text = "VINNY TUNNEL"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })

        statusText = TextView(this).apply {
            text = "Disconnected"
            textSize = 18f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        }
        root.addView(statusText)

        serverSpinner = Spinner(this)
        root.addView(serverSpinner, LinearLayout.LayoutParams(-1, -2))

        root.addView(Button(this).apply {
            text = "ADD SERVER"
            setOnClickListener { showAddServer() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 24 })

        root.addView(Button(this).apply {
            text = "CONNECT"
            textSize = 20f
            setOnClickListener {
                if (connected) disconnect() else connect()
            }
        }, LinearLayout.LayoutParams(-1, 160).apply { topMargin = 48 })

        loadServers()
        setContentView(root)
    }

    private fun showAddServer() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 20)
        }

        val type = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("SSH", "VLESS", "VMESS")
            )
        }
        val name = EditText(this).apply { hint = "Server name, mfano Singapore 1" }
        val host = EditText(this).apply { hint = "Host, mfano sg1.example.com" }
        val port = EditText(this).apply { hint = "Port, mfano 443"; setText("443") }
        val username = EditText(this).apply { hint = "SSH username" }
        val password = EditText(this).apply { hint = "SSH password" }
        val uuid = EditText(this).apply { hint = "V2Ray UUID" }
        val sni = EditText(this).apply { hint = "SNI / Bug host (kama iko)" }

        listOf(type, name, host, port, username, password, uuid, sni)
            .forEach { layout.addView(it) }

        AlertDialog.Builder(this)
            .setTitle("Add Server")
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("SAVE") { _, _ ->
                servers.add(
                    Server(
                        name.text.toString().ifBlank { host.text.toString() },
                        type.selectedItem.toString(),
                        host.text.toString().trim(),
                        port.text.toString().trim(),
                        username.text.toString().trim(),
                        password.text.toString(),
                        uuid.text.toString().trim(),
                        sni.text.toString().trim()
                    )
                )
                saveServers()
                refreshSpinner()
                Toast.makeText(this, "Server saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun connect() {
        if (servers.isEmpty()) {
            Toast.makeText(this, "Add server kwanza", Toast.LENGTH_LONG).show()
            showAddServer()
            return
        }

        val permission = VpnService.prepare(this)
        if (permission != null) {
            startActivityForResult(permission, 100)
            return
        }
        startVpn()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && resultCode == RESULT_OK) startVpn()
    }

    private fun startVpn() {
        val server = servers[serverSpinner.selectedItemPosition]

        val intent = Intent(this, VinnyVpnService::class.java).apply {
            putExtra("name", server.name)
            putExtra("type", server.type)
            putExtra("host", server.host)
            putExtra("port", server.port)
            putExtra("username", server.username)
            putExtra("password", server.password)
            putExtra("uuid", server.uuid)
            putExtra("sni", server.sni)
        }
        startService(intent)

        connected = true
        statusText.text = "Connected • ${server.name} • ${server.type}"
        statusText.setTextColor(Color.parseColor("#22C55E"))
    }

    private fun disconnect() {
        startService(Intent(this, VinnyVpnService::class.java).setAction("DISCONNECT"))
        connected = false
        statusText.text = "Disconnected"
        statusText.setTextColor(Color.parseColor("#94A3B8"))
    }

    private fun refreshSpinner() {
        serverSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            servers.map { "${it.name} • ${it.type} • ${it.host}:${it.port}" }
        )
    }

    private fun saveServers() {
        val data = servers.joinToString("\n") {
            listOf(it.name, it.type, it.host, it.port, it.username, it.password, it.uuid, it.sni)
                .joinToString("|")
        }
        getSharedPreferences("servers", MODE_PRIVATE).edit().putString("list", data).apply()
    }

    private fun loadServers() {
        val data = getSharedPreferences("servers", MODE_PRIVATE).getString("list", "") ?: ""
        if (data.isNotBlank()) {
            servers = data.lines().map {
                val p = it.split("|")
                Server(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p.getOrElse(7) { "" })
            }.toMutableList()
        }
        refreshSpinner()
    }
}
