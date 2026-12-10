package com.example.actions

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.parser.AppTarget
import com.example.parser.ParsedStep
import com.example.parser.PendingAction
import com.example.parser.SessionContext
import com.example.parser.SlotNormalizer
import com.example.parser.SlotType
import com.example.safety.SensitiveDataRedactor
import com.example.service.AccessibilityActionOutcome
import com.example.service.VoicePilotAccessibilityService
import com.example.service.VoicePilotNotificationListenerService
import java.net.URLEncoder

sealed interface ActionExecutionResult {
    data class Success(
        val spokenReply: String,
        val activeAppPackage: String? = null,
        val activeAppName: String? = null,
        val lastContact: String? = null,
        val lastDraft: String? = null
    ) : ActionExecutionResult

    data class NeedsConfirmation(
        val pendingAction: PendingAction,
        val spokenPrompt: String
    ) : ActionExecutionResult

    data class Failed(val spokenReason: String) : ActionExecutionResult
}

/**
 * Deterministic Android action executor.
 * Enforces confirmation gates and safety checks before irreversible or public actions.
 */
class AndroidActionExecutor(
    private val context: Context,
    private val lookupHelper: DeviceLookupHelper
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun prepareOrExecute(
        step: ParsedStep,
        remainingSteps: List<ParsedStep>,
        sessionContext: SessionContext,
        bypassConfirmation: Boolean = false
    ): ActionExecutionResult {
        if (step.requiresConfirmation && !bypassConfirmation) {
            return buildConfirmationGate(step, remainingSteps)
        }
        return executeConfirmedStep(step, sessionContext)
    }

    private fun buildConfirmationGate(
        step: ParsedStep,
        remainingSteps: List<ParsedStep>
    ): ActionExecutionResult {
        val acc = VoicePilotAccessibilityService.instance
        return when (step.intentId) {
            "send_sms" -> {
                val contactName = step.resolvedContact?.name
                    ?: step.slots[SlotType.CONTACT_NAME].orEmpty()
                val msg = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
                val prompt = "Message ready for $contactName: \"$msg\". Say send or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        exactDraftText = msg,
                        targetLabel = contactName
                    ),
                    spokenPrompt = prompt
                )
            }
            "call_contact" -> {
                val contactName = step.resolvedContact?.name
                    ?: step.slots[SlotType.CONTACT_NAME].orEmpty()
                val prompt = "Ready to call $contactName. Say confirm or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        targetLabel = contactName
                    ),
                    spokenPrompt = prompt
                )
            }
            "dial_number" -> {
                val number = step.slots[SlotType.PHONE_NUMBER].orEmpty()
                val prompt = "Ready to dial $number. Say confirm or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        targetLabel = number
                    ),
                    spokenPrompt = prompt
                )
            }
            "whatsapp_message", "telegram_message" -> {
                val appLabel = if (step.intentId == "whatsapp_message") "WhatsApp" else "Telegram"
                val contact = step.resolvedContact?.name
                    ?: step.slots[SlotType.CONTACT_NAME].orEmpty()
                val msg = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
                val prompt = "$appLabel message ready for $contact: \"$msg\". Say send or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        exactDraftText = msg,
                        targetLabel = "$appLabel • $contact"
                    ),
                    spokenPrompt = prompt
                )
            }
            "social_draft_comment" -> {
                val comment = step.slots[SlotType.COMMENT_TEXT].orEmpty()
                // Draft into active input field if Accessibility is connected, WITHOUT pressing Post
                acc?.draftCommentWithoutPosting(comment)
                val prompt = "Comment ready: \"$comment\". Say post or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        exactDraftText = comment,
                        targetLabel = "Comment Draft"
                    ),
                    spokenPrompt = prompt
                )
            }
            "ig_draft_dm" -> {
                val contact = step.slots[SlotType.CONTACT_NAME].orEmpty()
                val msg = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
                val prompt = "Instagram DM ready for $contact: \"$msg\". Say send or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        exactDraftText = msg,
                        targetLabel = "Instagram DM • $contact"
                    ),
                    spokenPrompt = prompt
                )
            }
            "tap_post_or_send" -> {
                val prompt = "Confirm posting or sending the current draft. Say post, send, or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        targetLabel = "Publish / Send"
                    ),
                    spokenPrompt = prompt
                )
            }
            "clear_text" -> {
                val prompt = "Clear the active text field? Say confirm or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        targetLabel = "Clear Text"
                    ),
                    spokenPrompt = prompt
                )
            }
            "social_like_post" -> {
                val prompt = "Like this post? Say confirm or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        targetLabel = "Like Post"
                    ),
                    spokenPrompt = prompt
                )
            }
            "social_follow_user" -> {
                val target = step.slots[SlotType.QUERY] ?: "this user"
                val prompt = "Confirm follow or unfollow action for $target. Say confirm or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        targetLabel = target
                    ),
                    spokenPrompt = prompt
                )
            }
            else -> {
                val prompt = "Confirm action: ${step.rawSegment}? Say confirm or cancel."
                ActionExecutionResult.NeedsConfirmation(
                    pendingAction = PendingAction(
                        step = step,
                        remainingSteps = remainingSteps,
                        summaryPrompt = prompt,
                        targetLabel = step.rawSegment
                    ),
                    spokenPrompt = prompt
                )
            }
        }
    }

    fun executeConfirmedStep(
        step: ParsedStep,
        sessionContext: SessionContext
    ): ActionExecutionResult {
        val acc = VoicePilotAccessibilityService.instance

        return when (step.intentId) {
            "open_app" -> launchApp(step.resolvedApp, step.slots[SlotType.APP_NAME].orEmpty())
            "open_url" -> openUrl(step.slots[SlotType.QUERY].orEmpty())
            "open_settings" -> launchSettingsIntent(Settings.ACTION_SETTINGS, "Opening Settings.")
            "open_wifi_settings" -> launchSettingsIntent(Settings.ACTION_WIFI_SETTINGS, "Opening Wi-Fi settings.")
            "open_bluetooth_settings" -> launchSettingsIntent(Settings.ACTION_BLUETOOTH_SETTINGS, "Opening Bluetooth settings.")

            "nav_back" -> requireAccessibility(acc) {
                if (it.performBack()) ActionExecutionResult.Success("Going back.")
                else ActionExecutionResult.Failed("Back action failed.")
            }
            "nav_home" -> requireAccessibility(acc) {
                if (it.performHome()) ActionExecutionResult.Success("Going home.")
                else ActionExecutionResult.Failed("Home action failed.")
            }
            "nav_recents" -> requireAccessibility(acc) {
                if (it.performRecents()) ActionExecutionResult.Success("Opening recent apps.")
                else ActionExecutionResult.Failed("Recents action failed.")
            }

            "scroll", "scroll_amount" -> requireAccessibility(acc) { service ->
                val dir = step.slots[SlotType.DIRECTION] ?: "down"
                val count = step.slots[SlotType.AMOUNT]?.toIntOrNull() ?: 1
                mapAccessibilityOutcome(service.scroll(dir, count))
            }

            "tap_target" -> requireAccessibility(acc) { service ->
                val query = step.slots[SlotType.QUERY].orEmpty()
                mapAccessibilityOutcome(service.tapByTextOrDescription(query))
            }

            "long_press_target" -> requireAccessibility(acc) { service ->
                val query = step.slots[SlotType.QUERY].orEmpty()
                mapAccessibilityOutcome(service.longPressByTextOrDescription(query))
            }

            "type_text" -> requireAccessibility(acc) { service ->
                val text = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
                mapAccessibilityOutcome(service.typeTextSafely(text))
            }

            "type_in_app" -> {
                val text = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
                val appName = step.slots[SlotType.APP_NAME].orEmpty()
                val launchRes = launchApp(step.resolvedApp, appName)
                if (launchRes is ActionExecutionResult.Failed) return launchRes
                val service = acc ?: return ActionExecutionResult.Success(
                    "Opened $appName. Enable Accessibility to auto-type \"$text\"."
                )
                // Attempt immediate type if window is already focused; otherwise inform user clearly
                when (val outcome = service.typeTextSafely(text)) {
                    is AccessibilityActionOutcome.SafetyBlocked ->
                        ActionExecutionResult.Failed(outcome.reason)
                    is AccessibilityActionOutcome.Success ->
                        ActionExecutionResult.Success(
                            spokenReply = "Opened $appName and typed text.",
                            activeAppPackage = (launchRes as? ActionExecutionResult.Success)?.activeAppPackage,
                            activeAppName = (launchRes as? ActionExecutionResult.Success)?.activeAppName
                        )
                    is AccessibilityActionOutcome.Failed ->
                        ActionExecutionResult.Success(
                            spokenReply = "Opened $appName. Tap the input field and say type $text.",
                            activeAppPackage = (launchRes as? ActionExecutionResult.Success)?.activeAppPackage,
                            activeAppName = (launchRes as? ActionExecutionResult.Success)?.activeAppName
                        )
                }
            }

            "clear_text" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.clearActiveTextSafely())
            }

            "press_enter" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.pressEnter())
            }

            "read_screen" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.readVisibleScreenSummary())
            }

            "media_play" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "Playing.")
            "media_pause" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "Paused.")
            "media_next" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track.")
            "media_previous" -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track.")
            "volume_up" -> adjustVolume(AudioManager.ADJUST_RAISE, "Volume up.")
            "volume_down" -> adjustVolume(AudioManager.ADJUST_LOWER, "Volume down.")
            "volume_mute" -> adjustVolume(AudioManager.ADJUST_MUTE, "Muted.")
            "volume_unmute" -> adjustVolume(AudioManager.ADJUST_UNMUTE, "Unmuted.")

            "call_now", "call_contact" -> {
                val targetName = step.resolvedContact?.name
                    ?: step.slots[SlotType.CONTACT_NAME].orEmpty()
                val phone = step.resolvedContact?.phoneNumber
                    ?: lookupHelper.loadContacts()
                        .firstOrNull { it.name.equals(targetName, ignoreCase = true) }
                        ?.phoneNumber
                if (phone.isNullOrBlank()) {
                    ActionExecutionResult.Failed("Contact $targetName not found.")
                } else {
                    placeCall(phone, targetName)
                }
            }

            "dial_number" -> {
                val num = step.slots[SlotType.PHONE_NUMBER].orEmpty()
                placeCall(num, num)
            }

            "send_sms" -> {
                val targetName = step.resolvedContact?.name
                    ?: step.slots[SlotType.CONTACT_NAME].orEmpty()
                val msg = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
                val phone = step.resolvedContact?.phoneNumber
                    ?: lookupHelper.loadContacts()
                        .firstOrNull { it.name.equals(targetName, ignoreCase = true) }
                        ?.phoneNumber
                if (phone.isNullOrBlank()) {
                    ActionExecutionResult.Failed("No phone number found for $targetName.")
                } else {
                    sendSmsMessage(phone, targetName, msg)
                }
            }

            "whatsapp_message" -> openMessagingApp(
                packageName = "com.whatsapp",
                appLabel = "WhatsApp",
                contactName = step.resolvedContact?.name ?: step.slots[SlotType.CONTACT_NAME].orEmpty(),
                phone = step.resolvedContact?.phoneNumber,
                message = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
            )

            "telegram_message" -> openMessagingApp(
                packageName = "org.telegram.messenger",
                appLabel = "Telegram",
                contactName = step.resolvedContact?.name ?: step.slots[SlotType.CONTACT_NAME].orEmpty(),
                phone = step.resolvedContact?.phoneNumber,
                message = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
            )

            "set_timer" -> {
                val seconds = step.slots[SlotType.DURATION]?.toIntOrNull()
                    ?: return ActionExecutionResult.Failed("Could not understand timer duration.")
                setTimer(seconds)
            }

            "set_alarm" -> {
                val query = step.slots[SlotType.QUERY].orEmpty()
                setAlarm(query)
            }

            "create_calendar_event" -> {
                val query = step.slots[SlotType.QUERY].orEmpty()
                createCalendarEvent(query)
            }

            "read_notifications" -> {
                val listener = VoicePilotNotificationListenerService.instance
                    ?: return ActionExecutionResult.Failed(
                        "Notification access is disabled. Enable it in Onboarding or System Settings."
                    )
                ActionExecutionResult.Success(listener.summarizeNotifications(context))
            }

            "ig_search" -> {
                val query = step.slots[SlotType.QUERY].orEmpty()
                if (acc == null) return ActionExecutionResult.Failed("Enable Accessibility Control to search Instagram.")
                mapAccessibilityOutcome(acc.instagramSearch(query))
            }

            "ig_open_profile" -> {
                val query = step.slots[SlotType.QUERY].orEmpty()
                if (acc == null) return ActionExecutionResult.Failed("Enable Accessibility Control first.")
                mapAccessibilityOutcome(acc.tapByTextOrDescription(query))
            }

            "ig_open_latest_post" -> requireAccessibility(acc) {
                mapAccessibilityOutcome(it.instagramOpenLatestPost())
            }

            "social_draft_comment" -> requireAccessibility(acc) { service ->
                val comment = step.slots[SlotType.COMMENT_TEXT].orEmpty()
                val drafted = service.draftCommentWithoutPosting(comment)
                if (drafted is AccessibilityActionOutcome.SafetyBlocked) {
                    return@requireAccessibility ActionExecutionResult.Failed(drafted.reason)
                }
                val posted = service.tapConfirmedPostOrSend()
                if (posted is AccessibilityActionOutcome.Success) {
                    ActionExecutionResult.Success("Posted.")
                } else {
                    ActionExecutionResult.Success("Comment drafted. Tap Post in the app if the Post button was not visible.")
                }
            }

            "ig_draft_dm" -> {
                val contact = step.slots[SlotType.CONTACT_NAME].orEmpty()
                val msg = step.slots[SlotType.MESSAGE_TEXT].orEmpty()
                if (acc == null) {
                    launchApp(AppTarget("Instagram", "com.instagram.android"), "Instagram")
                } else {
                    acc.typeTextSafely(msg)
                    acc.tapConfirmedPostOrSend()
                    ActionExecutionResult.Success("Sent Instagram DM to $contact.")
                }
            }

            "tt_next_video", "tt_next_video_amount" -> requireAccessibility(acc) { service ->
                val count = step.slots[SlotType.AMOUNT]?.toIntOrNull() ?: 1
                mapAccessibilityOutcome(service.swipeFeed(next = true, count = count))
            }

            "tt_previous_video", "tt_previous_video_amount" -> requireAccessibility(acc) { service ->
                val count = step.slots[SlotType.AMOUNT]?.toIntOrNull() ?: 1
                mapAccessibilityOutcome(service.swipeFeed(next = false, count = count))
            }

            "tt_open_comments" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.openCommentsDrawer())
            }

            "tt_pause_play" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.tapScreenCenter())
            }

            "contextual_search" -> {
                val query = step.slots[SlotType.QUERY].orEmpty()
                val activePkg = sessionContext.activeAppPackage ?: acc?.let {
                    VoicePilotAccessibilityService.activePackageName.value
                }
                if (activePkg == "com.instagram.android" && acc != null) {
                    mapAccessibilityOutcome(acc.instagramSearch(query))
                } else if ((activePkg == "com.zhiliaoapp.musically" || activePkg == "com.ss.android.ugc.trill") && acc != null) {
                    acc.tapByTextOrDescription("Search")
                    mapAccessibilityOutcome(acc.typeTextSafely(query))
                } else {
                    val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
                        putExtra(SearchManager.QUERY, query)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                        .fold(
                            onSuccess = { ActionExecutionResult.Success("Searching for $query.") },
                            onFailure = { ActionExecutionResult.Failed("No search handler available.") }
                        )
                }
            }

            "tap_post_or_send" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.tapConfirmedPostOrSend())
            }

            "social_like_post" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.tapByTextOrDescription("Like"))
            }

            "social_follow_user" -> requireAccessibility(acc) { service ->
                val label = if (step.normalizedSegment.startsWith("unfollow")) "Following" else "Follow"
                mapAccessibilityOutcome(service.tapByTextOrDescription(label))
            }

            "delete_data" -> requireAccessibility(acc) { service ->
                mapAccessibilityOutcome(service.tapByTextOrDescription("Delete"))
            }

            else -> ActionExecutionResult.Failed("Unsupported command ${step.intentId}.")
        }
    }

    private fun launchApp(resolved: AppTarget?, rawName: String): ActionExecutionResult {
        val target = resolved ?: lookupHelper.loadInstalledLaunchableApps().firstOrNull {
            it.label.equals(rawName, ignoreCase = true) ||
                it.label.lowercase().contains(rawName.lowercase())
        } ?: return ActionExecutionResult.Failed("Could not find installed app \"$rawName\".")

        val launchIntent = context.packageManager.getLaunchIntentForPackage(target.packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: return ActionExecutionResult.Failed("${target.label} cannot be launched directly.")

        return runCatching {
            context.startActivity(launchIntent)
            ActionExecutionResult.Success(
                spokenReply = "Opening ${target.label}.",
                activeAppPackage = target.packageName,
                activeAppName = target.label
            )
        }.getOrElse {
            ActionExecutionResult.Failed("Failed to launch ${target.label}.")
        }
    }

    private fun openUrl(rawQuery: String): ActionExecutionResult {
        val cleaned = rawQuery.trim().replace(" ", "")
        if (cleaned.isEmpty()) return ActionExecutionResult.Failed("No website specified.")
        val url = if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            cleaned
        } else {
            "https://$cleaned"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ActionExecutionResult.Success("Opening $cleaned.")
        }.getOrElse {
            ActionExecutionResult.Failed("No browser available to open $cleaned.")
        }
    }

    private fun launchSettingsIntent(action: String, reply: String): ActionExecutionResult {
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return runCatching {
            context.startActivity(intent)
            ActionExecutionResult.Success(reply)
        }.getOrElse {
            ActionExecutionResult.Failed("Unable to open settings.")
        }
    }

    private fun dispatchMediaKey(keyCode: Int, reply: String): ActionExecutionResult {
        val eventTime = SystemClock.uptimeMillis()
        val down = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0)
        audioManager.dispatchMediaKeyEvent(down)
        audioManager.dispatchMediaKeyEvent(up)
        return ActionExecutionResult.Success(reply)
    }

    private fun adjustVolume(direction: Int, reply: String): ActionExecutionResult {
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
        return ActionExecutionResult.Success(reply)
    }

    private fun placeCall(phoneNumber: String, label: String): ActionExecutionResult {
        val clean = SensitiveDataRedactor.redactForSpeech(phoneNumber)
        val hasCallPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(phoneNumber)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val prefix = if (hasCallPerm) "Calling" else "Opening dialer for"
            ActionExecutionResult.Success("$prefix $label.", lastContact = clean)
        }.getOrElse {
            ActionExecutionResult.Failed("Unable to place call to $label.")
        }
    }

    private fun sendSmsMessage(phoneNumber: String, contactName: String, message: String): ActionExecutionResult {
        val hasSms = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasSms) {
            // Fallback to ACTION_SENDTO SMS composer intent if SEND_SMS not granted
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phoneNumber)}")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(intent)
                ActionExecutionResult.Success("Opened SMS draft for $contactName.")
            }.getOrElse {
                ActionExecutionResult.Failed("SMS permission is required to send texts.")
            }
        }

        return runCatching {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(message)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(phoneNumber, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(phoneNumber, null, message, null, null)
            }
            ActionExecutionResult.Success("Sent text to $contactName.", lastContact = contactName)
        }.getOrElse {
            ActionExecutionResult.Failed("Failed to send SMS to $contactName.")
        }
    }

    private fun openMessagingApp(
        packageName: String,
        appLabel: String,
        contactName: String,
        phone: String?,
        message: String
    ): ActionExecutionResult {
        val isInstalled = runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
        if (!isInstalled) {
            return ActionExecutionResult.Failed("$appLabel is not installed.")
        }

        val intent = if (packageName == "com.whatsapp" && !phone.isNullOrBlank()) {
            val digits = phone.filter { it.isDigit() }
            val encoded = URLEncoder.encode(message, "UTF-8")
            Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits?text=$encoded")).apply {
                setPackage(packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
                setPackage(packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        return runCatching {
            context.startActivity(intent)
            ActionExecutionResult.Success(
                spokenReply = "Opened $appLabel draft for $contactName.",
                activeAppPackage = packageName,
                activeAppName = appLabel,
                lastContact = contactName
            )
        }.getOrElse {
            ActionExecutionResult.Failed("Could not open $appLabel.")
        }
    }

    private fun setTimer(seconds: Int): ActionExecutionResult {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val mins = seconds / 60
            val rem = seconds % 60
            val label = when {
                mins > 0 && rem == 0 -> "$mins minute${if (mins == 1) "" else "s"}"
                mins > 0 -> "$mins minutes $rem seconds"
                else -> "$seconds seconds"
            }
            ActionExecutionResult.Success("Timer set for $label.")
        }.getOrElse {
            ActionExecutionResult.Failed("No clock app available to set timer.")
        }
    }

    private fun setAlarm(query: String): ActionExecutionResult {
        val parsed = SlotNormalizer.parseAlarmTime(query)
            ?: return ActionExecutionResult.Failed("Could not parse alarm time \"$query\". Try 7:30 am.")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, parsed.first)
            putExtra(AlarmClock.EXTRA_MINUTES, parsed.second)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            val mm = parsed.second.toString().padStart(2, '0')
            ActionExecutionResult.Success("Alarm set for ${parsed.first}:$mm.")
        }.getOrElse {
            ActionExecutionResult.Failed("No clock app available to set alarm.")
        }
    }

    private fun createCalendarEvent(title: String): ActionExecutionResult {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ActionExecutionResult.Success("Opening calendar event for $title.")
        }.getOrElse {
            ActionExecutionResult.Failed("No calendar app available.")
        }
    }

    private inline fun requireAccessibility(
        service: VoicePilotAccessibilityService?,
        block: (VoicePilotAccessibilityService) -> ActionExecutionResult
    ): ActionExecutionResult {
        return if (service == null) {
            ActionExecutionResult.Failed("Enable Accessibility Control in Permissions Setup first.")
        } else {
            block(service)
        }
    }

    private fun mapAccessibilityOutcome(outcome: AccessibilityActionOutcome): ActionExecutionResult {
        return when (outcome) {
            is AccessibilityActionOutcome.Success -> ActionExecutionResult.Success(outcome.message)
            is AccessibilityActionOutcome.SafetyBlocked -> ActionExecutionResult.Failed(outcome.reason)
            is AccessibilityActionOutcome.Failed -> ActionExecutionResult.Failed(outcome.reason)
        }
    }
}
