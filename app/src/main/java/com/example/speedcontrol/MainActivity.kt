package com.example.speedcontrol

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // === НЕ ГАСИТЬ ЭКРАН, ПОКА ПРИЛОЖЕНИЕ ОТКРЫТО ===
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        setContent {
            MaterialTheme { SpeedometerScreen(fusedLocationClient) }
        }
    }
}

@Composable
fun SpeedometerScreen(fusedLocationClient: FusedLocationProviderClient) {
    val context = LocalContext.current
    var currentSpeedKmh by remember { mutableDoubleStateOf(0.0) }
    var overSeconds by remember { mutableLongStateOf(0L) }
    var manualOffset by remember { mutableStateOf("0") }
    var lastSampleTime by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastAlarmTime by remember { mutableLongStateOf(0L) }

    val speedLimit = 90.0
    val pollIntervalMs = 20_000L           // опрос раз в 20 сек
    val sampleStep = 10L                    // «грязный» сэмпл = +10 сек
    val warningThreshold = 120L             // 2:00 — оранжевый
    val alarmThreshold = 150L               // 2:30 — первый сигнал
    val criticalThreshold = 180L            // 3:00 — штраф
    val alarmRepeatNormalMs = 5_000L
    val alarmRepeatCriticalMs = 2_000L

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            startLocationUpdates(context, fusedLocationClient) { speedMs ->
                currentSpeedKmh = speedMs * 3.6
            }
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

    // Основной цикл: раз в секунду проверяем, раз в 20 сек — сэмпл
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            val now = System.currentTimeMillis()
            val offset = manualOffset.toDoubleOrNull() ?: 0.0
            val adjustedSpeed = currentSpeedKmh + offset

            if (now - lastSampleTime >= pollIntervalMs) {
                lastSampleTime = now
                if (adjustedSpeed > speedLimit) {
                    overSeconds += sampleStep
                } else {
                    overSeconds = 0L
                }
            }

            if (overSeconds >= alarmThreshold) {
                val isCritical = overSeconds >= criticalThreshold
                val interval = if (isCritical) alarmRepeatCriticalMs else alarmRepeatNormalMs
                if (now - lastAlarmTime >= interval) {
                    playAlarm(context, isCritical)
                    lastAlarmTime = now
                }
            }
        }
    }

    val offsetValue = manualOffset.toDoubleOrNull() ?: 0.0
    val adjustedSpeed = currentSpeedKmh + offsetValue
    val isWarning = overSeconds >= warningThreshold
    val alarmActive = overSeconds >= alarmThreshold
    val critical = overSeconds >= criticalThreshold
    val secondsToFine = (criticalThreshold - overSeconds).coerceAtLeast(0L)

    val bgColor by animateColorAsState(
        targetValue = when {
            critical -> Color(0xFF3E0000)
            alarmActive -> Color(0xFFB71C1C)
            isWarning -> Color(0xFFE65100)
            else -> Color(0xFF1B5E20)
        },
        animationSpec = tween(500),
        label = "bgColor"
    )
    val timerColor by animateColorAsState(
        targetValue = when {
            critical -> Color(0xFFFF5252)
            alarmActive -> Color(0xFFEF9A9A)
            isWarning -> Color(0xFFFFCC80)
            else -> Color(0xFF81C784)
        },
        animationSpec = tween(500),
        label = "timerColor"
    )

    Box(
        modifier = Modifier.fillMaxSize().background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            // === СКОРОСТЬ ===
            Box(
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.3f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 32.dp, vertical = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "СКОРОСТЬ",
                        fontSize = 12.sp,
                        letterSpacing = 3.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "%.1f".format(adjustedSpeed),
                            fontSize = 80.sp,
                            lineHeight = 80.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        )
                        Text(
                            text = " км/ч",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                }
            }

            // === ТАЙМЕР ===
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "ИСПОЛЬЗОВАНО",
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
                Text(
                    text = "${formatTime(overSeconds)} / 03:00",
                    fontSize = 44.sp,
                    lineHeight = 48.sp,
                    fontWeight = FontWeight.Black,
                    color = timerColor,
                    fontFamily = FontFamily.Monospace
                )
                if (!critical) {
                    Text(
                        text = "до штрафа: ${formatTime(secondsToFine)}",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            // === БАННЕР ===
            when {
                critical -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "ВСЁ БРАТУХА ТЫ ОБОСРАЛСЯ ПЛАТИ БАБОС",
                            fontSize = 26.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                alarmActive -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "⚠ СБРОСЬ СКОРОСТЬ ДО 90!",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                isWarning -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "⚠ ВНИМАНИЕ! ПРИБЛИЖАЕТСЯ ШТРАФ",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "✓ Всё нормально",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }

            // === ПОЛЕ ПОПРАВКИ ===
            OutlinedTextField(
                value = manualOffset,
                onValueChange = { newValue ->
                    if (newValue.isEmpty() || newValue.matches(Regex("-?\\d*\\.?\\d*"))) {
                        manualOffset = newValue
                    }
                },
                label = { Text("Поправка GPS, например -3 или +2 (км/ч)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.6f),
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.8f),
                    cursorColor = Color.White,
                    focusedContainerColor = Color.White.copy(alpha = 0.08f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.08f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@SuppressLint("MissingPermission")
private fun startLocationUpdates(
    context: Context,
    client: FusedLocationProviderClient,
    onSpeedUpdate: (Float) -> Unit
) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        != PackageManager.PERMISSION_GRANTED) return

    val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
        .setMinUpdateIntervalMillis(500L)
        .build()

    val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { loc: Location ->
                if (loc.hasSpeed()) onSpeedUpdate(loc.speed)
            }
        }
    }
    client.requestLocationUpdates(request, callback, Looper.getMainLooper())
}

private fun playAlarm(context: Context, critical: Boolean) {
    val tone = if (critical) ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK
               else ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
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

private fun formatTime(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return "%02d:%02d:%02d".format(h, m, s)
}
