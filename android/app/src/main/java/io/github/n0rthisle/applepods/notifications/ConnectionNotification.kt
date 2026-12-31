package io.github.n0rthisle.applepods.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import io.github.n0rthisle.applepods.MainActivity
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.NoiseControlMode
import io.github.n0rthisle.applepods.xiaomifix.NATIVE_POPUP_HOST_PACKAGE
import java.util.UUID

/** Owns the live controls. The Bluetooth extension posts the connection card. */
internal class ConnectionNotification(
    private val service: Service,
    private val readCard: () -> ConnectionCard?,
    private val switchMode: (ConnectionCard) -> Unit,
) {
    companion object {
        const val ENABLED = "connection_notification_enabled"
        private const val BACKGROUND_ID = 1
    }

    private val owner = Binder()
    private val settings = service.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val manager = service.getSystemService(NotificationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val actionName = "${service.packageName}.SWITCH_MODE.${UUID.randomUUID()}"
    private var displayed: ConnectionCard? = null
    private var closed = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val card = displayed ?: return
            if (intent.action != actionName || intent.identifier != card.actionId() || card.target == null) return
            switchMode(card)
        }
    }

    private val hostReady = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ConnectionRelay.READY || closed) return
            displayed = null
            refresh()
        }
    }

    private fun ConnectionCard.actionId() = "${connection.generation}:${target?.name}"

    fun start() {
        manager.deleteNotificationChannel("airpods_connection_status")
        manager.deleteNotificationChannel("socket_connection_failure")
        manager.createNotificationChannel(NotificationChannel(
            "background_service_status", "后台服务状态", NotificationManager.IMPORTANCE_LOW
        ))
        service.registerReceiver(receiver, IntentFilter(actionName), Context.RECEIVER_NOT_EXPORTED)
        service.registerReceiver(hostReady, IntentFilter(ConnectionRelay.READY),
            ConnectionRelay.HOST_PERMISSION, main, Context.RECEIVER_EXPORTED)
        val background = Notification.Builder(service, "background_service_status")
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle("ApplePods 正在后台运行")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        service.startForeground(BACKGROUND_ID, background)
        refresh()
    }

    // Bluetooth callbacks hold the session lock. Read the latest state after they release it.
    fun refresh() {
        if (!main.hasCallbacks(render)) main.post(render)
    }

    private val render = Runnable {
        if (closed) return@Runnable
        runCatching {
            val card = if (settings.getBoolean(ENABLED, false)) readCard() else null
            if (card == displayed) return@Runnable
            publish(card)
            displayed = card
        }.onFailure { Log.w("ApplePods", "Cannot update connection notification", it) }
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        service.unregisterReceiver(receiver)
        service.unregisterReceiver(hostReady)
        runCatching { publish(null) }
            .onFailure { Log.w("ApplePods", "Cannot clear connection notification", it) }
    }

    private fun publish(card: ConnectionCard?) {
        val update = Intent(ConnectionRelay.UPDATE).setPackage(NATIVE_POPUP_HOST_PACKAGE)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtras(Bundle().apply { putBinder(ConnectionRelay.OWNER, owner) })
            .putExtra(ConnectionRelay.SURFACE, if (card == null) ConnectionRelay.NONE else ConnectionRelay.CARD)
        if (card != null) {
            val open = PendingIntent.getActivity(service, 0,
                Intent(service, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val action = modeAction(card)
            if (action != null) update.putExtra(ConnectionRelay.MODE_ACTION, action)
            update.putExtra(ConnectionRelay.TITLE, card.name)
                .putExtra(ConnectionRelay.LEVELS, card.batteryText)
                .putExtra(ConnectionRelay.OPEN, open)
                .putExtra(ConnectionRelay.ICON, earbudIcon(card.image))
                .putExtra(ConnectionRelay.VIEWS, cardViews(card, action))
        }
        service.sendBroadcast(update, ConnectionRelay.HOST_PERMISSION)
    }

    // The host's resource IDs differ from ApplePods'. Send a bounded, self-contained icon.
    private fun earbudIcon(image: Int): Icon {
        val drawable = requireNotNull(ContextCompat.getDrawable(service, image))
        val bitmap = createBitmap(88, 88)
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = bitmap.width.toFloat() / maxOf(width, height)
        val dx = ((bitmap.width - width * scale) / 2).toInt()
        val dy = ((bitmap.height - height * scale) / 2).toInt()
        drawable.setBounds(dx, dy, bitmap.width - dx, bitmap.height - dy)
        drawable.draw(Canvas(bitmap))
        return Icon.createWithBitmap(bitmap)
    }

    private fun modeAction(card: ConnectionCard): Notification.Action? {
        val target = card.target ?: return null
        val label = when (target) {
            NoiseControlMode.TRANSPARENCY -> R.string.switch_to_transparency
            NoiseControlMode.ADAPTIVE -> R.string.switch_to_adaptive
            else -> R.string.switch_to_cancellation
        }
        val intent = Intent(actionName).setPackage(service.packageName)
            .setIdentifier(card.actionId()).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        val pending = PendingIntent.getBroadcast(service, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, service.getString(label), pending).build()
    }

    private fun cardViews(card: ConnectionCard, action: Notification.Action?) =
        RemoteViews(service.packageName, R.layout.connection_notification).apply {
            setImageViewResource(R.id.connection_buds, card.image)
            setTextViewText(R.id.connection_name, card.name)
            setTextViewText(R.id.connection_levels, card.batteryText)
            // SystemUI may reuse the card posted before the first listening mode reply.
            setViewVisibility(R.id.connection_mode, if (action == null) View.GONE else View.VISIBLE)
            setTextViewText(R.id.connection_mode, action?.title)
            setOnClickPendingIntent(R.id.connection_mode, action?.actionIntent)
        }
}
