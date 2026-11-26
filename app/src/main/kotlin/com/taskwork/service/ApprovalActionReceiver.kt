package com.taskwork.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.taskwork.safety.ApprovalCenter

/**
 * Notification action target for high-risk approvals. Using a receiver (instead of opening
 * the app first) lets the user approve or refuse from the notification shade while the
 * agent is waiting on another app's screen.
 */
class ApprovalActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val id = intent?.getLongExtra(EXTRA_REQUEST_ID, -1L) ?: return
        if (id <= 0L) return
        when (intent.action) {
            ACTION_APPROVE -> ApprovalCenter.approve(id)
            ACTION_DENY -> ApprovalCenter.deny(id)
        }
    }

    companion object {
        const val ACTION_APPROVE = "com.taskwork.action.APPROVAL_APPROVE"
        const val ACTION_DENY = "com.taskwork.action.APPROVAL_DENY"
        const val EXTRA_REQUEST_ID = "request_id"
    }
}
