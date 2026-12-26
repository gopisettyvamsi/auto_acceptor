package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;

/**
 * UI translations. Keys are the English strings used in code; anything missing falls back to English.
 * Order of values: Hindi, Telugu. Templates keep their %s placeholders in the same order.
 */
public class I18n {
    static final Map<String, String[]> M = new HashMap<>();

    static final String[] CODES = {"hi", "te", "ta", "kn", "mr", "bn"};

    static String t(SharedPreferences sp, String en) { return tl(sp.getString("lang", "en"), en); }

    /** Translate to an explicit language code ("hi", "ta"...); English when there is no translation. */
    static String tl(String lang, String en) {
        if (lang.equals("en")) return en;
        String[] v = M.get(en);
        if (v == null) return en;
        for (int i = 0; i < CODES.length; i++)
            if (CODES[i].equals(lang)) return v[i] != null ? v[i] : en;
        return en;
    }

    private static String[] row(String en) {
        String[] v = M.get(en);
        if (v == null) { v = new String[CODES.length]; M.put(en, v); }
        return v;
    }

    /** Hindi and Telugu. */
    static void a(String en, String hi, String te) { String[] v = row(en); v[0] = hi; v[1] = te; }

    /** Tamil, Kannada, Marathi, Bengali. */
    static void b(String en, String ta, String kn, String mr, String bn) { String[] v = row(en); v[2] = ta; v[3] = kn; v[4] = mr; v[5] = bn; }

    static {
        // navigation and home
        a("Home", "होम", "హోమ్");
        a("Settings", "सेटिंग्स", "సెట్టింగ్స్");
        a("rides", "राइड", "రైడ్‌లు");
        a("You keep", "आपकी बचत", "మీకు మిగిలేది");
        a("Worth it", "फायदेमंद", "లాభదాయకం");
        a("Average", "औसत", "సగటు");
        a("Low", "कम", "తక్కువ");
        a("Daily goal", "दैनिक लक्ष्य", "రోజువారీ లక్ష్యం");
        a("Goal reached", "लक्ष्य पूरा हुआ", "లక్ష్యం చేరుకున్నారు");
        a("to go", "बाकी", "మిగిలింది");
        a("Rides", "राइड्स", "రైడ్‌లు");
        a("Earnings", "कमाई", "సంపాదన");
        a("Auto-accept", "ऑटो-स्वीकार", "ఆటో-అంగీకారం");
        a("Try a sample ride", "नमूना राइड आज़माएं", "నమూనా రైడ్ ప్రయత్నించండి");
        a("Recent rides", "हाल की राइड", "ఇటీవలి రైడ్‌లు");
        a("Turn on the service first", "पहले सेवा चालू करें", "ముందు సేవను ఆన్ చేయండి");

        // setup check
        a("Driver app", "ड्राइवर ऐप", "డ్రైవర్ యాప్");

        // profiles / filters summary

        // ride list and history
        a("No rides accepted yet", "अभी तक कोई राइड स्वीकार नहीं की", "ఇంకా ఏ రైడ్ అంగీకరించలేదు");
        a("fuel", "ईंधन", "ఇంధనం");
        a("Bike", "बाइक", "బైక్");
        a("Bike / Scooty", "बाइक / स्कूटी", "బైక్ / స్కూటీ");
        a("Auto", "ऑटो", "ఆటో");
        a("Car", "कार", "కార్");
        a("Earned", "कमाया", "సంపాదించింది");
        a("Clear history", "इतिहास साफ़ करें", "చరిత్ర తుడిపివేయండి");
        a("Clear all accepted-ride history?", "स्वीकार की गई सभी राइड का इतिहास साफ़ करें?", "అంగీకరించిన అన్ని రైడ్ చరిత్రను తుడిపివేయాలా?");
        a("Cancel", "रद्द करें", "రద్దు చేయి");
        a("Clear", "साफ़ करें", "తుడిపివేయి");

        // money
        a("Today", "आज", "ఈరోజు");
        a("7 days", "7 दिन", "7 రోజులు");
        a("Delete", "हटाएँ", "తొలగించు");

        // settings
        a("Minimum fare (₹)", "न्यूनतम किराया (₹)", "కనీస ఛార్జీ (₹)");
        a("Maximum pickup distance (km)", "अधिकतम पिकअप दूरी (किमी)", "గరిష్ట పికప్ దూరం (కిమీ)");
        a("Language", "भाषा", "భాష");
        a("Driver apps", "ड्राइवर ऐप्स", "డ్రైవర్ యాప్‌లు");

        // first-run setup
        a("Welcome to Vamsify", "Vamsify में आपका स्वागत है", "Vamsifyకి స్వాగతం");
        a("Turn on the service", "सेवा चालू करें", "సేవను ఆన్ చేయండి");
        a("Open Accessibility settings", "एक्सेसिबिलिटी सेटिंग्स खोलें", "యాక్సెసిబిలిటీ సెట్టింగ్స్ తెరవండి");
        a("Choose your driver apps", "अपने ड्राइवर ऐप्स चुनें", "మీ డ్రైవర్ యాప్‌లు ఎంచుకోండి");
        a("Vamsify only works inside the apps you select.", "Vamsify केवल आपके चुने हुए ऐप्स में काम करता है।", "Vamsify మీరు ఎంచుకున్న యాప్‌లలోమాత్రమే పనిచేస్తుంది.");

        // service: chip, notifications, reasons
        a("Auto-accept is on", "ऑटो-स्वीकार चालू है", "ఆటో-అంగీకారం ఆన్‌లో ఉంది");
        a("Auto-accept is paused", "ऑटो-स्वीकार रुका है", "ఆటో-అంగీకారం ఆగింది");
        a("Pause", "रोकें", "ఆపండి");
        a("Resume", "फिर शुरू करें", "తిరిగి ప్రారంభించండి");
        a("Fare", "किराया", "ఛార్జీ");
        a("Fare ₹%s is below your minimum of ₹%s", "किराया ₹%s आपके न्यूनतम ₹%s से कम है", "ఛార్జీ ₹%s మీ కనీసం ₹%s కన్నా తక్కువ");
        a("Pickup distance not shown, so it can't be checked", "पिकअप दूरी नहीं दिखी, इसलिए जाँच नहीं हो सकती", "పికప్ దూరం చూపలేదు, అందువల్ల తనిఖీ చేయలేము");
        a("Distance not shown, so earnings per km can't be checked", "दूरी नहीं दिखी, इसलिए प्रति किमी कमाई की जाँच नहीं हो सकती", "దూరం చూపలేదు, అందువల్ల కిమీకి సంపాదన తనిఖీ చేయలేము");
        a("Pays ₹%s per km, below your minimum of ₹%s", "₹%s प्रति किमी देती है, आपके न्यूनतम ₹%s से कम", "కిమీకి ₹%s ఇస్తుంది, మీ కనీసం ₹%s కన్నా తక్కువ");
    }

    static { MoreLanguages.register(); NewStrings.register(); }
}
