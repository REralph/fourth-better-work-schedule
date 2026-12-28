package com.fourthbetter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Palette {
    val bg = Color(0xFF101418)
    val card = Color(0xFF1B2229)
    val cardHi = Color(0xFF232C35)
    val text = Color(0xFFE8EDF2)
    val dim = Color(0xFF93A1AE)
    val work = Color(0xFF4FC3F7)
    val off = Color(0xFF90A4AE)
    val ok = Color(0xFF66BB6A)
    val warn = Color(0xFFFFB300)
    /** Times moved because you stayed up past the planned bedtime. */
    val late = Color(0xFFFF9800)
    val bad = Color(0xFFEF5350)
    val change = Color(0xFFBA68C8)
}

@Composable
fun Card(modifier: Modifier = Modifier, accent: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.card),
    ) {
        if (accent != null) Spacer(Modifier.width(5.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(14.dp).fillMaxWidth(), content = content)
    }
}

@Composable
fun Chip(text: String, color: Color) {
    Text(
        text,
        color = Color.Black,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text.uppercase(), color = Palette.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
}

@Composable
fun KV(label: String, value: String, valueColor: Color = Palette.text, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Palette.dim, fontSize = 14.sp)
        Text(value, color = valueColor, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
fun StatusRow(title: String, sub: String?, color: Color, trailing: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (sub != null) Text(sub, color = Palette.dim, fontSize = 13.sp)
        }
        if (trailing != null) Chip(trailing, color)
    }
}
