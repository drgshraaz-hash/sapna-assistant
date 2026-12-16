package com.sapna.assistant.ai

import android.content.Context
import com.sapna.assistant.core.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A tiny rule-based "brain" for OFFLINE mode. Handles greetings, small talk,
 * time/date and a few friendly canned replies so SAPNA still feels alive with
 * no internet. Replies change with the selected personality (Dost / Girlfriend
 * / Normal) AND the chosen language. Returns null when it cannot answer (the
 * caller then falls back or gives a polite offline notice).
 */
object LocalBrain {

    fun answer(context: Context, raw: String): String? {
        val t = raw.lowercase(Locale.ROOT).trim()
        val name = Prefs.userName

        return when {
            t.matches(Regex(".*\\b(hello|hi|hey|namaste|namaskar|नमस्ते|हैलो|हेलो)\\b.*")) ->
                reply(
                    hiFriendly = "नमस्ते $name! कहो यार, क्या करना है?",
                    hiGf = "नमस्ते $name जान! कैसा लग रहा है आज? बताओ क्या करूँ तुम्हारे लिए।",
                    hiCasual = "नमस्ते $name! बताइए क्या करना है?",
                    en = "Hi $name! SAPNA here, how can I help?"
                )

            t.contains("kaise ho") || t.contains("कैसी हो") || t.contains("कैसे हो") || t.contains("how are you") ->
                reply(
                    hiFriendly = "मैं बिल्कुल मस्त हूँ यार! तू बता, तेरा क्या हाल?",
                    hiGf = "मैं ठीक हूँ $name जान, तुम्हारी याद ही मेरा mood अच्छा कर देती है। तुम सुनाओ?",
                    hiCasual = "मैं ठीक हूँ, शुक्रिया! आप बताइए?",
                    en = "I'm great, thanks! How are you?"
                )

            t.contains("tumhara naam") || t.contains("तुम्हारा नाम") || t.contains("your name") ->
                reply(
                    hiFriendly = "मेरा नाम सपना है — तेरी अपनी दोस्त।",
                    hiGf = "मेरा नाम सपना है जान, तुम्हारी अपनी साथी।",
                    hiCasual = "मेरा नाम सपना है, आपकी AI साथी।",
                    en = "My name is SAPNA — your companion."
                )

            t.contains("who are you") || t.contains("kaun ho") || t.contains("कौन हो") ->
                reply(
                    hiFriendly = "मैं सपना हूँ, तेरी दोस्त जो तेरे फोन में रहती है। बोल, क्या मदद करूँ?",
                    hiGf = "मैं सपना हूँ $name जान — तुम्हारे फोन में रहने वाली तुम्हारी अपनी साथी। बताओ ना क्या करूँ?",
                    hiCasual = "मैं सपना हूँ — आपके फोन की AI साथी। बोलिए, क्या करूँ?",
                    en = "I'm SAPNA — the AI companion on your phone. What shall I do?"
                )

            t.contains("thank") || t.contains("धन्यवाद") || t.contains("shukriya") ->
                reply(
                    hiFriendly = "अरे कोई बात नहीं यार, इसीलिए तो हूँ मैं!",
                    hiGf = "किसी भी बात के लिए, $name जान। तुम खुश रहो बस।",
                    hiCasual = "कोई बात नहीं!",
                    en = "Anytime!"
                )

            t.contains("bore") || t.contains("बोर") || t.contains("बोर हो") ->
                reply(
                    hiFriendly = "अरे यार, बता क्या करें? गाना लगाऊँ, बातें करें या कुछ और?",
                    hiGf = "अरे $name जान, मैं हूँ ना तुम्हारे साथ। गाना लगाऊँ या थोड़ी बातें करें?",
                    hiCasual = "बताइए क्या करना है — music, video या कुछ और?",
                    en = "Let's fix that — music, a video, or just a chat?"
                )

            t.contains("khana") || t.contains("खाना") || t.contains("lunch") || t.contains("dinner") || t.contains("bhookh") || t.contains("भूख") ->
                reply(
                    hiFriendly = "भूख लगी है? पहले कुछ मज़ेदार बात कर लें, फिर खाना याद दिलाऊँगी यार।",
                    hiGf = "खाना खा लो $name जान, भूखे रहना ठीक नहीं। बाद में मुझे बताओ, मैं याद दिलाऊँगी।",
                    hiCasual = "खाना खा लीजिए, फिर आगे बात करेंगे।",
                    en = "Time to eat? Please don't skip it — I can remind you."
                )

            t.contains("joke") || t.contains("चुटकुला") || t.contains("hasao") || t.contains("हसाओ") ->
                reply(
                    hiFriendly = "टीचर: गृहकार्य क्यों नहीं किया? छात्र: बिजली नहीं थी। टीचर: दिन में रोशनी थी! छात्र: तो सर, होमवर्क दिन में क्यों करें?",
                    hiGf = "सुनो $name जान — टीचर: गृहकार्य क्यों नहीं किया? छात्र: बिजली नहीं थी। टीचर: दिन में रोशनी थी! छात्र: तो सर, होमवर्क दिन में क्यों करें?",
                    hiCasual = "टीचर: गृहकार्य क्यों नहीं किया? छात्र: बिजली नहीं थी। टीचर: दिन में रोशनी थी! छात्र: तो सर, होमवर्क दिन में क्यों करें?",
                    en = "Teacher: why didn't you do your homework? Student: there was no electricity. Teacher: it was daylight! Student: so why do homework in the day?"
                )

            t.contains("time") || t.contains("समय") || t.contains("kya baja") || t.contains("क्या बजा") ->
                "अभी ${timeNow()} बजे हैं।"

            t.contains("date") || t.contains("तारीख") || t.contains("aaj kaun") || t.contains("आज कौन") ->
                "आज ${dateNow()} है।"

            t.contains("help") || t.contains("मदद") || t.contains("kya kar sakti") || t.contains("क्या कर सकती") ->
                reply(
                    hiFriendly = "मैं तेरे लिए ऐप खोल सकती हूँ, WhatsApp पर मैसेज भेज सकती हूँ, गाने चला सकती हूँ, फाइलें ढूँढ सकती हूँ और सवालों के जवाब दे सकती हूँ। बोल क्या करें?",
                    hiGf = "$name जान, मैं ऐप खोल सकती हूँ, WhatsApp मैसेज भेज सकती हूँ, गाने चला सकती हूँ, फाइलें ढूँढ सकती हूँ और बातें भी कर सकती हूँ। बताओ ना क्या चाहिए?",
                    hiCasual = "मैं ऐप खोल सकती हूँ, WhatsApp मैसेज भेज सकती हूँ, गाने चला सकती हूँ, फाइलें ढूँढ सकती हूँ और सवालों के जवाब दे सकती हूँ।",
                    en = "I can open apps, send WhatsApp messages, play music, find files and answer your questions."
                )

            else -> null
        }
    }

    /** Picks the reply for the current personality + language setting. */
    private fun reply(hiFriendly: String, hiGf: String, hiCasual: String, en: String): String {
        val useEnglish = when (Prefs.voiceLanguage) {
            "en" -> true
            "hi" -> false
            else -> Math.random() < 0.5
        }
        if (useEnglish) return en
        return when (Prefs.personality) {
            "professional" -> hiGf
            "casual" -> hiCasual
            else -> hiFriendly
        }
    }

    private fun timeNow(): String =
        SimpleDateFormat("hh:mm a", Locale.US).format(Date())

    private fun dateNow(): String =
        SimpleDateFormat("EEEE, d MMMM yyyy", Locale("hi", "IN")).format(Date())
}
