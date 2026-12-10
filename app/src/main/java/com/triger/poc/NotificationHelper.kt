package com.triger.poc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object NotificationHelper {

    private const val CHANNEL_MESSAGES = "triger_messages"
    private const val CHANNEL_MESSAGES_SILENT = "triger_messages_silent"
    private const val CHANNEL_MINING = "triger_mining"
    private const val CHANNEL_MINING_SILENT = "triger_mining_silent"
    private const val MESSAGE_NOTIFICATION_BASE = 1000
    private const val REWARD_NOTIFICATION_ID = 2001
    private const val UNLOCK_NOTIFICATION_BASE = 3000
    private const val DISPUTE_NOTIFICATION_BASE = 4000
    private const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    private const val TAG = "NotificationHelper"

    @JvmStatic
    fun showMessageNotification(context: Context?, peerName: String?, messageText: String?) {
        showMessageNotification(context, null, peerName, messageText)
    }

    @JvmStatic
    fun showGroupMessageNotification(context: Context?, groupId: String?,
                                     groupName: String?, messageText: String?) {
        if (context == null) return
        val appContext = context.applicationContext
        createChannels(appContext)
        val name = if (groupName.isNullOrEmpty()) {
            appContext.getString(R.string.groups_title)
        } else {
            groupName
        }
        val text = messageText ?: ""
        val dnd = SettingsActivity.isDndEnabled(appContext)
        val builder = NotificationCompat.Builder(
            appContext, if (dnd) CHANNEL_MESSAGES_SILENT else CHANNEL_MESSAGES
        )
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(appContext.getString(R.string.group_notification_title, name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (dnd) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openGroupIntent(appContext, groupId, name))
        applyDnd(builder, dnd)
        notifySafely(appContext, messageId("group_" + (groupId ?: "")), builder.build())
    }

    private fun openGroupIntent(context: Context, groupId: String?, groupName: String?): PendingIntent {
        val intent = Intent(context, GroupChatActivity::class.java)
        intent.putExtra(GroupChatActivity.EXTRA_GROUP_ID, groupId)
        intent.putExtra(GroupChatActivity.EXTRA_GROUP_NAME, groupName)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        val requestCode = ("group_" + (groupId ?: "")).hashCode()
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @JvmStatic
    fun showMessageNotification(context: Context?, peerId: String?,
                                peerName: String?, messageText: String?) {
        if (context == null) {
            return
        }
        if (!peerId.isNullOrEmpty()) {
            try {
                val selfEndpoint = IrohNode.getInstance().selfEndpointId
                if (!selfEndpoint.isNullOrEmpty()
                    && selfEndpoint == peerId.trim()
                ) {
                    return
                }
            } catch (ignored: Throwable) {
                Log.e(TAG, "Ignored exception in NotificationHelper", ignored)
            }
        }
        val appContext = context.applicationContext
        createChannels(appContext)

        val name = if (peerName.isNullOrEmpty()) {
            appContext.getString(R.string.notification_contact_fallback)
        } else {
            peerName
        }
        val text = messageText ?: ""
        val dnd = SettingsActivity.isDndEnabled(appContext)

        val builder = NotificationCompat.Builder(
            appContext, if (dnd) CHANNEL_MESSAGES_SILENT else CHANNEL_MESSAGES
        )
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(
                appContext.getString(
                    R.string.notification_message_title_format, name
                )
            )
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(
                if (dnd) NotificationCompat.PRIORITY_LOW
                else NotificationCompat.PRIORITY_HIGH
            )
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, peerId))
        applyDnd(builder, dnd)

        notifySafely(
            appContext, messageId(if (peerId.isNullOrEmpty()) peerName else peerId),
            builder.build()
        )
    }

    @JvmStatic
    fun cancelMessageNotification(context: Context?, peerId: String?) {
        if (context == null || peerId.isNullOrEmpty()) {
            return
        }
        val appContext = context.applicationContext
        try {
            NotificationManagerCompat.from(appContext).cancel(messageId(peerId))
        } catch (ignored: Throwable) {
            Log.e(TAG, "Ignored exception in NotificationHelper", ignored)
        }
    }

    @JvmStatic
    fun showDisputeNotification(context: Context?, disputeId: String?,
                                messageText: String?) {
        if (context == null) {
            return
        }
        val appContext = context.applicationContext
        createChannels(appContext)

        val text = messageText ?: ""
        val dnd = SettingsActivity.isDndEnabled(appContext)
        val builder = NotificationCompat.Builder(
            appContext, if (dnd) CHANNEL_MESSAGES_SILENT else CHANNEL_MESSAGES
        )
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(appContext.getString(R.string.dispute_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(
                if (dnd) NotificationCompat.PRIORITY_LOW
                else NotificationCompat.PRIORITY_HIGH
            )
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, null))
        applyDnd(builder, dnd)

        val id = DISPUTE_NOTIFICATION_BASE + ((disputeId ?: "").hashCode() and 0x7fffffff) % 1000
        notifySafely(appContext, id, builder.build())
    }

    @JvmStatic
    fun showMiningRewardNotification(context: Context?, amount: Double) {
        if (context == null || amount <= 0.0) {
            return
        }
        val appContext = context.applicationContext
        createChannels(appContext)
        val dnd = SettingsActivity.isDndEnabled(appContext)

        val builder = NotificationCompat.Builder(
            appContext, if (dnd) CHANNEL_MINING_SILENT else CHANNEL_MINING
        )
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(
                appContext.getString(
                    R.string.notification_mining_reward_title_format,
                    Tokenomics.formatAmount(amount)
                )
            )
            .setContentText(appContext.getString(R.string.notification_mining_reward_text))
            .setPriority(
                if (dnd) NotificationCompat.PRIORITY_LOW
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, null))
        applyDnd(builder, dnd)

        notifySafely(appContext, REWARD_NOTIFICATION_ID, builder.build())
    }

    @JvmStatic
    fun showCosmeticUnlockNotification(context: Context?, itemName: String?) {
        if (context == null || itemName.isNullOrEmpty()) {
            return
        }
        val appContext = context.applicationContext
        createChannels(appContext)
        val dnd = SettingsActivity.isDndEnabled(appContext)

        val builder = NotificationCompat.Builder(
            appContext, if (dnd) CHANNEL_MINING_SILENT else CHANNEL_MINING
        )
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(
                appContext.getString(
                    R.string.cosmetics_unlock_notification, itemName
                )
            )
            .setContentText(appContext.getString(R.string.cosmetics_achievements))
            .setPriority(
                if (dnd) NotificationCompat.PRIORITY_LOW
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(appContext, null))
        applyDnd(builder, dnd)

        val id = UNLOCK_NOTIFICATION_BASE + ((itemName.hashCode() and 0x7fffffff) % 1000)
        notifySafely(appContext, id, builder.build())
    }

    private fun applyDnd(builder: NotificationCompat.Builder, dnd: Boolean) {
        if (dnd) {
            builder.setSound(null)
            builder.setVibrate(null)
            builder.setDefaults(0)
            builder.setOnlyAlertOnce(true)
        } else {
            builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
        }
    }

    private fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val messages = NotificationChannel(
            CHANNEL_MESSAGES, context.getString(R.string.notification_channel_messages),
            NotificationManager.IMPORTANCE_HIGH
        )
        messages.description = context.getString(
            R.string.notification_channel_messages_desc
        )
        messages.enableVibration(true)
        messages.setShowBadge(true)
        messages.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        manager.createNotificationChannel(messages)

        val messagesSilent = NotificationChannel(
            CHANNEL_MESSAGES_SILENT,
            context.getString(R.string.notification_channel_messages_silent),
            NotificationManager.IMPORTANCE_LOW
        )
        messagesSilent.description = context.getString(
            R.string.notification_channel_messages_desc
        )
        messagesSilent.setSound(null, null)
        messagesSilent.enableVibration(false)
        manager.createNotificationChannel(messagesSilent)

        val mining = NotificationChannel(
            CHANNEL_MINING, context.getString(R.string.notification_channel_mining),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        mining.description = context.getString(
            R.string.notification_channel_mining_desc
        )
        mining.enableVibration(true)
        mining.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        manager.createNotificationChannel(mining)

        val miningSilent = NotificationChannel(
            CHANNEL_MINING_SILENT,
            context.getString(R.string.notification_channel_mining_silent),
            NotificationManager.IMPORTANCE_LOW
        )
        miningSilent.description = context.getString(
            R.string.notification_channel_mining_desc
        )
        miningSilent.setSound(null, null)
        miningSilent.enableVibration(false)
        manager.createNotificationChannel(miningSilent)
    }

    private fun messageId(peerName: String?): Int {
        val hash = peerName?.hashCode() ?: 0
        return MESSAGE_NOTIFICATION_BASE + ((hash and 0x7fffffff) % 1000)
    }

    private fun openAppIntent(context: Context, peerId: String?): PendingIntent {
        val intent: Intent
        var requestCode = 0
        if (peerId.isNullOrEmpty()) {
            intent = Intent(context, MainActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        } else {
            intent = Intent(context, ChatActivity::class.java)
            intent.putExtra(ChatActivity.EXTRA_PEER_ID, peerId)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            requestCode = peerId.hashCode()
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notifySafely(context: Context, id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33
            && ContextCompat.checkSelfPermission(context, POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return
        }
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (ignored: SecurityException) {
            Log.e(TAG, "Ignored exception in NotificationHelper", ignored)
        }
    }
}
