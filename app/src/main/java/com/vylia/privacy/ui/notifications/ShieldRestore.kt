package com.vylia.privacy.ui.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.vylia.privacy.BuildConfig
import com.vylia.privacy.MainActivity
import com.vylia.privacy.R
import com.vylia.privacy.VyliaApplication
import com.vylia.privacy.data.shield.ShieldRestore

/**
 * Après une mise à jour de VYLIA : Android arrête l'app, et le bouclier avec, sans le relancer. S'il était allumé, il
 * est rallumé ; si Android ne le permet pas depuis l'arrière-plan, une notification propose de le faire d'un appui.
 */
class PackageReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || !BuildConfig.SHIELD_ENABLED) return
        val controller = (context.applicationContext as VyliaApplication).container.shieldController
        if (controller.restore() == ShieldRestore.NEEDS_USER) ShieldRestoreNotification.show(context)
    }
}

object ShieldRestoreNotification {

    fun show(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.notif_channel_shield), NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = context.getString(R.string.notif_channel_shield_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        // L'app au premier plan rallume le bouclier elle-même (MainActivity), ou montre Filtrer s'il faut un accord.
        val open = PendingIntent.getActivity(
            context,
            REQUEST,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_PROTECT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_shield_stopped_title))
            .setContentText(context.getString(R.string.notif_shield_stopped_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        try {
            manager.notify(ID, notification)
        } catch (_: SecurityException) {
            // Autorisation de notifier retirée entre-temps.
        }
    }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(ID)

    private const val CHANNEL = "shield"
    private const val ID = 5
    private const val REQUEST = 5
}
