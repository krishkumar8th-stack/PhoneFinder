package com.krish.phonefinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

@Composable
fun PhoneFinderEntry(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var showSplash by remember { mutableStateOf(true) }
    var onboardingDone by remember {
        mutableStateOf(context.getSharedPreferences("phone_finder_prefs", 0).getBoolean("onboarding_done", false))
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1050)
        showSplash = false
    }
    when {
        showSplash -> PhoneFinderSplashScreen()
        !onboardingDone -> PhoneFinderOnboardingScreen {
            context.getSharedPreferences("phone_finder_prefs", 0).edit().putBoolean("onboarding_done", true).apply()
            onboardingDone = true
        }
        else -> content()
    }
}

@Composable
fun PhoneFinderSplashScreen() {
    Box(Modifier.fillMaxSize().background(Color(0xFF080821)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            PhoneFinderLogoMark(Modifier.size(112.dp))
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Phone", color = Color.White, fontSize = 31.sp, fontWeight = FontWeight.Bold)
                Text("Finder", color = Color(0xFF18C8F4), fontSize = 31.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(9.dp))
            Text("FIND  ·  CONNECT  ·  TRACK", color = Color(0xFFB8B9D8), fontSize = 11.sp, letterSpacing = 2.1.sp)
            Spacer(Modifier.height(34.dp))
            Box(Modifier.size(width = 42.dp, height = 3.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(Color(0xFF18C8F4), Color(0xFF7545F5)))))
        }
    }
}

@Composable
fun PhoneFinderOnboardingScreen(onComplete: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val pages = listOf(
        Triple("Find nearby phones", "Discover compatible Phone Finder devices nearby using Bluetooth Low Energy.", "ᛒ"),
        Triple("Connect your devices", "Connect two phones securely over BLE to exchange supported device data.", "⌁"),
        Triple("Share location when you choose", "GPS location sharing is optional and separate from Bluetooth discovery.", "⌖")
    )
    val item = pages[page]
    Box(Modifier.fillMaxSize().background(Color(0xFF080F20)).padding(24.dp)) {
        TextButton(onClick = onComplete, modifier = Modifier.align(Alignment.TopEnd)) {
            Text("Skip", color = Color(0xFFA3B1C8))
        }
        Column(Modifier.fillMaxWidth().align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            PhoneFinderLogoMark(Modifier.size(88.dp))
            Spacer(Modifier.height(32.dp))
            Box(Modifier.size(76.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF3478F6).copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                Text(item.third, color = Color(0xFF43B8FF), fontSize = 38.sp)
            }
            Spacer(Modifier.height(25.dp))
            Text(item.first, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(item.second, color = Color(0xFFA3B1C8), fontSize = 14.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                repeat(3) { index ->
                    Box(Modifier.size(if (page == index) 22.dp else 7.dp, 7.dp).clip(CircleShape).background(if (page == index) Color(0xFF18C8F4) else Color(0xFF43516B)))
                }
            }
        }
        Button(
            onClick = { if (page < 2) page++ else onComplete() },
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).height(52.dp),
            shape = RoundedCornerShape(15.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3478F6))
        ) {
            Text(if (page == 2) "Get Started" else "Continue", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun PhoneFinderLogoMark(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(Color(0xFF08B9E8), Color(0xFF3478F6), Color(0xFF7041F3)))), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val w=size.width; val h=size.height; val cx=w/2f
            val pin=androidx.compose.ui.graphics.Path().apply {
                moveTo(cx,h*.91f); cubicTo(w*.39f,h*.72f,w*.13f,h*.49f,w*.13f,h*.34f)
                cubicTo(w*.13f,h*.12f,w*.29f,h*.04f,cx,h*.04f)
                cubicTo(w*.71f,h*.04f,w*.87f,h*.12f,w*.87f,h*.34f)
                cubicTo(w*.87f,h*.49f,w*.61f,h*.72f,cx,h*.91f); close()
            }
            drawPath(pin, Color.White)
            drawRoundRect(Color(0xFF080821), topLeft=androidx.compose.ui.geometry.Offset(w*.405f,h*.23f), size=androidx.compose.ui.geometry.Size(w*.19f,h*.39f), cornerRadius=androidx.compose.ui.geometry.CornerRadius(w*.035f))
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF18C8F4),Color(0xFF5B58F6))), topLeft=androidx.compose.ui.geometry.Offset(w*.425f,h*.265f), size=androidx.compose.ui.geometry.Size(w*.15f,h*.31f), cornerRadius=androidx.compose.ui.geometry.CornerRadius(w*.018f))
            drawCircle(Color.White,w*.035f,androidx.compose.ui.geometry.Offset(cx,h*.42f))
            drawCircle(Color(0xFFFF557D),w*.018f,androidx.compose.ui.geometry.Offset(cx,h*.42f))
            drawArc(Color.White.copy(alpha=.82f),112f,136f,false,androidx.compose.ui.geometry.Offset(w*.015f,h*.27f),androidx.compose.ui.geometry.Size(w*.23f,h*.31f),style=androidx.compose.ui.graphics.drawscope.Stroke(w*.035f))
            drawArc(Color.White.copy(alpha=.82f),-68f,136f,false,androidx.compose.ui.geometry.Offset(w*.755f,h*.27f),androidx.compose.ui.geometry.Size(w*.23f,h*.31f),style=androidx.compose.ui.graphics.drawscope.Stroke(w*.035f))
        }
    }
}
