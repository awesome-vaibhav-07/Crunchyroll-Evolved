package com.blackdex.crunchyroll.patches.shared

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.removeClasses

/**
 * Runs FIRST (no `extendWith`) to strip any stale pre-existing Liquid Glass /
 * Compose helper classes (e.g. older builds inside an already-patched APK)
 * BEFORE Morphe merges the exact Dec 20 `d8`-compiled extensions.
 */
private val cleanLegacyModClassesPatch = patch {
    execute {
        removeClasses { cls ->
            cls.type.startsWith("Lcom/crunchyroll/player/presentation/controls/LiquidGlass") ||
                cls.type == "Lbp0/PosterGlowDrawer;" ||
                cls.type == "Lvt0/ModSettingsSection;" ||
                cls.type == "Lvt0/ModSettingsCallback;"
        }
    }
}

/**
 * Core Liquid Glass runtime patch that cleanly installs:
 * - `extensions/lg_helpers_dec20.mpe` (exact `d8`-compiled helpers with protected, always-on attribution)
 * - `extensions/compose_extras.mpe` (`PosterGlowDrawer`, `ModSettingsSection`, `ModSettingsCallback`)
 *
 * Mod credits (`Patch By Awesome Vaibhav`) are permanently enabled by default
 * with runtime-encoded strings and integrity verification — no disable toggle is exposed.
 */
@Suppress("unused")
val liquidGlassExtensionPatch = patch(
    name = "Liquid Glass Core",
    description = "Bundles all 6 latest Liquid Glass helpers (Player, NavBar, Profile, Show Page, Watch Screen, Continue Watching) and Compose extras with protected always-on attribution.",
    default = true
) {
    category(Constants.CATEGORY_UI)
    compatibleWith(Constants.COMPATIBILITY_CRUNCHYROLL)
    dependsOn(cleanLegacyModClassesPatch)
    extendWith(Constants.LG_HELPERS_PATH)
    extendWith(Constants.COMPOSE_EXTRAS_PATH)

    execute { }
}
