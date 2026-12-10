package com.radio.geminifm;

/**
 * Isi maklumat hubungan stesen di sini.
 * Biarkan "" jika tiada: butang berkenaan akan disembunyikan secara automatik
 * (tiada lagi butang yang tidak berfungsi).
 */
public final class AppConfig {
    private AppConfig() {}

    public static final String PHONE = "";        // contoh: "+60123456789"
    public static final String EMAIL = "";        // contoh: "info@geminifm.com"
    public static final String WEBSITE = "";      // contoh: "https://www.geminifm.com"
    public static final String FACEBOOK = "https://www.facebook.com/share/14y7hJ7CaBM/";     // contoh: "https://facebook.com/geminifm"
    public static final String TIKTOK = "https://www.tiktok.com/@radio.geminifm";
    public static final String WHATSAPP = "";     // nombor penuh dengan kod negara, contoh "60123456789"
    public static final String INSTAGRAM = "";    // contoh: "https://instagram.com/geminifm"

    public static final String SUPABASE_URL = "https://gvwxmwhlxfnkgsmkcxmx.supabase.co";
    /** Kunci awam (publishable) Supabase; selamat dalam app. */
    public static final String SUPABASE_KEY = "sb_publishable_DgxzsJAnBoB_E-aWcbn64g_L_5I7ViE";

    /** URL Cloudflare Worker (tanpa /chat). Dipakai oleh AI dan akaun (/auth/*). */
    public static final String WORKER_URL = "https://geminifm.geminifmr.workers.dev";

    /** Pautan yang dikongsi apabila pengguna tekan "Kongsi Aplikasi". */
    public static final String SHARE_URL =
        "https://github.com/mohdsah/geminifmv2/releases/latest";

    /** Papar "Nilai Aplikasi" hanya jika app sudah ada di Google Play. */
    public static final boolean SHOW_RATE = false;
}
