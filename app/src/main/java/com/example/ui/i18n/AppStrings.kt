package com.example.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import com.example.engine.AddressForm
import com.example.engine.GenderPresentation
import com.example.engine.Personality
import com.example.engine.ResponseLength

val LocalIsBn = compositionLocalOf { false }

@Composable
fun tr(en: String, bn: String): String = if (LocalIsBn.current) bn else en

fun tr(isBn: Boolean, en: String, bn: String): String = if (isBn) bn else en

@Composable
fun Personality.localizedLabel(): String = if (!LocalIsBn.current) label else when (this) {
    Personality.GENTLEMAN -> "ভদ্রলোক (Gentleman)"
    Personality.ROMANTIC_MAN -> "রোমান্টিক (পুরুষ)"
    Personality.ROMANTIC_WOMAN -> "রোমান্টিক (নারী)"
    Personality.FRIENDLY -> "বন্ধুসুলভ (Friendly)"
    Personality.FUNNY -> "রসিক (Funny)"
    Personality.PLAYFUL -> "দুষ্টুমি / মজার (Playful)"
    Personality.ARGUMENTATIVE -> "তর্কপ্রিয় (Debater)"
    Personality.LITERARY -> "সাহিত্যিক / কবি (গুরুগম্ভীর)"
    Personality.SERIOUS_INTELLECTUAL -> "গম্ভীর ও বুদ্ধিদীপ্ত"
    Personality.PROFESSIONAL -> "প্রফেশনাল / অফিসিয়াল"
    Personality.SUPPORTIVE -> "সহানুভূতিশীল (Supportive)"
    Personality.CASUAL -> "স্বাভাবিক (Casual)"
    Personality.SLANG_BUDDY -> "স্ল্যাং / আড্ডাবাজ বন্ধু"
}

@Composable
fun Personality.localizedDescription(): String = if (!LocalIsBn.current) description else when (this) {
    Personality.GENTLEMAN -> "মার্জিত, ভদ্র, শ্রদ্ধাশীল ও সুশীল ভঙ্গি।"
    Personality.ROMANTIC_MAN -> "উষ্ণ, যত্নশীল, আবেগপ্রবণ (পুরুষ কণ্ঠ)।"
    Personality.ROMANTIC_WOMAN -> "কোমল, স্নেহশীল, যত্নবান (নারী কণ্ঠ)।"
    Personality.FRIENDLY -> "খোলামেলা, প্রাণবন্ত ও বন্ধুর মতো সহজ।"
    Personality.FUNNY -> "বুদ্ধিদীপ্ত রসবোধ, পরিস্থিতির সাথে মানানসই হাসিখুশি কথা।"
    Personality.PLAYFUL -> "হালকা খুনসুটি, মজার ছলে প্রাণবন্ত আড্ডা।"
    Personality.ARGUMENTATIVE -> "যুক্তিনির্ভর ও মজার তর্কপ্রিয় — কখনো অভদ্র নয়।"
    Personality.LITERARY -> "গুরুগম্ভীর সাহিত্যিক বাংলা ও কাব্যিক ছন্দ (যেমন: 'কর্ণদ্বয় ব্যাকুল হয়ে আছে')।"
    Personality.SERIOUS_INTELLECTUAL -> "চিন্তাশীল, বিশ্লেষণধর্মী, পরিণত ও গভীর ভাবনা।"
    Personality.PROFESSIONAL -> "ফর্মাল, সংক্ষিপ্ত, মার্জিত ও কাজের উপযোগী।"
    Personality.SUPPORTIVE -> "সহমর্মী, ধৈর্যশীল, সান্ত্বনা ও সাহস জোগানো।"
    Personality.CASUAL -> "Messenger/WhatsApp-এর সাধারণ মানুষের মতো সহজ কথা।"
    Personality.SLANG_BUDDY -> "স্বাভাবিক আড্ডার স্ল্যাং, প্রাণবন্ত — কখনো অশ্লীল বা আপত্তিকর নয়।"
}

fun GenderPresentation.localizedLabel(isBn: Boolean): String = if (!isBn) label else when (this) {
    GenderPresentation.MALE -> "পুরুষ স্টাইল"
    GenderPresentation.FEMALE -> "নারী স্টাইল"
    GenderPresentation.NEUTRAL -> "নিরপেক্ষ (Neutral)"
}

@Composable
fun GenderPresentation.localizedLabel(): String = localizedLabel(LocalIsBn.current)

fun ResponseLength.localizedLabel(isBn: Boolean): String = if (!isBn) label else when (this) {
    ResponseLength.VERY_SHORT -> "খুব ছোট (১ লাইন)"
    ResponseLength.SHORT -> "ছোট (১–২ বাক্য)"
    ResponseLength.BALANCED -> "মাঝারি (২–৩ বাক্য)"
    ResponseLength.DETAILED -> "বিস্তারিত"
}

@Composable
fun ResponseLength.localizedLabel(): String = localizedLabel(LocalIsBn.current)

fun AddressForm.localizedLabel(isBn: Boolean): String = if (!isBn) label else when (this) {
    AddressForm.AUTO -> "অটো (সম্পর্ক অনুযায়ী)"
    AddressForm.TUMI -> "তুমি (Tumi)"
    AddressForm.APNI -> "আপনি (Apni)"
    AddressForm.TUI -> "তুই (Tui)"
    AddressForm.CUSTOM -> "কাস্টম (Custom)"
}

@Composable
fun AddressForm.localizedLabel(): String = localizedLabel(LocalIsBn.current)

@Composable
fun localizedRelationship(raw: String): String = if (!LocalIsBn.current) raw else when (raw) {
    "Best friend" -> "বেস্ট ফ্রেন্ড"
    "Friend" -> "বন্ধু (Friend)"
    "Girlfriend" -> "গার্লফ্রেন্ড"
    "Boyfriend" -> "বয়ফ্রেন্ড"
    "Partner / Spouse" -> "সঙ্গী / জীবনসাথী"
    "Close person" -> "কাছের মানুষ"
    "Classmate" -> "সহপাঠী"
    "Parent" -> "বাবা / মা"
    "Sibling" -> "ভাই / বোন"
    "Elder relative" -> "বয়োজ্যেষ্ঠ আত্মীয়"
    "Relative" -> "আত্মীয়"
    "Teacher" -> "শিক্ষক"
    "Colleague" -> "সহকর্মী"
    "Professional contact" -> "প্রফেশনাল / অফিস"
    "Other" -> "অন্যান্য"
    else -> raw
}
