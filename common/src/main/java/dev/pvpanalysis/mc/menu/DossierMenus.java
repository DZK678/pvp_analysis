package dev.pvpanalysis.mc.menu;

import com.mojang.authlib.properties.PropertyMap;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.core.text.Texts;
import dev.pvpanalysis.mc.Chat;
import dev.pvpanalysis.mc.CombatHooks;
import dev.pvpanalysis.mc.Cooldown;
import dev.pvpanalysis.network.DossierNetwork;
import dev.pvpanalysis.network.OpenDossierPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.Optional;

/** Opens the dossier: the custom screen for clients with the mod, the chest menu for everyone else. */
public final class DossierMenus {
    public enum Shown { SCREEN, CHEST }

    private static final long REQUEST_COOLDOWN_MILLIS = 1000;
    private static final Cooldown<ServerPlayer> REQUESTS = new Cooldown<>(REQUEST_COOLDOWN_MILLIS);

    private DossierMenus() {
    }

    /**
     * Shows the target's dossier to the viewer. Server thread only; permissions are checked by the caller. All tabs
     * are built here, once: switching them later needs neither.
     *
     * @param tab key of the tab shown first; one that does not exist means overall
     */
    public static Shown open(ServerPlayer viewer, PlayerProfile target, String tab) {
        KitDossiers dossiers = KitDossiers.of(target, CombatHooks.core().config.get(), tab);
        if (DossierNetwork.canSend(viewer)) {
            DossierNetwork.send(viewer, new OpenDossierPayload(dossiers));
            return Shown.SCREEN;
        }
        ResolvableProfile head = head(viewer, dossiers.overall());
        viewer.openMenu(new SimpleMenuProvider(
                (id, inventory, player) -> new PvpChestMenu(id, inventory, dossiers, head),
                Component.literal("PvP dossier: " + dossiers.overall().name())));
        return Shown.CHEST;
    }

    /** The hotkey on a modded client: the player's own dossier, with the same permission as /pvp menu. */
    public static void handleRequest(ServerPlayer player) {
        PvpAnalysis core = CombatHooks.core();
        if (core == null || !player.hasPermissions(core.config.get().commandPermissionLevel)) return;
        if (!REQUESTS.tryUse(player, System.currentTimeMillis())) return;
        PlayerProfile profile = core.storage.profile(player.getUUID());
        if (profile == null) {
            player.sendSystemMessage(Chat.of(Texts.NO_DATA.of()).withStyle(ChatFormatting.RED));
            return;
        }
        open(player, profile, KitDossiers.OVERALL);
    }

    /** The skin of an online target; for an offline one the client looks it up by name. */
    private static ResolvableProfile head(ServerPlayer viewer, DossierView view) {
        ServerPlayer online = viewer.server.getPlayerList().getPlayer(view.uuid());
        if (online != null) return new ResolvableProfile(online.getGameProfile());
        return new ResolvableProfile(Optional.of(view.name()), Optional.of(view.uuid()), new PropertyMap());
    }
}
