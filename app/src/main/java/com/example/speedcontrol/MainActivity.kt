package com.example.speedcontrol

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Экран не гаснет, пока приложение открыто
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme {
                SpeedometerScreen()
            }
        }
    }
}

@Composable
fun SpeedometerScreen() {
    val context = LocalContext.current
    
    // Используем rememberSaveable, чтобы данные не сбрасывались при повороте экрана
    var currentSpeedKmh by remember { mutableDoubleStateOf(0.0) }
    var overSeconds by rememberSaveable { mutableLongStateOf(0L) }
    var graceSeconds by rememberSaveable { mutableLongStateOf(0L) } 
    var manualOffsetString by rememberSaveable { mutableStateOf("0") }
    var lastAlarmTime by rememberSaveable { mutableLongStateOf(0L) }
    
    var showSettingsDialog by remember { mutableStateOf(false) }
    var gpsStatus by remember { mutableStateOf("Поиск спутников...") }

    val speedLimit = 94.0 
    val gracePeriod = 20L 
    val maxTimeSeconds = 180L
    val warningThreshold = 120L
    val alarmThreshold = 150L

    val manualOffset = manualOffsetString.toDoubleOrNull() ?: 0.0
    val adjustedSpeed = currentSpeedKmh + manualOffset

    // Определяем ориентацию для адаптации интерфейса
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Запуск GPS (только спутники)
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions: Map<String, Boolean> ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            startNativeLocationUpdates(context, 
                onSpeedUpdate = { speedMs ->
                    // Сглаживание, чтобы цифры не прыгали
                    val newSpeedKmh = speedMs * 3.6
                    val smoothedSpeed = (currentSpeedKmh * 0.7) + (newSpeedKmh * 0.3)
                    currentSpeedKmh = if (smoothedSpeed < 1.0) 0.0 else smoothedSpeed
                    gpsStatus = "GPS активен"
                },
                onStatusChange = { status -> gpsStatus = status }
            )
        } else {
            gpsStatus = "Нет разрешения на GPS"
        }
    }
    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    // === ЛОГИКА ТАЙМЕРА (ПЛАВНЫЙ ОТСЧЕТ + ЗОНА ПРОЩЕНИЯ) ===
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            val now = System.currentTimeMillis()
            
            if (adjustedSpeed > speedLimit) {
                // Если превышаем — таймер идет, сбрасываем "прощение"
                overSeconds += 1L
                graceSeconds = 0L
            } else {
                // Если скорость упала, но мы уже превышали
                if (overSeconds > 0L) {
                    graceSeconds += 1L
                    
                    if (graceSeconds >= gracePeriod) {
                        // 20 секунд прошло, скорость не поднялась — полный сброс
                        overSeconds = 0L
                        graceSeconds = 0L
                    } else {
                        // Внутри 20 секунд — таймер ПРОДОЛЖАЕТ ТИКАТЬ
                        overSeconds += 1L
                    }
                }
            }

            // Сигналы тревоги
            if (overSeconds >= alarmThreshold) {
                val isCritical = overSeconds >= maxTimeSeconds
                val interval = if (isCritical) 2_000L else 5_000L
                if (now - lastAlarmTime >= interval) {
                    playAlarm(context, isCritical)
                    lastAlarmTime = now
                }
            }
        }
    }

    // Цвета подсветки в стиле Apple (полупрозрачные)
    val bgColor by animateColorAsState(
        targetValue = when {
            overSeconds >= maxTimeSeconds -> Color(0x4DFF3B30)
            overSeconds >= alarmThreshold -> Color(0x33FF3B30)
            overSeconds >= warningThreshold -> Color(0x33FF9500)
            else -> Color(0x3334C759)
        },
        animationSpec = tween(500),
        label = "bgColor"
    )

    val accentColor by animateColorAsState(
        targetValue = when {
            overSeconds >= maxTimeSeconds -> Color(0xFFFF3B30)
            overSeconds >= alarmThreshold -> Color(0xFFFF3B30)
            overSeconds >= warningThreshold -> Color(0xFFFF9500)
            else -> Color.White
        },
        animationSpec = tween(500),
        label = "accentColor"
    )

    // Диалоговое окно настроек
    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            containerColor = Color(0xFF1C1C1E),
            titleContentColor = Color.White,
            textContentColor = Color.LightGray,
            shape = RoundedCornerShape(16.dp),
            title = { Text("Настройки", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text("Поправка GPS (км/ч)")
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = manualOffsetString,
                        onValueChange = { newValue ->
                            if (newValue.isEmpty() || newValue.matches(Regex("-?\\d*\\.?\\d*"))) {
                                manualOffsetString = newValue
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF0A84FF),
                            unfocusedBorderColor = Color.Gray,
                            cursorColor = Color(0xFF0A84FF)
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsDialog = false }) {
                    Text("Готово", color = Color(0xFF0A84FF), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // --- ВЕРСТКА ЭКРАНА ---
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .background(bgColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (isLandscape) 12.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ВЕРХНЯЯ ПАНЕЛЬ
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Скорость",
                    color = Color.White,
                    fontSize = if (isLandscape) 24.sp else 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                TextButton(onClick = { showSettingsDialog = true }) {
                    Text("Настройки", color = Color(0xFF0A84FF), fontSize = if (isLandscape) 15.sp else 17.sp)
                }
            }

            Spacer(modifier = Modifier.weight(0.3f))

            // БЛОК СКОРОСТИ
            Text(
                text = "%.1f".format(adjustedSpeed),
                color = accentColor,
                fontSize = if (isLandscape) 80.sp else 120.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-2).sp
            )
            Text(
                text = "км/ч",
                color = Color.Gray,
                fontSize = if (isLandscape) 16.sp else 20.sp,
                fontWeight = FontWeight.Medium
            )
            
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "GPS: %.1f  |  Поправка: %s%.1f".format(currentSpeedKmh, if (manualOffset >= 0) "+" else "", manualOffset),
                color = Color.Gray,
                fontSize = if (isLandscape) 12.sp else 14.sp
            )

            Spacer(modifier = Modifier.weight(0.3f))

            // БЛОК ТАЙМЕРА
            val minutes = overSeconds / 60
            val seconds = overSeconds % 60
            Text(
                text = "%02d:%02d".format(minutes, seconds),
                color = accentColor,
                fontSize = if (isLandscape) 54.sp else 72.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-1).sp
            )
            
            // ИНДИКАТОР ПРОЩЕНИЯ ИЛИ ОСТАВШЕГОСЯ ВРЕМЕНИ
            if (graceSeconds > 0L && overSeconds > 0L) {
                Text(
                    text = "Сброс таймера через: ${gracePeriod - graceSeconds}с",
                    color = Color(0xFFFF9500),
                    fontSize = if (isLandscape) 14.sp else 16.sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                val remainingTime = maxTimeSeconds - overSeconds
                val remMin = (remainingTime / 60).coerceAtLeast(0)
                val remSec = (remainingTime % 60).coerceAtLeast(0)
                Text(
                    text = "Осталось: %02d:%02d".format(remMin, remSec),
                    color = Color.Gray,
                    fontSize = if (isLandscape) 13.sp else 15.sp
                )
            }

            Spacer(modifier = Modifier.height(if (isLandscape) 12.dp else 24.dp))

            // ПОЛОСА ПРОГРЕССА
            LinearProgressIndicator(
                progress = { (overSeconds.toFloat() / maxTimeSeconds.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isLandscape) 6.dp else 8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = accentColor,
                trackColor = Color(0xFF1C1C1E),
                strokeCap = StrokeCap.Round
            )
            
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = gpsStatus, color = Color.DarkGray, fontSize = 12.sp)

            Spacer(modifier = Modifier.weight(0.3f))

            // ПОДВАЛ
            Text(
                text = "XTremeJkeee · 2026",
                color = Color(0xFF3A3A3C),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

// === НАТИВНЫЙ GPS (ТОЛЬКО СПУТНИКИ) ===
@SuppressLint("MissingPermission")
private fun startNativeLocationUpdates(
    context: Context,
    onSpeedUpdate: (Float) -> Unit,
    onStatusChange: (String) -> Unit
) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return

    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    
    if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
        onStatusChange("Включите GPS в настройках")
        return
    }

    val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            // Берем данные только если точность лучше 15 метров
            if (location.hasSpeed() && location.accuracy <= 15f) {
                onSpeedUpdate(location.speed)
            } else if (!location.hasSpeed()) {
                onStatusChange("Плохой сигнал GPS")
            }
        }
        override fun onProviderEnabled(provider: String) {
            onStatusChange("GPS активен")
        }
        override fun onProviderDisabled(provider: String) {
            onStatusChange("GPS выключен")
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    try {
        locationManager.requestLocationUpdates(
            LocationManager.GPS_PROVIDER,
            1000L,
            0f,
            locationListener,
            Looper.getMainLooper()
        )
    } catch (e: Exception) {
        onStatusChange("Ошибка GPS: ${e.message}")
    }
}

// === ЗВУК И ВИБРАЦИЯ ===
private fun playAlarm(context: Context, critical: Boolean) {
    val tone = if (critical) ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK else ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
    val duration = if (critical) 1200 else 800
    val volume = if (critical) 100 else 80

    val toneGen = ToneGenerator(AudioManager.STREAM_ALARM, volume)
    toneGen.startTone(tone, duration)
    Handler(Looper.getMainLooper()).postDelayed({ toneGen.release() }, (duration + 200).toLong())

    if (critical) {
        try {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(500)
            }
        } catch (_: Exception) {}
    }
}
