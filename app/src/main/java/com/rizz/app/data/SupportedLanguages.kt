package com.rizz.app.data

data class RizzLanguage(
    val name: String,
    val flag: String,
    val styleHint: String
)

object SupportedLanguages {
    val ALL: List<RizzLanguage> = listOf(
        RizzLanguage("Nigerian Pidgin", "🇳🇬", "Authentic, modern Lagos/Abuja street-smart charm and smooth banter"),
        RizzLanguage("English", "🇬🇧", "Natural, confident, emotionally fluent modern English"),
        RizzLanguage("Yoruba", "🇳🇬", "Warm, respectful yet playful Yoruba with natural tone"),
        RizzLanguage("Igbo", "🇳🇬", "Expressive, charismatic Igbo with natural idioms"),
        RizzLanguage("Hausa", "🇳🇬", "Smooth, respectful and charming Hausa"),
        RizzLanguage("Swahili", "🇰🇪", "Warm East African Swahili with natural rhythm"),
        RizzLanguage("Zulu", "🇿🇦", "Expressive South African isiZulu"),
        RizzLanguage("Amharic", "🇪🇹", "Poetic, warm Amharic"),
        RizzLanguage("French", "🇫🇷", "Effortless Parisian/Afro-French romantic charm"),
        RizzLanguage("Spanish", "🇪🇸", "Passionate, natural conversational Spanish"),
        RizzLanguage("Portuguese", "🇧🇷", "Warm, rhythmic Brazilian/Lusophone Portuguese"),
        RizzLanguage("Italian", "🇮🇹", "Expressive, romantic conversational Italian"),
        RizzLanguage("German", "🇩🇪", "Sharp, confident, natural modern German"),
        RizzLanguage("Dutch", "🇳🇱", "Direct, witty conversational Dutch"),
        RizzLanguage("Swedish", "🇸🇪", "Smooth, natural modern Swedish"),
        RizzLanguage("Norwegian", "🇳🇴", "Natural conversational Norwegian"),
        RizzLanguage("Polish", "🇵🇱", "Natural, warm conversational Polish"),
        RizzLanguage("Ukrainian", "🇺🇦", "Expressive, warm conversational Ukrainian"),
        RizzLanguage("Russian", "🇷🇺", "Confident, emotionally nuanced conversational Russian"),
        RizzLanguage("Turkish", "🇹🇷", "Poetic, warm conversational Turkish"),
        RizzLanguage("Arabic", "🇦🇪", "Charming, warm modern conversational Arabic"),
        RizzLanguage("Hindi", "🇮🇳", "Warm, expressive conversational Hindi"),
        RizzLanguage("Urdu", "🇵🇰", "Poetic, graceful conversational Urdu"),
        RizzLanguage("Bengali", "🇧🇩", "Warm, expressive conversational Bengali"),
        RizzLanguage("Tamil", "🇮🇳", "Natural, expressive conversational Tamil"),
        RizzLanguage("Indonesian", "🇮🇩", "Casual, witty modern Bahasa Indonesia"),
        RizzLanguage("Malay", "🇲🇾", "Smooth, natural Bahasa Melayu"),
        RizzLanguage("Tagalog", "🇵🇭", "Warm, playful conversational Tagalog"),
        RizzLanguage("Vietnamese", "🇻🇳", "Expressive, natural conversational Vietnamese"),
        RizzLanguage("Thai", "🇹🇭", "Charming, natural conversational Thai"),
        RizzLanguage("Korean", "🇰🇷", "Natural, emotionally tuned conversational Korean"),
        RizzLanguage("Japanese", "🇯🇵", "Smooth, socially calibrated natural Japanese"),
        RizzLanguage("Mandarin Chinese", "🇨🇳", "Natural, witty modern Mandarin")
    )
}
