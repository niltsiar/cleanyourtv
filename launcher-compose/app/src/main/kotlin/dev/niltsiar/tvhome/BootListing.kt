package dev.niltsiar.tvhome

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Does nothing. Declared only so Hisense's Launch Management lists the launcher (see the manifest). */
public class BootListing : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ): Unit = Unit
}
