package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val PhoneFinderNavy = Color(0xFF080821)
private val PhoneFinderCyan = Color(0xFF18C8F4)
private val PhoneFinderViolet = Color(0xFF7545F5)

/**
 * Branded entry point. The short splash is presentation-only and does not
 * delay BLE initialization or request any permissions.
 */
@Composable
fun PhoneFinderEntry(content: @Composable () -> Unit) {
    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        delay(1100)
        showSplash = false
    }

    if (showSplash) {
        PhoneFinderSplashScreen()
    } else {
        content()
    }
}

@Composable
fun PhoneFinderSplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PhoneFinderNavy),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            PhoneFinderLogoMark(modifier = Modifier.size(112.dp))

            Spacer(Modifier.height(22.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Phone",
                    color = Color.White,
                    fontSize = 31.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Finder",
                    color = PhoneFinderCyan,
                    fontSize = 31.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(9.dp))

            Text(
                text = "FIND  ·  CONNECT  ·  TRACK",
                color = Color(0xFFB8B9D8),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 2.1.sp
            )

            Spacer(Modifier.height(34.dp))

            Box(
                modifier = Modifier
                    .size(width = 42.dp, height = 3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(PhoneFinderCyan, PhoneFinderViolet)
                        )
                    )
            )
        }
    }
}

/**
 * Compose-drawn brand mark, so it remains crisp at splash and compact header
 * sizes without adding a raster asset or another image-loading dependency.
 */
@Composable
fun PhoneFinderLogoMark(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(27))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF08B9E8),
                        Color(0xFF3478F6),
                        Color(0xFF7041F3)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            val w = size.width
            val h = size.height
            val cx = w / 2f

            // White location pin.
            val pin = Path().apply {
                moveTo(cx, h * 0.91f)
                cubicTo(w * 0.39f, h * 0.72f, w * 0.13f, h * 0.49f, w * 0.13f, h * 0.34f)
                cubicTo(w * 0.13f, h * 0.12f, w * 0.29f, h * 0.04f, cx, h * 0.04f)
                cubicTo(w * 0.71f, h * 0.04f, w * 0.87f, h * 0.12f, w * 0.87f, h * 0.34f)
                cubicTo(w * 0.87f, h * 0.49f, w * 0.61f, h * 0.72f, cx, h * 0.91f)
                close()
            }
            drawPath(pin, Color.White)

            // Phone body and screen.
            drawRoundRect(
                color = PhoneFinderNavy,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.405f, h * 0.23f),
                size = androidx.compose.ui.geometry.Size(w * 0.19f, h * 0.39f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.035f)
            )
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(PhoneFinderCyan, Color(0xFF5B58F6))
                ),
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.425f, h * 0.265f),
                size = androidx.compose.ui.geometry.Size(w * 0.15f, h * 0.31f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.018f)
            )
            drawCircle(
                color = Color.White,
                radius = w * 0.035f,
                center = androidx.compose.ui.geometry.Offset(cx, h * 0.42f)
            )
            drawCircle(
                color = Color(0xFFFF557D),
                radius = w * 0.018f,
                center = androidx.compose.ui.geometry.Offset(cx, h * 0.42f)
            )

            // Signal rings around the phone marker.
            drawArc(
                color = Color.White.copy(alpha = 0.82f),
                startAngle = 112f,
                sweepAngle = 136f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.015f, h * 0.27f),
                size = androidx.compose.ui.geometry.Size(w * 0.23f, h * 0.31f),
                style = Stroke(width = w * 0.035f)
            )
            drawArc(
                color = Color.White.copy(alpha = 0.82f),
                startAngle = -68f,
                sweepAngle = 136f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.755f, h * 0.27f),
                size = androidx.compose.ui.geometry.Size(w * 0.23f, h * 0.31f),
                style = Stroke(width = w * 0.035f)
            )
        }
    }
}
