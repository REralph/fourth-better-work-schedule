package com.fourthbetter.source

import com.fourthbetter.FourthBetterApp

/**
 * The apps a work rota can live in. Only [FOURTH] can be read so far — the others are listed so a new user can see what is planned, but they can't be
 * picked (reading each app's own screens would be a separate job for each one). Whatever is picked is the app the work alarm follows.
 */
enum class WorkApp(val label: String, val about: String, val supported: Boolean, val packageName: String?) {
    FOURTH("Fourth", "Reads My Schedule from the Fourth app by itself.", true, FourthBetterApp.FOURTH_PACKAGE),
    DEPUTY("Deputy", "Coming later.", false, null),
    ROTACLOUD("RotaCloud", "Coming later.", false, null),
    PLANDAY("Planday", "Coming later.", false, null),
    OTHER("Another app", "Coming later.", false, null),
    ;

    companion object {
        /**
         * The app saved under [name]; null for nothing, a name that isn't one of these, or an app that can't be read (so something that can't work is never
         * what the alarm trusts).
         */
        fun fromName(name: String?): WorkApp? = entries.firstOrNull { it.name == name }?.takeIf { it.supported }
    }
}

/**
 * The work app to start with: the one saved if it is one that can be read; otherwise Fourth for someone who already uses Fourth Better (they set it up before
 * there was a choice — their alarm and schedule carry on exactly as they were); otherwise nothing, which is a new user, who is asked.
 */
fun initialWorkApp(stored: String?, existingUser: Boolean): WorkApp? = WorkApp.fromName(stored) ?: if (existingUser) WorkApp.FOURTH else null

/** How far the connection to the chosen work app has got, in the order a new user goes through it. */
enum class WorkLink { NO_APP, APP_MISSING, NEEDS_ACCESS, NOT_READ_YET, CONNECTED }

/** The state of the connection with what to tell the user about it. */
data class WorkConnection(val link: WorkLink, val headline: String, val detail: String)

/**
 * Where the connection to [app] stands: no app chosen; the app isn't on this phone; Android's screen-reading access (which Fourth Better is only ever
 * allowed to use on that one app) is off; everything is on but no schedule has been read yet; or the schedule has been read ([daysRead] days of it).
 */
fun workConnection(app: WorkApp?, appInstalled: Boolean, accessOn: Boolean, daysRead: Int): WorkConnection {
    if (app == null) return WorkConnection(WorkLink.NO_APP, "No work app chosen", "Choose the app your rota is in.")
    return when {
        !appInstalled -> WorkConnection(WorkLink.APP_MISSING, "${app.label} isn't on this phone", "Install ${app.label} and sign in, then come back here.")
        !accessOn -> WorkConnection(
            WorkLink.NEEDS_ACCESS, "Turn on screen reading",
            "Android needs you to switch Fourth Better on under Accessibility. It only ever looks at the ${app.label} app.",
        )
        daysRead <= 0 -> WorkConnection(
            WorkLink.NOT_READ_YET, "Connected — your schedule isn't read yet",
            "Press Read my schedule now (${app.label} opens for a few seconds), or leave it for the automatic check.",
        )
        else -> WorkConnection(
            WorkLink.CONNECTED, "Connected",
            "$daysRead ${if (daysRead == 1) "day" else "days"} of your ${app.label} schedule ${if (daysRead == 1) "is" else "are"} read. The work alarm follows it.",
        )
    }
}
