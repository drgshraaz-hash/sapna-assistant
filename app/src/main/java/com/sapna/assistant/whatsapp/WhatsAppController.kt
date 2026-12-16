package com.sapna.assistant.whatsapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.sapna.assistant.automation.AutomationController
import com.sapna.assistant.automation.SapnaAccessibilityService
import com.sapna.assistant.core.ContactsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * Drives WhatsApp hands-free. Contact resolution uses the Contacts provider,
 * chat opening uses WhatsApp's official `wa.me` deep link, and the actual
 * "send" / "call" / "record" taps are performed through the Accessibility
 * Service (which the user must explicitly enable).
 *
 * All methods return a short status string that is spoken back to the user.
 */
object WhatsAppController {

    const val PKG = "com.whatsapp"
    const val PKG_BUSINESS = "com.whatsapp.w4b"

    private const val ID_SEND = "send"
    private const val ID_ENTRY = "entry"
    private const val ID_SEARCH_INPUT = "search_input"
    private const val ID_VOICE_CALL = "voice_call_btn"
    private const val ID_VIDEO_CALL = "video_call_btn"
    private const val ID_MIC = "audio_record_btn"

    // ------------------------------------------------------------- public API

    suspend fun sendMessage(context: Context, contact: String, message: String): String =
        withContext(Dispatchers.Default) {
            val number = resolveNumber(context, contact)
            if (number != null) {
                openChatByNumber(context, number, message)
                delay(2600)
                if (AutomationController.waitAndClickByIdShort(ID_SEND, 4000)) {
                    return@withContext "हो गया! $contact को WhatsApp पर मैसेज भेज दिया।"
                }
                if (AutomationController.waitAndClickByText("Send", 2500)) {
                    return@withContext "मैसेज $contact को भेज दिया।"
                }
                return@withContext "मैसेज तैयार है $contact के चैट में — बस send दबाना है।"
            }
            // No phone number — drive WhatsApp's UI to find the contact by name.
            if (!AutomationController.isReady()) {
                return@withContext "मुझे WhatsApp UI चलाने के लिए Accessibility permission चाहिए।"
            }
            openWhatsApp(context)
            delay(2200)
            if (!clickSearch()) return@withContext "WhatsApp में खोज नहीं मिली, $contact नहीं ढूँढ पाई।"
            delay(400)
            AutomationController.waitAndType(contact, ID_SEARCH_INPUT, 4000)
            delay(1600)
            if (!AutomationController.waitAndClickByText(contact, 3000)) {
                return@withContext "$contact नाम का कोई चैट नहीं मिला।"
            }
            delay(1500)
            if (!AutomationController.waitAndType(message, ID_ENTRY, 4000)) {
                return@withContext "$contact का चैट खुला, पर मैसेज बॉक्स नहीं मिला।"
            }
            delay(400)
            if (AutomationController.waitAndClickByIdShort(ID_SEND, 3000)) {
                "$contact को मैसेज भेज दिया।"
            } else {
                "मैसेज लिख दिया, send दबाना बाकी है।"
            }
        }

    suspend fun shareFile(
        context: Context,
        contact: String,
        uri: Uri,
        mime: String,
        caption: String? = null
    ): String = withContext(Dispatchers.Default) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!caption.isNullOrBlank()) putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage(if (isBusinessInstalled(context)) PKG_BUSINESS else PKG)
        }
        val launched = runCatching { context.startActivity(intent) }.isSuccess
        if (!launched) return@withContext "WhatsApp नहीं खुल पाया।"
        delay(2600)
        // Try to auto-pick the contact in WhatsApp's share sheet.
        if (AutomationController.waitAndClickByText(contact, 3000)) {
            delay(1200)
            AutomationController.waitAndClickByIdShort(ID_SEND, 3000)
            "फाइल $contact को भेज दी।"
        } else {
            "फाइल शेयर शीट खुल गई — $contact चुनकर send कर दें।"
        }
    }

    suspend fun call(context: Context, contact: String, video: Boolean = false): String =
        withContext(Dispatchers.Default) {
            val number = resolveNumber(context, contact)
            if (number != null) {
                openChatByNumber(context, number, null)
                delay(3000)
                val id = if (video) ID_VIDEO_CALL else ID_VOICE_CALL
                if (AutomationController.waitAndClickByIdShort(id, 4000)) {
                    return@withContext "$contact को WhatsApp ${if (video) "video" else "voice"} call लगा रही हूँ।"
                }
                if (!video && AutomationController.waitAndClickByText("Voice call", 2500)) {
                    return@withContext "$contact को WhatsApp call लगा रही हूँ।"
                }
            }
            if (!AutomationController.isReady())
                return@withContext "कॉल शुरू करने के लिए Accessibility permission चाहिए।"
            "चैट खोल दिया, कॉल बटन नहीं मिला — $contact के चैट में 📞 दबाएँ।"
        }

    suspend fun readChat(context: Context, contact: String?): String =
        withContext(Dispatchers.Default) {
            if (contact != null) {
                val number = resolveNumber(context, contact)
                if (number != null) {
                    openChatByNumber(context, number, null)
                } else {
                    openWhatsApp(context)
                    delay(2000)
                    clickSearch()
                    AutomationController.waitAndType(contact, ID_SEARCH_INPUT, 4000)
                    delay(1500)
                    AutomationController.waitAndClickByText(contact, 3000)
                }
                delay(2600)
            } else if (!isWhatsAppForeground()) {
                openWhatsApp(context)
                delay(2500)
            }
            val svc = SapnaAccessibilityService.instance
                ?: return@withContext "पढ़ने के लिए Accessibility permission चाहिए।"
            val text = svc.screenText()
            if (text.isBlank()) "इस चैट में पढ़ने लायक कुछ नहीं मिला।" else text
        }

    suspend fun sendVoiceMessage(context: Context, contact: String): String =
        withContext(Dispatchers.Default) {
            val number = resolveNumber(context, contact)
            if (number == null) return@withContext searchFirstThenVoice(context, contact)
            openChatByNumber(context, number, null)
            delay(2800)
            if (SapnaAccessibilityService.instance == null)
                return@withContext "वॉइस मैसेज के लिए Accessibility permission चाहिए।"
            val mic = AutomationController.waitForNode(4000) { svc ->
                svc.findByViewIdShort(ID_MIC)
                    ?: svc.allNodes().firstOrNull { n ->
                        val d = (n.contentDescription?.toString() ?: "").lowercase()
                        d.contains("voice") || d.contains("record")
                    }
            } ?: return@withContext "माइक बटन नहीं मिला।"
            val rect = android.graphics.Rect()
            mic.getBoundsInScreen(rect)
            if (rect.width() <= 0 || rect.height() <= 0) return@withContext "माइक बटन की जगह नहीं मिली।"
            // Hold the mic to record a short voice note.
            AutomationController.longPress(
                rect.centerX().toFloat(), rect.centerY().toFloat(), 2500
            )
            delay(3000)
            "$contact को वॉइस मैसेज रिकॉर्ड करके भेज दिया।"
        }

    private suspend fun searchFirstThenVoice(context: Context, contact: String): String {
        if (!AutomationController.isReady()) return "वॉइस मैसेज के लिए Accessibility permission चाहिए।"
        openWhatsApp(context); delay(2000)
        clickSearch()
        AutomationController.waitAndType(contact, ID_SEARCH_INPUT, 4000)
        delay(1500)
        AutomationController.waitAndClickByText(contact, 3000)
        delay(2000)
        val node = AutomationController.waitForNode(4000) { it.findByViewIdShort(ID_MIC) }
            ?: return "$contact नहीं मिला, वॉइस मैसेज नहीं भेज पाई।"
        val rect = android.graphics.Rect(); node.getBoundsInScreen(rect)
        AutomationController.longPress(rect.centerX().toFloat(), rect.centerY().toFloat(), 2500)
        delay(3000)
        return "$contact को वॉइस मैसेज भेज दिया।"
    }

    fun openWhatsApp(context: Context): Boolean {
        val pkg = if (isBusinessInstalled(context)) PKG_BUSINESS else PKG
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: context.packageManager.getLaunchIntentForPackage(PKG)
            ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launch) }.isSuccess
    }

    fun isInstalled(context: Context): Boolean =
        isBusinessInstalled(context) || runCatching { context.packageManager.getPackageInfo(PKG, 0) }.isSuccess

    // ------------------------------------------------------------- internals

    private fun isBusinessInstalled(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(PKG_BUSINESS, 0) }.isSuccess

    private fun isWhatsAppForeground(): Boolean =
        SapnaAccessibilityService.instance?.currentPackage() in listOf(PKG, PKG_BUSINESS)

    private suspend fun clickSearch(): Boolean {
        // WhatsApp's search icon varies: try view id then content description.
        if (AutomationController.waitAndClickByIdShort("menuitem_search", 2500)) return true
        if (AutomationController.waitAndClickByIdShort("menuitem_search_action", 2000)) return true
        if (AutomationController.waitAndClickByText("Search", 2000)) return true
        return AutomationController.waitForNode(2000) { svc ->
            svc.allNodes().firstOrNull {
                (it.contentDescription?.toString() ?: "").contains("earch", true)
            }
        } != null
    }

    private fun resolveNumber(context: Context, contact: String): String? {
        val match = ContactsHelper.findContact(context, contact) ?: return null
        val digits = match.number.replace(Regex("[^0-9+]"), "").trimStart('+')
        return if (digits.length >= 8) digits else null
    }

    private fun openChatByNumber(context: Context, digits: String, message: String?): Boolean {
        val encoded = message?.let { URLEncoder.encode(it, "UTF-8") } ?: ""
        val url = if (message != null) "https://wa.me/$digits?text=$encoded" else "https://wa.me/$digits"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage(if (isBusinessInstalled(context)) PKG_BUSINESS else PKG)
        }
        var ok = runCatching { context.startActivity(intent) }.isSuccess
        if (!ok) {
            ok = runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.isSuccess
        }
        return ok
    }
}
