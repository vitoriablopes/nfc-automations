package br.vitoria.nfcautomations

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.fragment.app.FragmentActivity

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Text("NFC Automations") }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}
