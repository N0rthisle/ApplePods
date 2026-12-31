package io.github.n0rthisle.applepods.xiaomifix

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.RemoteViews
import io.github.n0rthisle.applepods.BuildConfig
import io.github.n0rthisle.applepods.notifications.ConnectionRelay
import org.json.JSONArray
import org.json.JSONObject

/** Runs in the main Xiaomi Bluetooth extension process, under its own notification settings. */
internal class ConnectionNotificationHost(private val host: Context) : BroadcastReceiver() {
    private companion object {
        const val TAG = "ApplePodsConnection"
        const val CHANNEL = "applepods_connection"
        const val CARD_ID = 2
        const val FOCUS_ICON = "miui.focus.pic_earphone"
        const val FOCUS_MODE = "miui.focus.action_mode"
    }

    private val manager = host.getSystemService(NotificationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var owner: IBinder? = null
    private var death: IBinder.DeathRecipient? = null

    fun register() {
        check(host.packageName == NATIVE_POPUP_HOST_PACKAGE)
        host.registerReceiver(this, IntentFilter(ConnectionRelay.UPDATE),
            PERMISSION_PREVIEW, main, Context.RECEIVER_EXPORTED)
        // The system can retain notifications after the Bluetooth extension restarts.
        clear()
        host.sendBroadcast(Intent(ConnectionRelay.READY).setPackage(BuildConfig.APPLICATION_ID),
            PERMISSION_PREVIEW)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ConnectionRelay.UPDATE) return
        runCatching {
            val token = intent.extras?.getBinder(ConnectionRelay.OWNER) ?: return
            when (intent.getStringExtra(ConnectionRelay.SURFACE)) {
                ConnectionRelay.NONE -> if (token == owner) clear()
                ConnectionRelay.CARD -> if (token.isBinderAlive) post(intent, token)
            }
        }.onFailure { Log.w(TAG, "Cannot render connection notification", it) }
    }

    private fun track(token: IBinder) {
        if (owner == token) return
        val recipient = IBinder.DeathRecipient {
            main.post {
                if (owner == token) runCatching { clear() }
            }
        }
        token.linkToDeath(recipient, 0)
        releaseOwner()
        owner = token
        death = recipient
    }

    private fun releaseOwner() {
        death?.let { runCatching { owner?.unlinkToDeath(it, 0) } }
        owner = null
        death = null
    }

    private fun clear() {
        releaseOwner()
        manager.cancel(TAG, CARD_ID)
    }

    // Lint checks the module APK's manifest. The caller here is the host verified in register(),
    // and both its runtime permission and its notification settings are checked before posting.
    @SuppressLint("NotificationPermission")
    private fun post(intent: Intent, token: IBinder) {
        if (host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            !manager.areNotificationsEnabled()
        ) return clear()
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, "AirPods 连接通知", NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(false)
            })
        }
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            return clear()
        }

        val title = intent.getStringExtra(ConnectionRelay.TITLE) ?: return
        val levels = intent.getStringExtra(ConnectionRelay.LEVELS) ?: return
        val open = intent.getParcelableExtra(ConnectionRelay.OPEN, PendingIntent::class.java) ?: return
        if (open.creatorPackage != BuildConfig.APPLICATION_ID || !open.isImmutable) return
        val icon = intent.getParcelableExtra(ConnectionRelay.ICON, Icon::class.java) ?: return
        val views = intent.getParcelableExtra(ConnectionRelay.VIEWS, RemoteViews::class.java) ?: return
        if (views.`package` != BuildConfig.APPLICATION_ID) return
        val action = intent.getParcelableExtra(ConnectionRelay.MODE_ACTION, Notification.Action::class.java)
        if (action != null) {
            val pending = action.actionIntent ?: return
            if (pending.creatorPackage != BuildConfig.APPLICATION_ID ||
                !pending.isImmutable || !pending.isBroadcast
            ) return
        }
        val notification = Notification.Builder(host, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(levels)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setCustomContentView(views)
            .setCustomBigContentView(RemoteViews(views))
            .build()
        with(notification.extras) {
            // HyperOS excludes persistent system cards from the status-bar icon list.
            putBoolean("miui.isPersistent", true)
            putBoolean("miui.noCustomViewDecoration", true)
            putBoolean("miui.customHeight", true)
            putBoolean("miui.enableKeyguard", true)
            putParcelable("miui.appIcon", icon)
            putConnectionFocus(title, levels, icon, action)
        }
        track(token)
        manager.notify(TAG, CARD_ID, notification)
    }

    // HyperOS checks custom focus views separately. Use the Bluetooth template and keep
    // the regular RemoteViews as the fallback when the system declines focus rendering.
    private fun Bundle.putConnectionFocus(
        title: String, levels: String, icon: Icon, action: Notification.Action?,
    ) {
        val content = JSONObject()
            .put("type", 1)
            .put("title", title)
            .put("content", levels)
            .put("animIconInfo", JSONObject().put("type", 0).put("src", FOCUS_ICON))
        val template = JSONObject()
            .put("protocol", 1)
            .put("business", "btheadsetnotification")
            .put("updatable", true)
            .put("enableFloat", false)
            .put("islandFirstFloat", false)
            // Omitting param_island creates a default island. Property 1 keeps the focus card
            // visible while dismissIsland removes only this notification's status-bar island.
            .put("param_island", JSONObject().put("islandProperty", 1).put("dismissIsland", true))
            .put("iconTextInfo", content)
        putBundle("miui.focus.pics", Bundle().apply { putParcelable(FOCUS_ICON, icon) })
        if (action != null) {
            val button = JSONObject()
                .put("type", 2)
                .put("actionTitle", action.title.toString())
                .put("action", FOCUS_MODE)
            template.put("actions", JSONArray().put(button))
            putBundle("miui.focus.actions", Bundle().apply { putParcelable(FOCUS_MODE, action) })
        }
        putString("miui.focus.param", JSONObject().put("param_v2", template).toString())
    }
}
