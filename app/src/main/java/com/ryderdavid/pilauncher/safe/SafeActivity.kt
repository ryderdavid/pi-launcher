package com.ryderdavid.pilauncher.safe

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import java.io.File

/**
 * A plain list of apps for when the main screen keeps crashing. It uses only Android's own views,
 * reads no saved content and never talks to the service, so what broke the main screen can't break it.
 */
class SafeActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // This is the bottom of the stack: there is nothing to go back to.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {}
        val pad = (16 * resources.displayMetrics.density).toInt()
        val launcher = getSystemService(LauncherApps::class.java)
        val apps = launcher.profiles.flatMap { user -> runCatching { launcher.getActivityList(null, user) }.getOrDefault(emptyList()) }
            .filter { it.componentName.packageName != packageName }
            .sortedBy { it.label.toString().lowercase() }

        val list = ListView(this).apply {
            adapter = Labels(apps)
            setOnItemClickListener { _, _, at, _ ->
                apps.getOrNull(at)?.let { runCatching { launcher.startMainActivity(it.componentName, it.user, null, null) } }
            }
        }
        val again = Button(this).apply {
            text = "Try again"
            setOnClickListener {
                CrashGuard(File(noBackupFilesDir, GUARD_FOLDER)).reset()
                startActivity(Intent(Intent.ACTION_MAIN).setClassName(packageName, "com.ryderdavid.pilauncher.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
        }
        val settings = Button(this).apply {
            text = "Settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(pad, pad, pad, 0)
            addView(TextView(context).apply { text = "The home screen kept closing"; textSize = 24f; isAccessibilityHeading = true })
            addView(TextView(context).apply { text = "Your apps still work. Tap one to open it, or try the home screen again."; textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) })
            addView(LinearLayout(context).apply { addView(again); addView(settings) })
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        })
    }

    private inner class Labels(apps: List<LauncherActivityInfo>) : ArrayAdapter<LauncherActivityInfo>(this, android.R.layout.simple_list_item_1, apps) {
        override fun getView(at: Int, old: View?, parent: ViewGroup): View =
            (super.getView(at, old, parent) as TextView).apply { text = getItem(at)?.label }
    }

    companion object {
        const val GUARD_FOLDER = "guard"
    }
}
