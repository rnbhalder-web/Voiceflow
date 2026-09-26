package com.voiceflow.offline.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

object TextInsertionController {
    fun insert(context: Context, text: String) {
        val service = VoiceAccessibilityService.instance
        if (service?.insertTextIntoFocusedField(text) == true) return

        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("VoiceFlow transcript", text))
        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }
}