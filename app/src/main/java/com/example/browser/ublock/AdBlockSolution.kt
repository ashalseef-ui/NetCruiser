package com.example.browser.ublock

/**
 * Built-in independent adblocking & tracker-protection filter solutions integrated into NetCruiser.
 * Completely independent from Proxy/VPN tunneling features.
 */
enum class AdBlockSolution(
  val id: String,
  val displayName: String,
  val shortLabel: String,
  val focusSummary: String,
  val assetPath: String,
) {
  UBLOCK_ORIGIN(
    id = "ublock_origin",
    displayName = "uBlock Origin",
    shortLabel = "uBO",
    focusSummary = "uBO Filters, \$important overrides, \$redirect surrogates & ##+js scriptlets",
    assetPath = "ublock/ublock_core_filters.txt",
  ),
  GHOSTERY(
    id = "ghostery",
    displayName = "Ghostery",
    shortLabel = "Ghostery",
    focusSummary = "TrackerDB anti-tracking, fingerprint defense & Never-Consent CMP blocking",
    assetPath = "adblock/ghostery_privacy_filters.txt",
  ),
  ADBLOCK(
    id = "adblock",
    displayName = "Adblock",
    shortLabel = "Adblock",
    focusSummary = "EasyList display banners, native widgets, popunders & element hiding",
    assetPath = "adblock/adblock_easylist_filters.txt",
  ),
}
