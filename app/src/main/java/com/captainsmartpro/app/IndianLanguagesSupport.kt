package com.captainsmartpro.app

import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Captain Smart Pro — Complete Indian Languages Support Module
 * Features:
 * 1. English + 22 Scheduled Indian Languages
 * 2. Safe TTS Voice Speaking with automatic fallback (Hindi / English)
 * 3. Language-agnostic Accept / Match / Confirm keywords for Rapido, Ola, Uber
 * 4. Welcome & Ride Accepted messages in regional languages
 */
object IndianLanguagesSupport {

    data class LanguageOption(
        val code: String,
        val name: String,
        val displayName: String,
        val locale: Locale,
        val welcomeMsg: String,
        val rideAcceptedMsg: String,
        val autoAcceptOnMsg: String,
        val autoAcceptOffMsg: String
    )

    val allLanguages: List<LanguageOption> = listOf(
        LanguageOption("en", "English", "English", Locale("en", "IN"),
            "Welcome, heartiest welcome to Captain Smart Pro",
            "Ride accepted", "Auto accept on", "Auto accept off"),
        LanguageOption("hi", "Hindi", "हिंदी (Hindi)", Locale("hi", "IN"),
            "Welcome, Captain Smart Pro में आपका दिल से स्वागत है",
            "राइड एक्सेप्ट हो गई", "ऑटो एक्सेप्ट चालू", "ऑटो एक्सेप्ट बंद"),
        LanguageOption("as", "Assamese", "অসমীয়া (Assamese)", Locale("as", "IN"),
            "Welcome, Captain Smart Pro লৈ আপোনাক আন্তৰিক স্বাগতম",
            "ৰাইড গ্ৰহণ কৰা হ'ল", "অটো একচেপ্ট অন", "অটো একচেপ্ট অফ"),
        LanguageOption("bn", "Bengali", "বাংলা (Bengali)", Locale("bn", "IN"),
            "Welcome, Captain Smart Pro-তে আপনাকে আন্তরিক স্বাগতম",
            "রাইড গ্রহণ করা হয়েছে", "অটো অ্যাকসেপ্ট চালু", "অটো অ্যাকসেপ্ট বন্ধ"),
        LanguageOption("ta", "Tamil", "தமிழ் (Tamil)", Locale("ta", "IN"),
            "Welcome, Captain Smart Pro-க்கு உங்களை மனமார்ந்த வரவேற்கிறோம்",
            "பயணம் ஏற்கப்பட்டது", "ஆட்டோ ஏற்கும் ஆன்", "ஆட்டோ ஏற்கும் ஆஃப்"),
        LanguageOption("te", "Telugu", "తెలుగు (Telugu)", Locale("te", "IN"),
            "Welcome, Captain Smart Pro కు మీకు హృదయపూర్వక స్వాగతం",
            "రైడ్ అంగీకరించబడింది", "ఆటో యాక్సెప్ట్ ఆన్", "ఆటో యాక్సెప్ట్ ఆఫ్"),
        LanguageOption("ml", "Malayalam", "മലയാളം (Malayalam)", Locale("ml", "IN"),
            "Welcome, Captain Smart Pro-ലേക്ക് ഹൃദയംഗമമായ സ്വാഗതം",
            "റൈഡ് സ്വീകരിച്ചു", "ഓട്ടോ അക്സെപ്റ്റ് ഓൺ", "ഓട്ടോ അക്സെപ്റ്റ് ഓഫ്"),
        LanguageOption("kn", "Kannada", "ಕನ್ನಡ (Kannada)", Locale("kn", "IN"),
            "Welcome, Captain Smart Pro ಗೆ ನಿಮಗೆ ಹೃತ್ಪೂರ್ವಕ ಸ್ವಾಗತ",
            "ರೈಡ್ ಸ್ವೀಕರಿಸಲಾಗಿದೆ", "ಆಟೋ ಅಕ್ಸೆಪ್ಟ್ ಆನ್", "ಆಟೋ ಅಕ್ಸೆಪ್ಟ್ ಆಫ್"),
        LanguageOption("mr", "Marathi", "मराठी (Marathi)", Locale("mr", "IN"),
            "Welcome, Captain Smart Pro मध्ये तुमचे मनापासून स्वागत आहे",
            "राइड स्वीकारली गेली", "ऑटो एक्सेप्ट चालू", "ऑटो एक्सेप्ट बंद"),
        LanguageOption("gu", "Gujarati", "ગુજરાતી (Gujarati)", Locale("gu", "IN"),
            "Welcome, Captain Smart Pro માં તમારું હાર્દિક સ્વાગત છે",
            "રાઈડ સ્વીકારવામાં આવી", "ઓટો એક્સેપ્ટ ચાલુ", "ઓટો એક્સેપ્ટ બંધ"),
        LanguageOption("pa", "Punjabi", "ਪੰਜਾਬੀ (Punjabi)", Locale("pa", "IN"),
            "Welcome, Captain Smart Pro ਵਿੱਚ ਤੁਹਾਡਾ ਦਿਲੋਂ ਸਵਾਗਤ ਹੈ",
            "ਰਾਈਡ ਸਵੀਕਾਰ ਕੀਤੀ ਗਈ", "ਆਟੋ ਐਕਸੈਪਟ ਚਾਲੂ", "ਆਟੋ ਐਕਸੈਪਟ ਬੰਦ"),
        LanguageOption("or", "Odia", "ଓଡ଼ିଆ (Odia)", Locale("or", "IN"),
            "Welcome, Captain Smart Pro କୁ ଆପଣଙ୍କୁ ହାର୍ଦ୍ଦିକ ସ୍ୱାଗତ",
            "ରାଇଡ୍ ଗ୍ରହଣ କରାଗଲା", "ଅଟୋ ଆକ୍ସେପ୍ଟ ଅନ୍", "ଅଟୋ ଆକ୍ସେପ୍ଟ ଅଫ୍"),
        LanguageOption("ur", "Urdu", "اردو (Urdu)", Locale("ur", "IN"),
            "Welcome, Captain Smart Pro میں آپ کا دل سے استقبال ہے",
            "رائیڈ قبول ہو گئی", "آٹو ایکسیپٹ آن", "آٹو ایکسیپٹ آف"),
        LanguageOption("ne", "Nepali", "नेपाली (Nepali)", Locale("ne", "IN"),
            "Welcome, Captain Smart Pro मा तपाईंलाई हार्दिक स्वागत छ",
            "राइड स्वीकार गरियो", "अटो एक्सेप्ट अन", "अटो एक्सेप्ट अफ"),
        LanguageOption("sa", "Sanskrit", "संस्कृतम् (Sanskrit)", Locale("sa", "IN"),
            "Welcome, Captain Smart Pro मध्ये भवतः स्वागतम्",
            "यात्रा स्वीकृता", "स्वयंसम्मतं चालू", "स्वयंसम्मतं स्थगितम्"),
        LanguageOption("mai", "Maithili", "मैथिली (Maithili)", Locale("hi", "IN"),
            "Welcome, Captain Smart Pro मे अहाँक हार्दिक स्वागत अछि",
            "राइड स्वीकार भेल", "ऑटो एक्सेप्ट चालू", "ऑटो एक्सेप्ट बंद"),
        LanguageOption("kok", "Konkani", "कोंकणी (Konkani)", Locale("mr", "IN"),
            "Welcome, Captain Smart Pro मदी तुमचें स्वागत आसा",
            "राइड स्वीकारली", "ऑटो एक्सेप्ट चालू", "ऑटो एक्सेप्ट बंद"),
        LanguageOption("sd", "Sindhi", "सिंधी (Sindhi)", Locale("hi", "IN"),
            "Welcome, Captain Smart Pro ۾ توهان جو استقبال آهي",
            "رائيڊ قبول ٿي وئي", "آٽو ايڪسيپٽ آن", "آٽو ايڪسيپٽ آف"),
        LanguageOption("ks", "Kashmiri", "کٲشُر (Kashmiri)", Locale("ur", "IN"),
            "Welcome, Captain Smart Pro منز چھُو स्वागत",
            "رائیڈ قبول گیہ", "آٹو آن", "آٹو آف"),
        LanguageOption("doi", "Dogri", "डोगरी (Dogri)", Locale("hi", "IN"),
            "Welcome, Captain Smart Pro च तुंदा स्वागत ऐ",
            "राइड मंजूर होई गेई", "ऑटो चालू", "ऑटो बंद"),
        LanguageOption("mni", "Manipuri", "মৈতৈলোন্ (Manipuri)", Locale("bn", "IN"),
            "Welcome, Captain Smart Pro দা তরাম্না ওকচরি",
            "রাইড লৌশিল্লে", "অটো ওন", "অটো ওফ"),
        LanguageOption("brx", "Bodo", "बड़ो (Bodo)", Locale("hi", "IN"),
            "Welcome, Captain Smart Pro आव नोंथांखौ बरायबाय",
            "राइड आजावबाय", "अटो अन", "अटो अफ"),
        LanguageOption("sat", "Santali", "ᱥᱟᱱᱛᱟᱲᱤ (Santali)", Locale("hi", "IN"),
            "Welcome, Captain Smart Pro रे आम सार्हाव",
            "Ride accepted", "Auto accept on", "Auto accept off")
    )

    /**
     * Find language by name or code safely.
     */
    fun resolveOption(langOrName: String?): LanguageOption {
        val clean = langOrName?.trim().orEmpty()
        if (clean.isEmpty()) return allLanguages.first()
        return allLanguages.firstOrNull {
            it.name.equals(clean, ignoreCase = true) ||
                it.code.equals(clean, ignoreCase = true) ||
                it.displayName.contains(clean, ignoreCase = true)
        } ?: allLanguages.first()
    }

    /**
     * Speak text with automatic fallback:
     * 1. Selected Indian language
     * 2. Hindi (India)
     * 3. English (India)
     */
    fun speakWithFallback(
        tts: TextToSpeech?,
        ttsReady: Boolean,
        ttsEnabled: Boolean,
        message: String,
        langOrName: String,
        utteranceId: String = "csp_tts_${System.currentTimeMillis()}"
    ) {
        if (tts == null || !ttsReady || !ttsEnabled || message.isBlank()) return
        try {
            val targetLocale = resolveOption(langOrName).locale
            val targetAvail = tts.isLanguageAvailable(targetLocale)
            val chosenLocale = when {
                targetAvail >= TextToSpeech.LANG_AVAILABLE -> targetLocale
                tts.isLanguageAvailable(Locale("hi", "IN")) >= TextToSpeech.LANG_AVAILABLE -> Locale("hi", "IN")
                else -> Locale("en", "IN")
            }
            tts.language = chosenLocale
            tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (_: Exception) {
            // Safely ignore TTS engine hiccups
        }
    }

    /**
     * Language-agnostic button keywords for Rapido, Ola, and Uber auto-accept.
     */
    val acceptKeywords: List<String> = listOf(
        // English
        "accept", "match", "confirm", "tap to accept", "slide to accept", "go online",
        "start ride", "take ride", "accept order", "accept ride", "claim",
        // Hindi
        "स्वीकार", "स्वीकार करें", "मैच", "कन्फर्म", "मंजूर", "राइड स्वीकार", "आगे बढ़ें",
        // Assamese
        "গ্ৰহণ", "গ্ৰহণ কৰক", "নিশ্চিত", "ম্যাচ", "মঞ্জুৰ",
        // Bengali
        "গ্রহণ", "গ্রহণ করুন", "ম্যাচ", "কনফার্ম", "নিশ্চিত করুন",
        // Tamil
        "ஏற்க", "ஏற்கவும்", "உறுதி", "பொருத்தம்",
        // Telugu
        "అంగీకరించు", "అంగీకరించండి", "నిర్ధారించు", "మ్యాచ్",
        // Malayalam
        "സ്വീകരിക്കുക", "സ്ഥിരീകരിക്കുക", "മാച്ച്",
        // Kannada
        "ಸ್ವೀಕರಿಸಿ", "ಖಚಿತಪಡಿಸಿ", "ಮ್ಯಾಚ್",
        // Marathi / Gujarati / Punjabi
        "स्वीकारा", "पुष्टी", "સ્વીકારો", "સમર્થન", "ਸਵੀਕਾਰ", "ਪੁਸ਼ਟੀ"
    )

    fun isAcceptKeyword(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.trim().lowercase(Locale.ROOT)
        return acceptKeywords.any { lower.contains(it.lowercase(Locale.ROOT)) }
    }
}