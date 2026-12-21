package com.forge.ai

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ClipDescription
import android.graphics.Typeface
import android.os.Build
import android.os.PersistableBundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

// Prefer the deepest cause's first Forge frame. A frame is evidence, not proof of fault.
private fun sourceFrame(report: String): String {
    val sections = report.split("\nCaused by ").asReversed()
    val frames = sections.flatMap { section ->
        section.lineSequence().map { it.trim() }
            .filter { it.startsWith("at ") && ':' in it && '(' in it }.toList()
    }
    val frame = frames.firstOrNull { it.startsWith("at com.forge.ai.") } ?: frames.firstOrNull()
    return frame?.substringAfterLast('(')?.substringBefore(')') ?: "Unavailable"
}

internal fun Activity.showStartupRecovery(report: String, retry: () -> Unit) {
    val padding = (16 * resources.displayMetrics.density).toInt()
    val details = "Forge AI startup failure\nSource frame: ${sourceFrame(report)}\n\n$report"
    val layout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        fitsSystemWindows = true
        setPadding(padding, padding, padding, padding)
    }
    layout.addView(TextView(this).apply {
        text = "Forge AI could not start"
        textSize = 21f
        setTypeface(null, Typeface.BOLD)
    })
    val stack = TextView(this).apply {
        text = details
        textSize = 13f
        typeface = Typeface.MONOSPACE
        setPadding(0, padding, 0, padding)
        setTextIsSelectable(true)
    }
    layout.addView(ScrollView(this).apply { addView(stack) }, LinearLayout.LayoutParams(-1, 0, 1f))
    layout.addView(Button(this).apply {
        text = "Copy Crash Report"
        setOnClickListener {
            val copied = runCatching {
                val clip = ClipData.newPlainText("Forge AI startup", details)
                if (Build.VERSION.SDK_INT >= 33) {
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
                getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
            }.isSuccess
            Toast.makeText(context, if (copied) "Crash report copied" else "Copy failed", Toast.LENGTH_SHORT).show()
        }
    })
    layout.addView(Button(this).apply {
        text = "Retry"
        setOnClickListener { retry() }
    })
    setContentView(layout)
}
