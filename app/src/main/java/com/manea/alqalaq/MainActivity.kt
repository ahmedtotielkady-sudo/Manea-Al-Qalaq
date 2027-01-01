package com.manea.alqalaq

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF172338)
private val Cyan = Color(0xFF35C6D8)
private val Danger = Color(0xFFE34855)

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val locationGranted =
            result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locationGranted) startLocationService()
        else saveEmergency("لم يتم تفعيل الحماية: لم تُمنح صلاحية الموقع")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ManeaApp(
                onEnableProtection = { requestAndStartLocation() },
                onSos = { saveEmergency("تم تفعيل استغاثة SOS يدوياً") },
                onPhrase = { saveEmergency("تم تسجيل اختبار عبارة الاستغاثة") }
            )
        }
    }

    private fun requestAndStartLocation() {
        val needed = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
        else startLocationService()
    }

    private fun startLocationService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, LocationTrackingService::class.java).setAction(LocationTrackingService.ACTION_START)
        )
        saveEmergency("بدأت خدمة تسجيل الموقع محلياً")
    }

    private fun saveEmergency(message: String) {
        getSharedPreferences("manea_local", MODE_PRIVATE).edit()
            .putString("last_event", message)
            .putLong("last_event_time", System.currentTimeMillis())
            .apply()
    }
}

@Composable
private fun ManeaApp(onEnableProtection: () -> Unit, onSos: () -> Unit, onPhrase: () -> Unit) {
    var phrase by remember { mutableStateOf("الحقوني حد ينجدني") }
    var contacts by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("الحماية غير مفعّلة") }
    MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, background = Navy, surface = Panel)) {
        Column(
            Modifier.fillMaxSize().background(Navy).verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(18.dp))
            Icon(Icons.Default.Shield, null, tint = Cyan, modifier = Modifier.size(54.dp))
            Text("مانع القلق", color = Color.White, fontSize = 30.sp)
            Text("حمايتك تبدأ بخطوة", color = Cyan, fontSize = 14.sp)
            Spacer(Modifier.height(22.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text("حالة الحماية", color = Color.White, fontSize = 19.sp)
                    Text(status, color = Cyan, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        "التتبع المحلي يعمل بعد منح صلاحية الموقع وبدء الخدمة. لا تُرسل بيانات لأي شخص في هذه النسخة.",
                        color = Color.LightGray, modifier = Modifier.padding(top = 10.dp)
                    )
                    Button(
                        onClick = { if (consent) { onEnableProtection(); status = "جارٍ طلب صلاحية الموقع" } },
                        enabled = consent, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    ) {
                        Icon(Icons.Default.LocationOn, null); Spacer(Modifier.width(8.dp)); Text("تفعيل الحماية المحلية")
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text("استغاثة طارئة", color = Color.White, fontSize = 19.sp)
                    Text(
                        "يسجل هذا الزر بلاغاً محلياً على الهاتف. إرسال البلاغ للأسرة يحتاج قناة اتصال في إصدار لاحق.",
                        color = Color.LightGray, modifier = Modifier.padding(vertical = 10.dp)
                    )
                    Button(
                        onClick = onSos, colors = ButtonDefaults.buttonColors(containerColor = Danger),
                        modifier = Modifier.fillMaxWidth().height(54.dp)
                    ) {
                        Icon(Icons.Default.Warning, null); Spacer(Modifier.width(8.dp)); Text("SOS – اطلب المساعدة", fontSize = 17.sp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text("كلمة الاستغاثة الصوتية", color = Color.White, fontSize = 19.sp)
                    OutlinedTextField(
                        value = phrase, onValueChange = { phrase = it },
                        label = { Text("عبارة الاستغاثة") }, modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "إعداد العبارة متاح محلياً. كشف العبارة بالخلفية يحتاج تنفيذ واختبارات إضافية، ولا يعمل بشكل مضمون بعد إغلاق التطبيق.",
                        color = Color.LightGray, modifier = Modifier.padding(top = 8.dp)
                    )
                    OutlinedButton(onClick = onPhrase, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        Icon(Icons.Default.Mic, null); Spacer(Modifier.width(8.dp)); Text("اختبار تسجيل استغاثة")
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text("جهات اتصال الطوارئ", color = Color.White, fontSize = 19.sp)
                    OutlinedTextField(
                        value = contacts, onValueChange = { contacts = it },
                        label = { Text("أسماء وأرقام موثوقة (محلياً)") }, modifier = Modifier.fillMaxWidth()
                    )
                    Text("لن يتم إرسالها خارج الهاتف في هذه المرحلة.", color = Color.LightGray, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Checkbox(checked = consent, onCheckedChange = { consent = it })
                Text("أوافق على استخدام الموقع لتفعيل الحماية على هذا الهاتف.", color = Color.White, fontSize = 12.sp)
            }
            Text("نسخة محلية تجريبية 1.0.0 • لا يوجد سيرفر", color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(vertical = 18.dp))
        }
    }
}
