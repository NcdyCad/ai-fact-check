package tw.v2t.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * 長影片要處理很久：用前景服務讓工作在背景繼續（切到別的 App、關掉螢幕都不會停），
 * 通知列顯示目前進度和「取消」；做完時如果人不在 App 裡，跳一則「完成」通知。
 * 工作本身還是在 MainActivity 的執行緒裡跑，這個服務只負責讓系統不要把 App 停掉或讓手機睡著。
 */
class WorkService : Service() {

    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(this, ID_WORK, progress(this, text),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        } catch (_: Exception) {
            stopSelf(); return START_NOT_STICKY   // 系統不讓開（很少見）：工作照樣在前景跑
        }
        foreground = true
        if (lock == null) lock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "v2t:work").apply {
                setReferenceCounted(false); acquire(4 * 3600_000L)   // 最多 4 小時，避免忘了放開
            }
        if (!running) stopSelf()   // 服務還沒起來工作就結束了：先進前景再停，不然系統會報錯
        return START_NOT_STICKY
    }

    /** Android 15 以後 dataSync 服務一天最多 6 小時：時間到要自己停 */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
        foreground = false
        super.onDestroy()
    }

    companion object {
        private const val CH_WORK = "work"
        private const val CH_DONE = "done"
        private const val ID_WORK = 1
        private const val ID_DONE = 2
        /** 通知上的「取消」：打開主畫面並帶這個 action */
        const val ACTION_CANCEL = "tw.v2t.app.CANCEL"

        @Volatile private var text = ""
        @Volatile private var running = false
        /** 服務已經呼叫過 startForeground（還沒的話不能直接 stopService，Android 8 會當掉） */
        @Volatile private var foreground = false
        private var last = 0L
        private val sync = Any()

        private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        fun canNotify(c: Context) = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        private fun channels(c: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            nm(c).createNotificationChannel(NotificationChannel(CH_WORK, c.getString(R.string.notif_ch_work), NotificationManager.IMPORTANCE_LOW))
            nm(c).createNotificationChannel(NotificationChannel(CH_DONE, c.getString(R.string.notif_ch_done), NotificationManager.IMPORTANCE_DEFAULT))
        }

        private fun open(c: Context, cancel: Boolean): PendingIntent {
            val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (cancel) i.action = ACTION_CANCEL
            return PendingIntent.getActivity(c, if (cancel) 1 else 0, i,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun progress(c: Context, t: String): Notification = NotificationCompat.Builder(c, CH_WORK)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(c.getString(R.string.notif_working))
            .setContentText(t.ifEmpty { c.getString(R.string.preparing) })
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setProgress(0, 0, true)
            .setContentIntent(open(c, false))
            .addAction(0, c.getString(R.string.cancel), open(c, true))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

        /** 開始工作（c 用畫面的 Context，通知文字才會是 App 的語言） */
        fun start(c: Context, t: String) = synchronized(sync) {
            text = t; running = true; last = 0L
            channels(c)
            nm(c).cancel(ID_DONE)
            runCatching { ContextCompat.startForegroundService(c, Intent(c, WorkService::class.java)) }
        }

        /** 更新進度文字（最多一秒一次，太頻繁系統會丟掉） */
        fun update(c: Context, t: String) = synchronized(sync) {
            if (!running) return@synchronized
            text = t
            val now = System.currentTimeMillis()
            if (now - last < 1000) return@synchronized
            last = now
            if (canNotify(c)) runCatching { nm(c).notify(ID_WORK, progress(c, t)) }
        }

        fun stop(c: Context) = synchronized(sync) {
            if (!running) return@synchronized
            running = false
            if (foreground) c.stopService(Intent(c, WorkService::class.java))
            nm(c).cancel(ID_WORK)
        }

        /** 做完了，而人不在 App 裡：跳通知，點了回到 App 看結果 */
        fun done(c: Context, title: String, t: String) {
            if (!canNotify(c)) return
            channels(c)
            runCatching {
                nm(c).notify(ID_DONE, NotificationCompat.Builder(c, CH_DONE)
                    .setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(t)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(t))
                    .setAutoCancel(true).setContentIntent(open(c, false)).build())
            }
        }

        fun clearDone(c: Context) = nm(c).cancel(ID_DONE)
    }
}
