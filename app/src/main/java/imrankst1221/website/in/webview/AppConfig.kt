package imrankst1221.website.`in`.webview

import android.util.Base64

/**
 * Production SaaS automation configuration.
 *
 * Clean placeholder tokens for CI/CD runner substitution (sed / regex scripts):
 * Target URL (Base64)      : __B64_TARGET_URL__
 * Status Bar Color (Hex)   : __COLOR_HEX__
 * Transparent Status Bar   : __TRANSPARENT_FLAG__
 * Geolocation Flag         : __ENABLE_LOCATION__
 * File Upload Flag         : __ENABLE_FILE_UPLOAD__
 * Show Splash Screen       : __SHOW_SPLASH__
 * Splash Duration (ms)     : __SPLASH_DURATION_MS__
 */
object AppConfig {
    // Obfuscated Base64 target URL (decoded strictly in-memory at runtime)
    // Default base64 represents: https://payfuryou.googrocery.com/
    const val ENCODED_URL: String = "aHR0cHM6Ly9wYXlmdXJ5b3UuZ29vZ3JvY2VyeS5jb20v" // __B64_TARGET_URL__

    // Dynamic system bar theme color
    const val STATUS_BAR_COLOR: String = "#0D0B18" // __COLOR_HEX__

    // Transparent status bar mode
    const val IS_TRANSPARENT_STATUS_BAR: Boolean = false // __TRANSPARENT_FLAG__

    // Dynamic & Replaceable Splash Screen Configuration
    const val SHOW_SPLASH: Boolean = true // __SHOW_SPLASH__
    const val SPLASH_DURATION_MS: Long = 2000L // __SPLASH_DURATION_MS__

    // Runtime feature gates
    const val ENABLE_LOCATION: Boolean = true // __ENABLE_LOCATION__
    const val ENABLE_FILE_UPLOAD: Boolean = true // __ENABLE_FILE_UPLOAD__

    /**
     * Decodes the obfuscated target URL in memory at runtime.
     * Prevents static analysis or string inspection tools (e.g. MT Manager)
     * from exposing plain endpoints.
     */
    fun getDecodedUrl(): String {
        return try {
            val decodedBytes = Base64.decode(ENCODED_URL.trim(), Base64.DEFAULT)
            String(decodedBytes, Charsets.UTF_8).trim()
        } catch (e: Exception) {
            ENCODED_URL.trim()
        }
    }
}
