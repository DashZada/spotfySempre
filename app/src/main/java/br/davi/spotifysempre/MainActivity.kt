package br.davi.spotifysempre

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val pad = (20 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        status = TextView(this).apply { textSize = 16f }

        val sw = Switch(this).apply {
            text = "Manter o Spotify sempre tocando"
            textSize = 16f
            isChecked = prefs.getBoolean("on", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("on", checked).apply()
            }
        }

        val b1 = Button(this).apply {
            text = "1) Dar acesso às notificações"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        val b2 = Button(this).apply {
            text = "2) Liberar bateria (não deixar o Android matar o app)"
            setOnClickListener {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        }

        val hint = TextView(this).apply {
            textSize = 14f
            text = "\nComo funciona:\n" +
                "• Tirou o fone (ou a bateria dele acabou): volume vai a 0 e o Spotify volta a tocar.\n" +
                "• Abriu TikTok, áudio do WhatsApp etc.: o Spotify pausa sozinho e o app dá play quando o outro áudio acabar.\n" +
                "• Se você pausar o Spotify manualmente, o app não mexe."
        }

        root.addView(status)
        root.addView(sw)
        root.addView(b1)
        root.addView(b2)
        root.addView(hint)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val battery = pm.isIgnoringBatteryOptimizations(packageName)
        status.text = "Acesso às notificações: " + (if (enabled) "OK ✅" else "FALTA ❌") +
            "\nBateria liberada: " + (if (battery) "OK ✅" else "FALTA ❌") + "\n"
    }
}
