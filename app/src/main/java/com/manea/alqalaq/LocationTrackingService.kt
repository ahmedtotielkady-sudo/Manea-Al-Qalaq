package com.manea.alqalaq

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

class LocationTrackingService : Service(), LocationListener {
    private lateinit var manager: LocationManager

    override fun onCreate() {
        super.onCreate()
        val channelId = "manea_location"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "حماية الموقع", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("مانع القلق")
            .setContentText("خدمة الحماية المحلية نشطة")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()
        startForeground(101, notification)
        manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopLocationUpdates()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val fineGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fineGranted && !coarseGranted) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val provider = when {
                fineGranted && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> null
            }
            if (provider == null) {
                saveEvent("تعذر تسجيل الموقع: فعّل GPS أو خدمات الموقع")
                stopSelf()
                return START_NOT_STICKY
            }
            manager.requestLocationUpdates(provider, 10_000L, 5f, this)
            manager.getLastKnownLocation(provider)?.let { onLocationChanged(it) }
        } catch (_: SecurityException) {
            saveEvent("تعذر تسجيل الموقع: صلاحية الموقع غير متاحة")
            stopSelf()
            return START_NOT_STICKY
        } catch (_: IllegalArgumentException) {
            saveEvent("تعذر تشغيل مزود الموقع المحدد")
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onLocationChanged(location: Location) {
        val prefs = getSharedPreferences("manea_local", MODE_PRIVATE)
        val point = JSONObject().apply {
            put("lat", location.latitude)
            put("lon", location.longitude)
            put("time", location.time)
            put("accuracy", location.accuracy.toDouble())
            put("speed_mps", if (location.hasSpeed()) location.speed.toDouble() else JSONObject.NULL)
            put("bearing", if (location.hasBearing()) location.bearing.toDouble() else JSONObject.NULL)
        }
        val oldHistory = try {
            JSONArray(prefs.getString("location_history", "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        val updated = JSONArray()
        val start = (oldHistory.length() - 98).coerceAtLeast(0)
        for (i in start until oldHistory.length()) updated.put(oldHistory.get(i))
        updated.put(point)

        prefs.edit()
            .putString("last_lat", location.latitude.toString())
            .putString("last_lon", location.longitude.toString())
            .putLong("last_location_time", location.time)
            .putFloat("last_location_accuracy", location.accuracy)
            .putFloat("last_location_speed_mps", if (location.hasSpeed()) location.speed else -1f)
            .putFloat("last_location_bearing", if (location.hasBearing()) location.bearing else -1f)
            .putString("location_history", updated.toString())
            .apply()
    }

    private fun saveEvent(message: String) {
        getSharedPreferences("manea_local", MODE_PRIVATE).edit()
            .putString("last_event", message)
            .putLong("last_event_time", System.currentTimeMillis())
            .apply()
    }

    private fun stopLocationUpdates() {
        if (::manager.isInitialized) {
            try { manager.removeUpdates(this) } catch (_: Exception) { }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopLocationUpdates()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.manea.alqalaq.START"
        const val ACTION_STOP = "com.manea.alqalaq.STOP"
    }
}
