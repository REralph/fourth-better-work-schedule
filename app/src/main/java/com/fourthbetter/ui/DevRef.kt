package com.fourthbetter.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawWithContent

/*
 * Developer Mode reference codes
 * ==============================
 * Settings → Developer → Developer Mode. When on, each *major* part of the app shows one tiny red
 * code, so it can be named in a change request ("make CAL-001 smaller"). Codes identify whole
 * sections, pages, important buttons and functions — never individual dates, times, calculations
 * or lines of text: everything inside a section belongs to that section's code.
 *
 * Scheme: PREFIX-NNN, numbered from 001 within each prefix.
 *   PAGE-001 main page · PAGE-002 Settings · PAGE-003 Schedule history · PAGE-004 Automatic check (hold ⟳) · PAGE-005 Connect work schedule (first start)
 *   PAGE-006 Auto alarm (⏰)
 *   SRC-001  Settings → Work schedule (which work app, connection)
 *   HDR-001  main header (title, sync status, warning strip)
 *   CAL-001  calendar
 *   SCH-001  scrolling schedule (shift squares, After Work squares)
 *   BTN-001  ⟳ sync · BTN-002 history · BTN-003 settings · BTN-004 back · BTN-005 (retired) · BTN-006 Check now · BTN-007 ⏰ auto alarm (tap = on/off, hold = PAGE-006)
 *   SET-001  Schedule settings · SET-002 Sleep settings · SET-003 calculation (developer tools)
 *   SYNC-001 automatic check settings · SYNC-002 sync status · SYNC-003 "Checking your schedule" cover (stars, step, spinner, time bar)
 *   FOURTH-001 "Fourth access is off" card · FOURTH-002 Fourth screen-reading status
 *   NOTIF-001 Fourth notification access · ALARM-001 Work alarm · ALARM-002 ringing screen · ALARM-003 Settings → Work alarm
 *   ALARM-004 auto alarm switch · ALARM-005 shift kinds (morning / midday / afternoon) · ALARM-006 the dial · ALARM-007 coming up
 *   ALARM-008 alarm sound (alarm sounds / my music / play) · ALARM-009 check it works (fixes + test ring)
 *   MAN-001 manual shift · DIAG-001 diagnostics · DEV-001 Developer section · DEV-002 code legend
 *   NTF-001 shift-change notification · NTF-002 Work-alarm notification · NTF-003 refresh prompt · NTF-004 no shift changes · NTF-005 alarm set
 *     (Android notifications can't carry an overlay, so NTF codes show as the notification's subtext)
 *
 * New screen or section: take the next PAGE-/section number and add `.devRef("CODE")` to its root.
 */

/** True while Developer Mode is on; provided once at the root of the UI. */
val LocalDevMode = compositionLocalOf { false }

private val DevRed = Color(0xFFFF3B3B)
private val DevLabelBg = Color(0xD9000000)

/**
 * Paints a tiny red reference code over this element when Developer Mode is on. It is drawn after
 * the element's own content, inside its bounds, so it never takes part in layout: size, position,
 * alignment, wrapping and scrolling are exactly the same whether Developer Mode is on or off.
 * Put it first in a modifier chain so the element's own clip doesn't cut the label.
 */
fun Modifier.devRef(code: String, align: Alignment = Alignment.TopEnd): Modifier = composed {
    if (!LocalDevMode.current) return@composed Modifier
    val measurer = rememberTextMeasurer()
    val style = remember {
        TextStyle(color = DevRed, fontSize = 7.sp, lineHeight = 8.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
    val layout = remember(code) { measurer.measure(code, style, softWrap = false, maxLines = 1) }
    Modifier.drawWithContent {
        drawContent()
        val padX = 2.dp.toPx()
        val padY = 0.5.dp.toPx()
        val inset = 1.dp.toPx()
        val w = layout.size.width + padX * 2
        val h = layout.size.height + padY * 2
        val pos = align.align(
            IntSize(w.toInt(), h.toInt()),
            IntSize((size.width - inset * 2).toInt().coerceAtLeast(0), (size.height - inset * 2).toInt().coerceAtLeast(0)),
            layoutDirection,
        )
        translate(pos.x + inset, pos.y + inset) {
            val r = CornerRadius(2.dp.toPx())
            drawRoundRect(Color.Black.copy(alpha = 0.35f), topLeft = Offset(0.6f, 1.2f), size = Size(w, h), cornerRadius = r) // shadow
            drawRoundRect(DevLabelBg, size = Size(w, h), cornerRadius = r)
            drawText(layout, topLeft = Offset(padX, padY))
        }
    }
}
