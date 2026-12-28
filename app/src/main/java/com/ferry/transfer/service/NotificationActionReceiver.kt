package com.ferry.transfer.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ferry.transfer.core.FerryController

/** 通知栏按钮：接受 / 拒绝来件、关闭 Ferry。 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_STOP -> FerryController.setEnabled(context, false)
            ACTION_ACCEPT -> FerryController.acceptOffer(context, intent.getLongExtra("offer", -1L))
            ACTION_REJECT -> FerryController.rejectOffer(context, intent.getLongExtra("offer", -1L))
        }
    }

    companion object {
        const val ACTION_STOP = "com.ferry.transfer.action.STOP"
        const val ACTION_ACCEPT = "com.ferry.transfer.action.ACCEPT"
        const val ACTION_REJECT = "com.ferry.transfer.action.REJECT"
    }
}