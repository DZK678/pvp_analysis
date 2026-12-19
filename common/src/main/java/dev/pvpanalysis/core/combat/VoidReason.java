package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.text.Text;
import dev.pvpanalysis.core.text.Texts;

/** Why a fight has no result for anyone in it. */
public enum VoidReason {
    ENCHANTMENT(Texts.VOID_ENCHANTMENT),
    WEAPON_DAMAGE(Texts.VOID_WEAPON_DAMAGE),
    ATTRIBUTE(Texts.VOID_ATTRIBUTE),
    EFFECT(Texts.VOID_EFFECT),
    KILL_COMMAND(Texts.VOID_KILL_COMMAND),
    GAME_MODE(Texts.VOID_GAME_MODE);

    /** Takes the name of the player it is about. */
    public final Text text;

    VoidReason(Text text) {
        this.text = text;
    }
}
