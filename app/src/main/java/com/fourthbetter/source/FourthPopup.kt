package com.fourthbetter.source

import android.content.Context

/**
 * Whether Fourth opens as a Samsung pop-up window, as last seen. Android doesn't let an app ask for
 * pop-up mode (ActivityOptions.setLaunchWindowingMode is blocked for apps — verified on the S21,
 * 2026-11-11), but once Fourth is in pop-up mode it opens that way every time, so a schedule check
 * can run in the pop-up instead of behind the full-screen cover.
 */
object FourthPopup {
    private fun prefs(c: Context) = c.getSharedPreferences("autosync", Context.MODE_PRIVATE)

    fun isPopup(c: Context): Boolean = prefs(c).getBoolean("fourthPopup", false)

    fun record(c: Context, popup: Boolean) {
        if (isPopup(c) != popup) prefs(c).edit().putBoolean("fourthPopup", popup).apply()
    }
}
