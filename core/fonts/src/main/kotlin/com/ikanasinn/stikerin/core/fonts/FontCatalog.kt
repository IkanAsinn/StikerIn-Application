package com.ikanasinn.stikerin.core.fonts

import androidx.annotation.FontRes
import com.ikanasinn.stikerin.core.designsystem.R as DesignR

/** Category tabs of the font picker. [Mine] holds imported fonts. */
enum class FontCategory { Sans, Serif, Display, Handwriting, Mono, Mine }

enum class FontOrigin {
    /** Shipped in the APK (OFL), always usable offline. */
    Bundled,

    /** From the Google Fonts catalog, downloaded on first use. */
    Google,

    /** A .ttf/.otf the user imported. */
    Imported,
}

/** A font the user can pick. [available] = usable now (bundled, downloaded or imported). */
data class FontInfo(
    val id: String,
    val name: String,
    val category: FontCategory,
    val origin: FontOrigin,
    val available: Boolean,
)

/** A font shipped in the APK. */
internal data class BundledFont(val id: String, val name: String, val category: FontCategory, @FontRes val resId: Int)

/** A Google Fonts family offered for download. */
internal data class GoogleFont(val family: String, val category: FontCategory) {
    val id: String get() = FontIds.google(family)
}

object FontIds {
    const val DEFAULT = "bundled:inter"
    private const val GOOGLE_PREFIX = "gf:"
    private const val IMPORTED_PREFIX = "user:"

    fun google(family: String) = "$GOOGLE_PREFIX$family"
    fun imported(key: String) = "$IMPORTED_PREFIX$key"
    fun googleFamily(id: String): String? = id.takeIf { it.startsWith(GOOGLE_PREFIX) }?.removePrefix(GOOGLE_PREFIX)

    /** The key of an imported font id, if it is one and safe to use in a file name. */
    fun importedKey(id: String): String? = id.takeIf { it.startsWith(IMPORTED_PREFIX) }
        ?.removePrefix(IMPORTED_PREFIX)
        ?.takeIf { key -> key.isNotEmpty() && key.length <= MAX_KEY_LENGTH && key.all { it.isLetterOrDigit() } }

    private const val MAX_KEY_LENGTH = 64
}

/** The fonts Stikerin knows about besides imported ones. */
internal object FontCatalog {
    val bundled = listOf(
        BundledFont(FontIds.DEFAULT, "Inter", FontCategory.Sans, DesignR.font.inter),
        BundledFont("bundled:lora", "Lora", FontCategory.Serif, R.font.lora),
        BundledFont("bundled:anton", "Anton", FontCategory.Display, R.font.anton),
        BundledFont("bundled:bebas_neue", "Bebas Neue", FontCategory.Display, R.font.bebas_neue),
        BundledFont("bundled:caveat", "Caveat", FontCategory.Handwriting, R.font.caveat),
        BundledFont("bundled:pacifico", "Pacifico", FontCategory.Handwriting, R.font.pacifico),
        BundledFont("bundled:space_mono", "Space Mono", FontCategory.Mono, R.font.space_mono),
    )

    /** A curated part of Google Fonts; the provider has no catalog listing without an API key. */
    val google = listOf(
        GoogleFont("Roboto", FontCategory.Sans),
        GoogleFont("Montserrat", FontCategory.Sans),
        GoogleFont("Poppins", FontCategory.Sans),
        GoogleFont("Nunito", FontCategory.Sans),
        GoogleFont("Rubik", FontCategory.Sans),
        GoogleFont("Open Sans", FontCategory.Sans),
        GoogleFont("Work Sans", FontCategory.Sans),
        GoogleFont("Merriweather", FontCategory.Serif),
        GoogleFont("Playfair Display", FontCategory.Serif),
        GoogleFont("Roboto Slab", FontCategory.Serif),
        GoogleFont("Libre Baskerville", FontCategory.Serif),
        GoogleFont("Bitter", FontCategory.Serif),
        GoogleFont("Oswald", FontCategory.Display),
        GoogleFont("Bangers", FontCategory.Display),
        GoogleFont("Luckiest Guy", FontCategory.Display),
        GoogleFont("Archivo Black", FontCategory.Display),
        GoogleFont("Alfa Slab One", FontCategory.Display),
        GoogleFont("Righteous", FontCategory.Display),
        GoogleFont("Bungee", FontCategory.Display),
        GoogleFont("Lobster", FontCategory.Display),
        GoogleFont("Press Start 2P", FontCategory.Display),
        GoogleFont("Permanent Marker", FontCategory.Handwriting),
        GoogleFont("Dancing Script", FontCategory.Handwriting),
        GoogleFont("Shadows Into Light", FontCategory.Handwriting),
        GoogleFont("Indie Flower", FontCategory.Handwriting),
        GoogleFont("Kalam", FontCategory.Handwriting),
        GoogleFont("Great Vibes", FontCategory.Handwriting),
        GoogleFont("Amatic SC", FontCategory.Handwriting),
        GoogleFont("Roboto Mono", FontCategory.Mono),
        GoogleFont("Source Code Pro", FontCategory.Mono),
        GoogleFont("Inconsolata", FontCategory.Mono),
        GoogleFont("Courier Prime", FontCategory.Mono),
        GoogleFont("VT323", FontCategory.Mono),
    )
}
