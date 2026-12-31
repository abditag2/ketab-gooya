package app.ketabgooya

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import kotlinx.coroutines.delay

/** Making a book uses a lot of battery, so it waits for the charger, unless the reader says otherwise for a book or for all. */
object Power {
  /** In the socket. Not the same as charging: a full phone, or one that stops at 80%, does not charge. */
  var plugged by mutableStateOf(true)
    private set
  var onlyPlugged by mutableStateOf(true)
    private set

  /** The book to ask about: make it now, or wait? */
  var ask by mutableStateOf<String?>(null)

  fun allows(b: Book) = plugged || !onlyPlugged || b.onBattery
  fun holds(b: Book) = b.working && !allows(b)

  private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

  /** Follows the charger for as long as the app runs. */
  fun watch(context: Context) {
    onlyPlugged = prefs(context).getBoolean("onlyPlugged", true)
    val now = context.registerReceiver(object : BroadcastReceiver() {
      override fun onReceive(c: Context, i: Intent) {
        val before = plugged
        read(i)
        if (plugged && !before) Maker.wake(context)
      }
    }, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    read(now)
  }

  private fun read(i: Intent?) {
    if (i != null) plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
  }

  fun change(context: Context, onlyPlugged: Boolean) {
    this.onlyPlugged = onlyPlugged
    prefs(context).edit { putBoolean("onlyPlugged", onlyPlugged) }
    Maker.wake(context)
  }

  /** A warm phone rests for as long as it has just [worked], a hot one until it has cooled down. */
  suspend fun rest(context: Context, worked: Long) {
    val heat = context.getSystemService(PowerManager::class.java)
    if (heat.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) delay(worked)
    while (heat.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) delay(20_000)
  }

  /** Lets a book be made on battery until it is done. */
  fun allow(context: Context, id: String) {
    context.library.update(id) { it.copy(onBattery = true) }
    Maker.wake(context)
  }

  /** Has the system wake the app at the charger, also when it is closed. */
  fun wait(context: Context) {
    WorkManager.getInstance(context).enqueueUniqueWork(
      "charger", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<Charger>().setConstraints(Constraints.Builder().setRequiresCharging(true).build()).build(),
    )
  }

  /** The charger is there. The making is work of its own, so that it can go on for a book that may use the battery. */
  class Charger(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
      read(applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
      if (!plugged) return Result.retry()
      Maker.wake(applicationContext)
      return Result.success()
    }
  }
}
