package com.quillandcell.bitden.family

// =====================================================================================
//  THE DEN FAMILY — keep this file identical in every Den app (only the package line
//  above differs). When an app goes live on Google Play, set its `listed = true` here
//  and ship the change to its sister apps.
//
//  Names describe file types, never console brands (trademark rules: see
//  docs/STORE_LISTING.md), and nothing here needs the internet: the buttons open
//  the Play Store app.
// =====================================================================================

/** One emulator app from Quill and Cell. */
data class DenApp(
    val packageName: String,
    val name: String,
    /** Two or three words for the badge, e.g. "16-bit". */
    val badge: String,
    /** One plain line: what it plays. */
    val tagline: String,
    /** Badge colour, ARGB. */
    val color: Long,
    /** Lower-case file extensions only this app plays (archives like .zip are left out: ambiguous). */
    val extensions: Set<String>,
    /** On Google Play yet? Unlisted apps are never shown in release builds. */
    val listed: Boolean,
)

object DenFamily {
    val apps: List<DenApp> = listOf(
        DenApp(
            packageName = "com.quillandcell.cartridgeden",
            name = "Cartridge Den",
            badge = "Handheld",
            tagline = "Plays your .gba, .gbc and .gb games",
            color = 0xFF2E7D6B,
            extensions = setOf("gba", "gbc", "gb", "sgb"),
            listed = true,
        ),
        DenApp(
            packageName = "com.quillandcell.dsden",
            name = "DS Den",
            badge = "Dual screen",
            tagline = "Plays your .nds dual-screen games",
            color = 0xFF3D5A9E,
            extensions = setOf("nds", "dsi"),
            listed = true,
        ),
        DenApp(
            packageName = "com.quillandcell.bitden",
            name = "16-Bit Den",
            badge = "16-bit",
            tagline = "Plays your 16-bit .sfc and .smc games",
            color = 0xFF6A4FB8,
            extensions = setOf("sfc", "smc", "fig", "swc"),
            listed = true,
        ),
        DenApp(
            packageName = "com.quillandcell.discden",
            name = "Disc Den",
            badge = "Disc",
            tagline = "Plays your 32-bit disc games (.cue, .chd, .pbp)",
            color = 0xFF8E4A5E,
            extensions = setOf("cue", "chd", "pbp", "ccd", "m3u"),
            listed = true,
        ),
        DenApp(
            packageName = "com.quillandcell.den64",
            name = "Den64",
            badge = "64-bit",
            tagline = "Plays your 64-bit .z64, .n64 and .v64 games",
            color = 0xFFB0702A,
            extensions = setOf("z64", "n64", "v64"),
            listed = true,
        ),
        DenApp(
            packageName = "com.quillandcell.megaden",
            name = "Mega Den",
            badge = "16-bit",
            tagline = "Plays your .md, .gen and .smd games",
            color = 0xFF2F6FB0,
            extensions = setOf("md", "gen", "smd"),
            listed = true,
        ),
        DenApp(
            packageName = "com.quillandcell.eightbitden",
            name = "8-Bit Den",
            badge = "8-bit",
            tagline = "Plays your .nes, .fds and .unf games",
            color = 0xFFB23A3A,
            extensions = setOf("nes", "fds", "unf", "unif"),
            listed = true,
        ),
        DenApp(
            packageName = "com.quillandcell.portableden",
            name = "Portable Den",
            badge = "Handheld",
            tagline = "Plays your .iso, .cso and .chd handheld games",
            color = 0xFF2F7FA8,
            extensions = setOf("cso"), // .iso / .chd / .pbp are shared with disc systems: not counted
            listed = true,
        ),
    )

    /** The other Den apps to show in [self]. Debug builds also show unlisted ones, for testing. */
    fun siblingsOf(self: String, showUnlisted: Boolean = false): List<DenApp> =
        apps.filter { it.packageName != self && (it.listed || showUnlisted) }

    fun byPackage(packageName: String): DenApp? = apps.firstOrNull { it.packageName == packageName }

    /** The sister app that plays [fileName], or null (ours, unknown, or an ambiguous archive). */
    fun siblingFor(fileName: String, self: String): DenApp? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return null
        return apps.firstOrNull { it.packageName != self && ext in it.extensions }
    }

    /** Play Store links, tagged so Play Console shows which Den app sent the visitor. */
    fun marketUri(target: DenApp, self: String): String =
        "market://details?id=${target.packageName}&referrer=utm_source%3D${self.substringAfterLast('.')}%26utm_medium%3Dden_family"

    fun webUri(target: DenApp, self: String): String =
        "https://play.google.com/store/apps/details?id=${target.packageName}&referrer=utm_source%3D${self.substringAfterLast('.')}%26utm_medium%3Dden_family"

    /** "pkg=3;pkg2=14" <-> map, for remembering what a scan found. Junk is skipped. */
    fun encodeCounts(counts: Map<String, Int>): String =
        counts.filterValues { it > 0 }.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${it.value}" }

    fun decodeCounts(encoded: String?): Map<String, Int> =
        encoded.orEmpty().split(';').mapNotNull { part ->
            val key = part.substringBefore('=', "").trim()
            val value = part.substringAfter('=', "").trim().toIntOrNull()
            if (key.isEmpty() || value == null || value <= 0) null else key to value
        }.toMap()
}
