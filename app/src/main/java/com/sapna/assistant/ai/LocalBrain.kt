package com.sapna.assistant.ai

import android.content.Context
import com.sapna.assistant.core.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A tiny rule-based "brain" for OFFLINE mode. Handles greetings, small talk,
 * time/date and a few friendly canned replies so SAPNA still feels alive with
 * no internet. Returns null when it cannot answer (caller then falls back or
 * gives a polite offline notice).
 */
object LocalBrain {

    fun answer(context: Context, raw: String): String? {
        val t = raw.lowercase(Locale.ROOT).trim()

        val name = Prefs.userName
        return when {
            t.matches(Regex(".*\\b(hello|hi|hey|namaste|namaskar|नमस्ते|हैलो|हेलो)\\b.*")) ->
                pick(
                    "नमस्ते $name! मैं सपना हूँ, बताइए क्या करना है?",
                    "Hi $name! SAPNA here, how can I help?"
                )

            t.contains("kaise ho") || t.contains("कैसी हो") || t.contains("कैसे हो") ->
                pick("मैं बिल्कुल ठीक हूँ $name, आप सुनाइए?", "I'm great, thanks! How are you?")

            t.contains("tumhara naam") || t.contains("तुम्हारा नाम") || t.contains("your name") ->
                "मेरा नाम सपना है — आपकी पर्सनल साथी।"

            t.contains("time") || t.contains("समय") || t.contains("kya baja") ->
                "अभी ${timeNow()} बजे हैं।"

            t.contains("date") || t.contains("तारीख") || t.contains("aaj kaun") ->
                "आज ${dateNow()} है।"

            t.contains("thank") || t.contains("धन्यवाद") || t.contains("shukriya") ->
                pick("कोई बात नहीं $name!", "Anytime, $name!")

            t.contains("joke") || t.contains("चुटकुला") ->
                "टीचर: गृहकार्य क्यों नहीं किया? छात्र: बिजली नहीं थी। टीचर: दिन में रोशनी थी! छात्र: तो सर, होमवर्क दिन में क्यों करें?"

            t.contains("khana") || t.contains("खाना") || t.contains("lunch") || t.contains("dinner") ->
                pick("भूख लगी है? पहले कुछ मजेदार बात करें, फिर खाना याद दिलाऊँगी।", "Time to eat? Let me remind you!")

            t.contains("kaun ho") || t.contains("कौन हो") || t.contains("who are you") ->
                "मैं सपना हूँ — आपके फोन की AI साथी। बोलिए, मैं क्या करूँ?"

            t.contains("help") || t.contains("मदद") || t.contains("kya kar sakti") ->
                "मैं ऐप खोल सकती हूँ, WhatsApp पर मैसेज भेज सकती हूँ, गाने चला सकती हूँ, फाइलें ढूँढ सकती हूँ और सवालों के जवाब दे सकती हूँ।"

            else -> null
        }
    }

    private fun pick(a: String, b: String): String =
        if (Prefs.voiceLanguage == "en") b else if (Prefs.voiceLanguage == "hi") a else
            (if (Math.random() < 0.5) a else b)

    private fun timeNow(): String =
        SimpleDateFormat("hh:mm a", Locale.US).format(Date())

    private fun dateNow(): String =
        SimpleDateFormat("EEEE, d MMMM yyyy", Locale("hi", "IN")).format(Date())
}
