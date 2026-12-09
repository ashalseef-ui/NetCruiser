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

/** Single unified adblock & tracker protection level exposed in Shield UI. */
enum class AdBlockLevel(
  val displayName: String,
  val summary: String,
) {
  OFF(
    displayName = "Off",
    summary = "Ad & tracker blocking is turned off",
  ),
  STANDARD(
    displayName = "Standard",
    summary = "Blocks ads, popups & video breaks while keeping site layouts intact",
  ),
  STRICT(
    displayName = "Strict",
    summary = "Full protection: uBlock filters, TrackerDB, CMP & anti-fingerprinting",
  );

  fun activeSolutions(): Set<AdBlockSolution> =
    when (this) {
      OFF -> emptySet()
      STANDARD -> setOf(AdBlockSolution.UBLOCK_ORIGIN, AdBlockSolution.ADBLOCK)
      STRICT -> AdBlockSolution.entries.toSet()
    }
}
