package com.fernando.centraldomotorista.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fernando.centraldomotorista.MainActivity
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.ui.screens.relatorios.formatCurrency
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class InvoiceNotifier @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val ddMmFormatter = DateTimeFormatter.ofPattern("dd/MM")

    fun notifyEvents(events: List<ReminderEvent>): List<ReminderEvent> {
        if (events.isEmpty()) return emptyList()
        if (!hasNotificationPermission()) return emptyList()

        ensureChannel()
        val manager = NotificationManagerCompat.from(context)
        val delivered = mutableListOf<ReminderEvent>()

        for (event in events) {
            val title = "Lembrete de fatura"
            val body = formatMessage(event)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_route", "card_detail/${event.cardId}")
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                event.key.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            try {
                manager.notify(event.key.hashCode(), notification)
                delivered += event
            } catch (_: SecurityException) {
                // Permissão revogada entre a checagem e a publicação
            }
        }
        return delivered
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun formatMessage(event: ReminderEvent): String {
        val valor = event.remainingAmount.formatCurrency()
        return when (event.type) {
            ReminderEventType.FECHAMENTO ->
                "Fatura do cartão ${event.cardNickname} fechou: $valor. Vence em ${event.dueDate.format(ddMmFormatter)}."
            ReminderEventType.D_MENOS_N -> {
                val n = event.daysBeforeDue ?: 0
                if (n == 0) {
                    "Fatura do ${event.cardNickname} vence hoje: $valor."
                } else {
                    "Fatura do ${event.cardNickname} vence em $n dia(s): $valor."
                }
            }
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Faturas de Cartão",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Lembretes de fechamento e vencimento de faturas de cartão"
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "faturas_cartao"
    }
}
