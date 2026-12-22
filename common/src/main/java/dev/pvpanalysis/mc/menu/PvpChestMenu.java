package dev.pvpanalysis.mc.menu;

import dev.pvpanalysis.core.review.KitDossiers;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;

/**
 * Read-only dossier for vanilla clients: a plain 6-row chest, so the client needs nothing from the mod. Every click
 * is ignored (take, place, shift, number keys, F, drop, drag, double click) on the dossier and on the player's own
 * inventory; the server then resends the real slots, undoing the client's prediction. The only actions are the close
 * button and a plain click on the button of a kit, which redraws the same container: opening another menu would move
 * the cursor.
 */
public final class PvpChestMenu extends AbstractContainerMenu {
    public static final int ROWS = 6;
    public static final int SIZE = ROWS * 9;

    private final KitDossiers dossiers;
    private final ResolvableProfile head;
    private final Container display;
    private String tab;

    /** @param head the skin shown for the dossier's player */
    public PvpChestMenu(int id, Inventory inventory, KitDossiers dossiers, ResolvableProfile head) {
        super(MenuType.GENERIC_9x6, id);
        this.dossiers = dossiers;
        this.head = head;
        this.tab = dossiers.selected();
        this.display = DossierChestLayout.fill(dossiers, head);
        // Same slot positions as ChestMenu, which the vanilla client builds for GENERIC_9x6
        int offset = (ROWS - 4) * 18;
        for (int row = 0; row < ROWS; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new LockedSlot(display, col + row * 9, 8 + col * 18, 18 + row * 18));
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new LockedSlot(inventory, col + row * 9 + 9, 8 + col * 18, 103 + row * 18 + offset));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new LockedSlot(inventory, col, 8 + col * 18, 161 + offset));
        }
    }

    public Container display() {
        return display;
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (type != ClickType.PICKUP) return;
        String clicked = DossierChestLayout.tabAt(slot, dossiers);
        if (clicked != null && (button == 0 || button == 1)) {
            // The server sends the changed slots after the click, like for any chest
            if (!clicked.equals(tab)) DossierChestLayout.draw(display, dossiers, clicked, head);
            tab = clicked;
        }
        if (slot == DossierChestLayout.CLOSE && player instanceof ServerPlayer sp) {
            // Closed after the click packet is handled, which still works on this menu
            sp.server.tell(new TickTask(sp.server.getTickCount(), () -> {
                if (sp.containerMenu == this) sp.closeContainer();
            }));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.isAlive();
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return false;
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return false;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        return false;
    }

    /** A slot nothing can be taken from or put into. */
    static final class LockedSlot extends Slot {
        LockedSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean allowModification(Player player) {
            return false;
        }

        @Override
        public ItemStack safeTake(int count, int decrement, Player player) {
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack safeInsert(ItemStack stack, int count) {
            return stack;
        }
    }
}
