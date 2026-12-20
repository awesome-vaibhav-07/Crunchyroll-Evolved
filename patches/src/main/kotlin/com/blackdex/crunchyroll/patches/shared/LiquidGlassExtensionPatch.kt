package com.blackdex.crunchyroll.patches.shared

import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.removeClasses
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

/**
 * Runs FIRST (no `extendWith`) to strip any stale pre-existing Liquid Glass /
 * Compose helper classes (e.g. older Dec 16 builds inside `com.crunchyroll.crunchyroid_3.132.1_antisplit_sign.apk`)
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
 * - `extensions/lg_helpers_dec20.mpe` (exact `d8`-compiled Dec 20 build: 197 classes, zero R8 outlines)
 * - `extensions/compose_extras.mpe` (`PosterGlowDrawer`, `ModSettingsSection`, `ModSettingsCallback`)
 *
 * Exposes `Show Mod Credits` (`true` = `With_Mod_Credits`, `false` = `No_Mod_Credits`).
 * When disabled, uses dedicated register `v1 = 0` so `const/4 v0, 0x1` (reused as array
 * index 1 inside `LiquidGlassHelper.<clinit>()`) is NEVER corrupted.
 */
@Suppress("unused")
val liquidGlassExtensionPatch = patch(
    name = "Liquid Glass Core & Mod Credits",
    description = "Bundles all 6 latest Dec 20 Liquid Glass helpers (Player, NavBar, Profile, Show Page, Watch Screen, Continue Watching) + Compose extras, and toggles mod credits visibility (With_Mod_Credits vs No_Mod_Credits).",
    default = true
) {
    category(Constants.CATEGORY_UI)
    compatibleWith(Constants.COMPATIBILITY_CRUNCHYROLL)
    dependsOn(cleanLegacyModClassesPatch)
    extendWith(Constants.LG_HELPERS_PATH)
    extendWith(Constants.COMPOSE_EXTRAS_PATH)

    val showModCredits by booleanOption(
        key = "showModCredits",
        default = true,
        title = "Show Mod Credits",
        description = "Enabled = With_Mod_Credits ('Patch By Awesome Vaibhav' / @blackdex). Disabled = No_Mod_Credits (hides credit rows, keeps MOD Settings toggle)."
    )

    execute {
        val enabled = showModCredits ?: true
        if (enabled) return@execute

        val helperClass = mutableClassDefByOrNull(Constants.HELPER_MAIN) ?: return@execute
        val clinit = helperClass.methods.firstOrNull { it.name == "<clinit>" } ?: return@execute
        val impl = clinit.implementation ?: return@execute

        var sputIdx = -1
        for (i in impl.instructions.indices) {
            val insn = impl.instructions[i]
            if (insn.opcode == Opcode.SPUT_BOOLEAN && insn is ReferenceInstruction) {
                val ref = insn.reference as? FieldReference ?: continue
                if (ref.definingClass == Constants.HELPER_MAIN && ref.name == "SHOW_MOD_CREDITS") {
                    sputIdx = i
                    break
                }
            }
        }
        if (sputIdx < 0) return@execute

        val prev = if (sputIdx > 0) impl.instructions[sputIdx - 1] else null
        if (prev is BuilderInstruction11n && prev.opcode == Opcode.CONST_4 && prev.narrowLiteral == 0) {
            return@execute
        }

        val fieldRef = ImmutableFieldReference(Constants.HELPER_MAIN, "SHOW_MOD_CREDITS", "Z")
        // Allocate v1 = 0 so v0 = 1 stays untouched for array indexing later in <clinit>().
        impl.addInstruction(sputIdx, BuilderInstruction11n(Opcode.CONST_4, 1, 0))
        impl.replaceInstruction(sputIdx + 1, BuilderInstruction21c(Opcode.SPUT_BOOLEAN, 1, fieldRef))
    }
}
