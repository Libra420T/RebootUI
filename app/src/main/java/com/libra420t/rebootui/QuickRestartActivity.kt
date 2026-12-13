package com.libra420t.rebootui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class QuickRestartActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShizukuManager.init(applicationContext)

        lifecycleScope.launch {
            val result = ShizukuManager.executeRestart(applicationContext)
            result.onFailure { err ->
                Toast.makeText(
                    applicationContext,
                    err.message ?: "Shizuku not ready — open RebootUI",
                    Toast.LENGTH_SHORT
                ).show()
            }
            finish()
        }
    }
}