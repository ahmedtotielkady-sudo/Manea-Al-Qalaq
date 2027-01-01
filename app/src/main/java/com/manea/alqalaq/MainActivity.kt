package com.manea.alqalaq

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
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
import java.util.Locale

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF172338)
private val Cyan = Color(0xFF35C6D8)
private val Danger = Color(0xFFE34855)

class MainActivity : ComponentActivity() {
    private var pendingPhrase by mutableStateOf("الحقوني حد ينجدني")

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val locationGranted =
            result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locationGranted) startLocationService()
        else saveEmergency("لم يتم تفعيل الحماية: لم تُمنح صلاحية الموقع")
    }

    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchSpeechRecognition()
        else saveEmergency("تعذر اختبار كلمة الاستغاثة: لم تُمنح صلاحية الميكروفون")
    }

    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            .orEmpty()
        if (spoken.isBlank()) {
            saveEmergency("لم يتم التعرف على كلام في اختبار الاستغاثة")
            return@registerForActivityResult
        }
        val matched = spoken.contains(pendingPhrase, ignoreCase = true)
        saveEmergency(
            if (matched) "تم التعرف على عبارة الاستغاثة: $spoken"
            else "نتيجة اختبار الصوت (لم تطابق العبارة): $spoken"
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("manea_local", MODE_PRIVATE)
        pendingPhrase = prefs.getString("emergency_phrase", "الحقوني حد ينجدني") ?: "الحقوني حد ينجدني"
        val contacts = prefs.getString("trusted_contacts", "") ?: ""
        val lat = prefs.getString("last_lat", null)
        val lon = prefs.getString("last_lon", null)
        val locationSummary = if (lat != null && lon != null) "آخر موقع محفوظ: $lat, $lon" else "لم يتم حفظ موقع بعد"
        setContent {
            ManeaApp(
                initialPhrase = pendingPhrase,
                initialContacts = contacts,
                locationSummary = locationSummary,
                initialEvent = prefs.getString("last_event", "لا توجد بلاغات مسجلة") ?: "لا توجد بلاغات مسجلة",
                initialHistory = formatLocationHistory(prefs.getString("location_history", "[]") ?: "[]"),
                onRefresh = {
                    val current = getSharedPreferences("manea_local", MODE_PRIVATE)
                    val currentLat = current.getString("last_lat", null)
                    val currentLon = current.getString("last_lon", null)
                    val currentTime = current.getLong("last_location_time", 0L)
                    val summary = if (currentLat != null && currentLon != null) {
                        val accuracy = current.getFloat("last_location_accuracy", -1f)
                        val accuracyText = if (accuracy >= 0f) " • دقة تقريبية ${accuracy.toInt()}م" else ""
                        "آخر موقع محفوظ: $currentLat, $currentLon$accuracyText • ${if (currentTime > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(currentTime)) else "وقت غير متاح"}"
                    } else "لم يتم حفظ موقع بعد"
                    Triple(summary, current.getString("last_event", "لا توجد بلاغات مسجلة") ?: "لا توجد بلاغات مسجلة", formatLocationHistory(current.getString("location_history", "[]") ?: "[]"))
                },
                onOpenMap = {
                    val current = getSharedPreferences("manea_local", MODE_PRIVATE)
                    val currentLat = current.getString("last_lat", null)
                    val currentLon = current.getString("last_lon", null)
                    if (currentLat != null && currentLon != null) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$currentLat,$currentLon?q=$currentLat,$currentLon(آخر موقع محفوظ)")))
                            true
                        } catch (_: Exception) {
                            saveEmergency("تعذر فتح تطبيق الخرائط على الهاتف")
                            false
                        }
                    } else {
                        saveEmergency("لا يوجد موقع محفوظ لعرضه على الخريطة")
                        false
                    }
                },
                onEnableProtection = { requestAndStartLocation() },
                onStopProtection = { stopLocationService() },
                onSos = { saveEmergency("تم تفعيل استغاثة SOS يدوياً") },
                onPhrase = { phrase ->
                    pendingPhrase = phrase
                    savePhrase(phrase)
                    requestSpeechRecognition()
                },
                onSaveSettings = { phrase, savedContacts -> saveSettings(phrase, savedContacts) }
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

    private fun stopLocationService() {
        startService(Intent(this, LocationTrackingService::class.java).setAction(LocationTrackingService.ACTION_STOP))
        saveEmergency("تم إيقاف خدمة الحماية المحلية")
    }

    private fun requestSpeechRecognition() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            launchSpeechRecognition()
        } else {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun launchSpeechRecognition() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "قل عبارة الاستغاثة الآن")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            saveEmergency("خدمة التعرف على الصوت غير متاحة على هذا الهاتف")
        }
    }

    private fun formatLocationHistory(raw: String): String {
        return try {
            val points = org.json.JSONArray(raw)
            if (points.length() == 0) return "لا يوجد مسار محفوظ حتى الآن"
            val start = (points.length() - 10).coerceAtLeast(0)
            buildString {
                for (index in points.length() - 1 downTo start) {
                    val point = points.getJSONObject(index)
                    val time = java.text.DateFormat.getTimeInstance().format(java.util.Date(point.optLong("time")))
                    append("• $time — ${point.optDouble("lat")}, ${point.optDouble("lon")}\n")
                }
            }.trim()
        } catch (_: Exception) { "تعذر قراءة سجل الحركة المحلي" }
    }

    private fun savePhrase(phrase: String) {
        getSharedPreferences("manea_local", MODE_PRIVATE).edit()
            .putString("emergency_phrase", phrase)
            .apply()
    }

    private fun saveSettings(phrase: String, contacts: String) {
        getSharedPreferences("manea_local", MODE_PRIVATE).edit()
            .putString("emergency_phrase", phrase)
            .putString("trusted_contacts", contacts)
            .apply()
    }

    private fun saveEmergency(message: String) {
        getSharedPreferences("manea_local", MODE_PRIVATE).edit()
            .putString("last_event", message)
            .putLong("last_event_time", System.currentTimeMillis())
            .apply()
    }
}

@Composable
private fun ManeaApp(
    initialPhrase: String,
    initialContacts: String,
    locationSummary: String,
    initialEvent: String,
    initialHistory: String,
    onRefresh: () -> Triple<String, String, String>,
    onOpenMap: () -> Boolean,
    onEnableProtection: () -> Unit,
    onStopProtection: () -> Unit,
    onSos: () -> Unit,
    onPhrase: (String) -> Unit,
    onSaveSettings: (String, String) -> Unit
) {
    var phrase by remember { mutableStateOf(initialPhrase) }
    var contacts by remember { mutableStateOf(initialContacts) }
    var consent by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("الحماية غير مفعّلة") }
    var liveLocation by remember { mutableStateOf(locationSummary) }
    var lastEvent by remember { mutableStateOf(initialEvent) }
    var locationHistory by remember { mutableStateOf(initialHistory) }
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
                    Text(liveLocation, color = Color.LightGray, modifier = Modifier.padding(top = 8.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { val refreshed = onRefresh(); liveLocation = refreshed.first; lastEvent = refreshed.second; locationHistory = refreshed.third }, modifier = Modifier.weight(1f)) { Text("تحديث الحالة") }
                        OutlinedButton(onClick = { if (!onOpenMap()) lastEvent = "تعذر فتح الخريطة أو لا يوجد موقع محفوظ" }, modifier = Modifier.weight(1f)) { Text("عرض آخر موقع") }
                    }
                    Text("آخر نشاط: $lastEvent", color = Color.LightGray, modifier = Modifier.padding(top = 8.dp))
                    Text("آخر نقاط المسار المحفوظ", color = Cyan, modifier = Modifier.padding(top = 12.dp))
                    Text(locationHistory, color = Color.LightGray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    Text(
                        "التتبع محلي على هذا الهاتف ولا يرسل موقعك لأي شخص في هذه النسخة.",
                        color = Color.LightGray, modifier = Modifier.padding(top = 8.dp)
                    )
                    Button(
                        onClick = { if (consent) { onEnableProtection(); status = "جارٍ تفعيل خدمة الموقع" } },
                        enabled = consent, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    ) {
                        Icon(Icons.Default.LocationOn, null); Spacer(Modifier.width(8.dp)); Text("تفعيل الحماية المحلية")
                    }
                    OutlinedButton(
                        onClick = { onStopProtection(); status = "تم طلب إيقاف الحماية" },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    ) { Text("إيقاف الحماية") }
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
                        onClick = {
                            onSos()
                            lastEvent = "تم تسجيل استغاثة SOS محلياً على الهاتف"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Danger),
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
                        value = phrase, onValueChange = { phrase = it; onSaveSettings(it, contacts) },
                        label = { Text("عبارة الاستغاثة") }, modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "اختبار صوتي عند الضغط فقط، أثناء فتح التطبيق. ليس استماعاً دائماً ولا يعمل تلقائياً في الخلفية.",
                        color = Color.LightGray, modifier = Modifier.padding(top = 8.dp)
                    )
                    OutlinedButton(
                        onClick = {
                            if (phrase.isBlank()) {
                                lastEvent = "اكتب عبارة الاستغاثة أولاً"
                            } else {
                                onPhrase(phrase.trim())
                                lastEvent = "بدأ اختبار العبارة الصوتية؛ قل العبارة بعد فتح نافذة الاستماع"
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                    ) {
                        Icon(Icons.Default.Mic, null); Spacer(Modifier.width(8.dp)); Text("استمع لاختبار عبارة الاستغاثة")
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text("جهات اتصال الطوارئ", color = Color.White, fontSize = 19.sp)
                    OutlinedTextField(
                        value = contacts, onValueChange = { contacts = it; onSaveSettings(phrase, it) },
                        label = { Text("أسماء وأرقام موثوقة (محلياً)") }, modifier = Modifier.fillMaxWidth()
                    )
                    Text("يتم حفظ البيانات على الهاتف فقط.", color = Color.LightGray, modifier = Modifier.padding(top = 6.dp))
                    OutlinedButton(
                        onClick = {
                            onSaveSettings(phrase, contacts)
                            lastEvent = "تم حفظ عبارة الاستغاثة وجهات الاتصال على الهاتف"
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) { Text("حفظ الإعدادات") }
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
