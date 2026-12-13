package com.yehudit.prompter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.provider.Settings

/**
 * שירות פעיל (foreground service מסוג specialUse) שמחזיק את החלון הצף,
 * כדי שאנדרואיד לא יסגור אותו כשעוברים לאפליקציית המצלמה.
 */
class OverlayService : Service() {

    private var overlay: PrompterOverlay? = null
    private lateinit var prefs: Prefs

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.KEY_FONT || key == Prefs.KEY_OPACITY || key == Prefs.KEY_SPEED) overlay?.applyPrefs()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                // חובה לקרוא ל-startForeground מיד כשהשירות הופעל דרך startForegroundService
                goForeground()
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val id = intent.getLongExtra(EXTRA_SCRIPT_ID, -1L)
                val text = ScriptRepository(this).get(id)?.body.orEmpty()
                val o = overlay ?: PrompterOverlay(this, prefs) { stopSelf() }.also { overlay = it }
                o.show(text)
                PrompterBus.active = o
            }
            ACTION_COMMAND -> {
                val cmd = intent.getStringExtra(EXTRA_COMMAND)?.let { runCatching { PrompterCommand.valueOf(it) }.getOrNull() }
                val o = overlay
                if (o == null) {
                    stopSelf()
                } else if (cmd != null) {
                    o.execute(cmd)
                }
            }
            else -> if (overlay == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        if (PrompterBus.active === overlay) PrompterBus.active = null
        overlay?.destroy()
        overlay = null
        super.onDestroy()
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(action(R.drawable.ic_play, R.string.notif_toggle, PrompterCommand.TOGGLE, 1))
            .addAction(action(R.drawable.ic_close, R.string.close, PrompterCommand.CLOSE, 2))
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun action(icon: Int, title: Int, cmd: PrompterCommand, requestCode: Int): Notification.Action {
        val pi = PendingIntent.getService(
            this, requestCode, commandIntent(this, cmd),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title), pi).build()
    }

    companion object {
        private const val CHANNEL_ID = "overlay"
        private const val NOTIFICATION_ID = 1
        const val ACTION_SHOW = "com.yehudit.prompter.SHOW"
        const val ACTION_COMMAND = "com.yehudit.prompter.COMMAND"
        const val EXTRA_SCRIPT_ID = "script_id"
        const val EXTRA_COMMAND = "command"

        fun show(context: Context, scriptId: Long) {
            context.startForegroundService(
                Intent(context, OverlayService::class.java).setAction(ACTION_SHOW).putExtra(EXTRA_SCRIPT_ID, scriptId)
            )
        }

        fun commandIntent(context: Context, cmd: PrompterCommand): Intent =
            Intent(context, OverlayService::class.java).setAction(ACTION_COMMAND).putExtra(EXTRA_COMMAND, cmd.name)
    }
}
