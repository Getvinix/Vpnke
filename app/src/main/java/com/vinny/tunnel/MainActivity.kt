package com.vinny.tunnel

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.widget.*

class MainActivity : Activity() {
    private var connected = false
    private lateinit var status: TextView
    private lateinit var btn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 80, 60, 60)
        }

        val title = TextView(this).apply {
            text = "VINNY TUNNEL"
            textSize = 28f
        }

        val server = Spinner(this)
        server.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Singapore", "Netherlands", "United States", "Germany")
        )

        status = TextView(this).apply { text = "Disconnected" }

        btn = Button(this).apply {
            text = "CONNECT"
            setOnClickListener { toggleVpn() }
        }

        layout.addView(title)
        layout.addView(server)
        layout.addView(status)
        layout.addView(btn)
        setContentView(layout)
    }

    private fun toggleVpn() {
        if (connected) {
            startService(Intent(this, MyVpnService::class.java).setAction("STOP"))
            connected = false
            status.text = "Disconnected"
            btn.text = "CONNECT"
        } else {
            val prepare = VpnService.prepare(this)
            if (prepare != null) {
                startActivityForResult(prepare, 1)
            } else {
                startVpn()
            }
        }
    }

    private fun startVpn() {
        startService(Intent(this, MyVpnService::class.java))
        connected = true
        status.text = "Connected"
        btn.text = "DISCONNECT"
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) startVpn()
    }
}
