package ai.nexus

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import androidx.work.*
import kotlinx.coroutines.*
import java.time.*
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
fun Context.notificationsAllowed() = (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)) &&
    getSystemService(NotificationManager::class.java).areNotificationsEnabled()

@SuppressLint("MissingPermission")
suspend fun fix(app: Context): Location {
    check(app.granted(Manifest.permission.ACCESS_FINE_LOCATION)) { "Нужна точная геопозиция" }
    val gps = app.getSystemService(LocationManager::class.java)
    check(gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) { "GPS отключён" }
    return withTimeoutOrNull(45000) {
        suspendCancellableCoroutine { c ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    gps.removeUpdates(this)
                    if (c.isActive) c.resume(location)
                }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
                @Deprecated("Android callback")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            c.invokeOnCancellation { gps.removeUpdates(listener) }
        }
    } ?: error("GPS: за 45 с нет фикса")
}
fun Location.point() = Point(latitude, longitude)
fun Location.age() = (android.os.SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1000000000

fun schedule(app: Context, r: Reminder): Operation {
    val job = OneTimeWorkRequestBuilder<NotifyWorker>()
        .setInputData(workDataOf("id" to r.id))
        .setInitialDelay(maxOf(0, r.due - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
        .addTag("reminder-" + r.id).build()
    return WorkManager.getInstance(app).enqueueUniqueWork("reminder-" + r.id + "-" + r.due,
        ExistingWorkPolicy.KEEP, job)
}
class NotifyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as Nexus
        val dao = app.db.records()
        val r = dao.reminder(inputData.getLong("id", 0)) ?: return Result.success()
        if (!app.notificationsAllowed() || dao.checksOnce().any { it.module == "reminder" && it.disabled }) return Result.failure()
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("tasks", "NEXUS", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(app,"tasks").setSmallIcon(R.drawable.mark)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentTitle("NEXUS AI")
            .setContentText(r.body).setContentIntent(open).setAutoCancel(true).build()
        manager.notify(r.id.toInt(), note)
        if (r.daily) {
            var due = Instant.ofEpochMilli(r.due).atZone(ZoneId.systemDefault()).plusDays(1)
            while (due.toInstant().toEpochMilli() <= System.currentTimeMillis()) due = due.plusDays(1)
            val next = r.copy(due = due.toInstant().toEpochMilli())
            if (dao.move(next.due, next.id) > 0) schedule(app, next)
        } else dao.drop(r)
        return Result.success()
    }
}
