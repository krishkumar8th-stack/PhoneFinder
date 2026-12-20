package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.krish.phonefinder.data.LocationEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreenV2(
    locations: List<LocationEntity>,
    isDark: Boolean,
    onClearHistory: () -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    var filter by remember { mutableStateOf("All") }
    var confirmClear by remember { mutableStateOf(false) }
    val visible = remember(locations, filter) {
        val now = System.currentTimeMillis()
        when (filter) {
            "Today" -> locations.filter { it.timestamp >= now - 24L * 60 * 60 * 1000 }
            "7 days" -> locations.filter { it.timestamp >= now - 7L * 24 * 60 * 60 * 1000 }
            else -> locations
        }
    }
    val bg = if (isDark) Color(0xFF080F20) else Color(0xFFF4F6FC)
    val card = if (isDark) Color(0xFF111D34) else Color.White
    val ink = if (isDark) Color(0xFFF7F9FF) else Color(0xFF17243A)
    val muted = if (isDark) Color(0xFFA3B1C8) else Color(0xFF69778D)
    val outline = if (isDark) Color(0xFF253653) else Color(0xFFE4EAF4)
    val formatter = remember { SimpleDateFormat("dd MMM yyyy • hh:mm:ss a", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(bg),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(46.dp),
                    shape = RoundedCornerShape(15.dp),
                    color = Color(0xFF3478F6).copy(alpha = 0.13f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("◷", color = Color(0xFF3478F6), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("History", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("Your saved location timeline", color = muted, fontSize = 12.sp)
                }
                Surface(shape = RoundedCornerShape(50), color = Color(0xFF3478F6).copy(alpha = 0.11f)) {
                    Text("TIMELINE", modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), color = Color(0xFF3478F6), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("All", "Today", "7 days").forEach { option ->
                    FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option) })
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${visible.size} records", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Newest saved location first", color = muted, fontSize = 11.sp)
                }
                if (locations.isNotEmpty()) {
                    TextButton(onClick = { confirmClear = true }) {
                        Text("Clear history", color = Color(0xFFE05262))
                    }
                }
            }
        }

        if (visible.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                        .background(card).border(1.dp, outline, RoundedCornerShape(22.dp))
                        .padding(25.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("◷", color = Color(0xFF3478F6), fontSize = 38.sp)
                    Spacer(Modifier.height(9.dp))
                    Text(
                        if (locations.isEmpty()) "No location records yet" else "No records in this period",
                        color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp
                    )
                    Text(
                        "GPS records will appear here when location is obtained and saved.",
                        color = muted, fontSize = 12.sp
                    )
                }
            }
        } else {
            itemsIndexed(visible, key = { _, item -> item.id }) { index, item ->
                Row(verticalAlignment = Alignment.Top) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(12.dp).clip(RoundedCornerShape(50)).background(Color(0xFF3478F6)))
                        if (index != visible.lastIndex) {
                            Box(Modifier.width(2.dp).height(108.dp).background(outline))
                        }
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(
                        Modifier.weight(1f).padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(18.dp)).background(card)
                            .border(1.dp, outline, RoundedCornerShape(18.dp)).padding(15.dp)
                    ) {
                        Text("GPS location saved", color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(formatter.format(Date(item.timestamp)), color = muted, fontSize = 10.sp)
                        Spacer(Modifier.height(10.dp))
                        Text("Latitude  ${item.latitude}", color = muted, fontSize = 11.sp)
                        Text("Longitude  ${item.longitude}", color = muted, fontSize = 11.sp)
                        TextButton(onClick = onOpenMap, contentPadding = PaddingValues(0.dp)) {
                            Text("Open map  ›", color = Color(0xFF3478F6), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear location history?") },
            text = { Text("This deletes the locally saved GPS records from this phone.") },
            confirmButton = {
                TextButton(onClick = { onClearHistory(); confirmClear = false }) {
                    Text("Clear", color = Color(0xFFE05262))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}
