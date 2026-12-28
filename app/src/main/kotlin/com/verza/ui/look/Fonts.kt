package com.verza.ui.look

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.verza.R
import java.io.File

/*
 * The faces the looks are set in, all under the SIL Open Font License from Google Fonts' own
 * repository; their licences ship in assets/licenses. Variable fonts get one Font per weight used,
 * each pinned to its axes, since Compose picks a Font by weight.
 */

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int, vararg axes: FontVariation.Setting) = Font(
    res,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), *axes),
)

private fun family(res: Int, vararg weights: Int, axes: () -> Array<FontVariation.Setting> = { emptyArray() }) =
    FontFamily(weights.map { variable(res, it, *axes()) })

object Fonts {
    // Inter has an optical-size axis (14 to 32): names and headings use the 32 end, bold, so a large
    // title is drawn for its size rather than body text zoomed in. (Until 2.8.0 they were serifs,
    // Instrument Serif and Newsreader; the listener asked for a bold sans.) Inter was the app's face
    // until November 2026; it's the phone's own now, unless another is chosen.
    val InterText = family(R.font.inter_variable, 400, 500, 600, 700) { arrayOf(FontVariation.Setting("opsz", 14f)) }
    val InterDisplay = family(R.font.inter_variable, 400, 500, 600, 700, 800, 900) { arrayOf(FontVariation.Setting("opsz", 32f)) }

    /**
     * Material 3 Expressive's own face (Google's, OFL), cut to upright at normal width, 400 to 700. Its
     * optical size set for the size it's drawn at, as Material asks of a variable face: 14 for text, 36
     * for display and headline styles.
     */
    val GoogleSansText = family(R.font.google_sans_flex, 400, 500, 600, 700) { arrayOf(FontVariation.Setting("opsz", 14f)) }
    val GoogleSansDisplay = family(R.font.google_sans_flex, 400, 500, 600, 700) { arrayOf(FontVariation.Setting("opsz", 36f)) }
    /** Its rounded cut, for the genre's name on Random. */
    val GoogleSansRound = family(R.font.google_sans_flex, 700) { arrayOf(FontVariation.Setting("opsz", 36f), FontVariation.Setting("ROND", 100f)) }

    /** What Settings > Look > Font offers, besides a file. */
    val CHOICES = listOf("system" to "System", "inter" to "Inter", "serif" to "Serif", "mono" to "Monospace", "condensed" to "Condensed")

    /** A picked file is "file:<its name here>|<its name to show>". */
    fun label(choice: String): String = CHOICES.firstOrNull { it.first == choice }?.second ?: choice.substringAfter('|', "System")

    /** The text and display families for [choice]; Inter alone has a display cut. A file gone missing is the system's. */
    fun face(choice: String, context: Context): Pair<FontFamily, FontFamily> = when {
        choice == "inter" -> InterText to InterDisplay
        choice == "serif" -> FontFamily.Serif to FontFamily.Serif
        choice == "mono" -> FontFamily.Monospace to FontFamily.Monospace
        choice == "condensed" -> FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)).let { it to it }
        choice.startsWith("file:") -> File(File(context.filesDir, "fonts"), choice.removePrefix("file:").substringBefore('|'))
            .takeIf { it.isFile }?.let { FontFamily(Font(it)) }?.let { it to it } ?: (FontFamily.Default to FontFamily.Default)
        else -> FontFamily.Default to FontFamily.Default
    }

    /**
     * Copies a font file the listener picked into the app's files and gives its choice, or null when
     * Android can't read it as a font. Bold is drawn from it where it has no bold of its own.
     */
    fun import(context: Context, uri: Uri): String? {
        val shown = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringBeforeLast('.') ?: "Your font"
        val dir = File(context.filesDir, "fonts").apply { mkdirs() }
        val file = File(dir, "${System.currentTimeMillis()}.font")
        runCatching { context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } } }
        if (!file.isFile || runCatching { android.graphics.Typeface.Builder(file).build() }.getOrNull() == null) { file.delete(); return null }
        return "file:${file.name}|$shown"
    }

    /** One picked font kept at a time: the others go once [choice] is in use. */
    fun forgetOthers(context: Context, choice: String) {
        val keep = choice.removePrefix("file:").substringBefore('|')
        File(context.filesDir, "fonts").listFiles()?.filter { it.name != keep }?.forEach { it.delete() }
    }
}
