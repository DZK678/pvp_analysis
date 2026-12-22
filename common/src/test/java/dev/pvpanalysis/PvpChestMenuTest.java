package dev.pvpanalysis;

import com.mojang.authlib.GameProfile;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.mc.menu.DossierChestLayout;
import dev.pvpanalysis.mc.menu.PvpChestMenu;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PvpChestMenuTest {
    private static final PvpConfig C = new PvpConfig();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Container display() {
        PlayerProfile p = OpenDossierPayloadTest.profile(C, 12, 0.6);
        DossierView v = DossierView.of(p, PlayerReviewAnalyzer.analyze(p, C), C);
        return DossierChestLayout.fill(v, new ResolvableProfile(new GameProfile(p.uuid, p.name)));
    }

    private static String name(ItemStack stack) {
        return stack.get(DataComponents.CUSTOM_NAME).getString();
    }

    private static List<String> lore(ItemStack stack) {
        return stack.get(DataComponents.LORE).lines().stream().map(c -> c.getString()).toList();
    }

    @Test
    void everySlotIsFilled() {
        Container c = display();
        assertEquals(PvpChestMenu.SIZE, c.getContainerSize());
        for (int i = 0; i < c.getContainerSize(); i++) assertFalse(c.getItem(i).isEmpty(), "slot " + i);
        assertTrue(c.getItem(0).is(Items.BLACK_STAINED_GLASS_PANE));
        assertNotNull(c.getItem(0).get(DataComponents.HIDE_TOOLTIP), "background has no tooltip");
    }

    @Test
    void layoutShowsTierMetricsAndReview() {
        Container c = display();
        ItemStack head = c.getItem(DossierChestLayout.HEAD);
        assertTrue(head.is(Items.PLAYER_HEAD));
        assertEquals("Alex", name(head));
        assertEquals("Alex", head.get(DataComponents.PROFILE).name().orElseThrow());
        assertTrue(lore(head).stream().anyMatch(l -> l.startsWith("Elo: ")), "elo: " + lore(head));

        ItemStack tier = c.getItem(DossierChestLayout.TIER);
        assertTrue(tier.is(Items.NETHER_STAR));
        assertTrue(name(tier).startsWith("Tier "), name(tier));
        assertTrue(c.getItem(DossierChestLayout.STYLE).is(Items.NAME_TAG));

        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack stack = c.getItem(i);
            if (!stack.has(DataComponents.CUSTOM_NAME)) continue;
            assertFalse((name(stack) + lore(stack)).contains("_"), "raw key in slot " + i + ": " + lore(stack));
        }

        int filled = 0;
        for (int i = 0; i < DossierChestLayout.PROGRESS_SLOTS; i++) {
            ItemStack pane = c.getItem(DossierChestLayout.PROGRESS_FROM + i);
            assertTrue(pane.is(Items.LIME_STAINED_GLASS_PANE) || pane.is(Items.LIGHT_GRAY_STAINED_GLASS_PANE));
            if (pane.is(Items.LIME_STAINED_GLASS_PANE)) filled++;
            assertTrue(name(pane).startsWith("Progress to ") || name(pane).equals("Top tier"));
        }
        assertTrue(filled <= DossierChestLayout.PROGRESS_SLOTS);

        ItemStack sword = c.getItem(19);
        assertTrue(sword.is(Items.DIAMOND_SWORD));
        assertEquals("Attack charge", name(sword));
        assertTrue(lore(sword).contains("Value: 80%"), lore(sword).toString());
        assertFalse(sword.get(DataComponents.ATTRIBUTE_MODIFIERS).showInTooltip(), "no attack damage tooltip");
        assertTrue(c.getItem(22).is(Items.SHIELD));
        assertTrue(lore(c.getItem(22)).contains("Shield parries: 2"));
        assertTrue(c.getItem(28).is(Items.TOTEM_OF_UNDYING));
        assertTrue(lore(c.getItem(29)).get(0).startsWith("N/A"), "heals not measured");
        assertTrue(c.getItem(30).is(Items.MACE));
        assertTrue(lore(c.getItem(30)).containsAll(List.of("Stun Slam ×3", "Pearl Mace ×1")));
        assertTrue(c.getItem(31).is(Items.TRIDENT));

        assertTrue(c.getItem(DossierChestLayout.STRENGTHS).is(Items.EMERALD));
        assertTrue(c.getItem(DossierChestLayout.WEAKNESSES).is(Items.REDSTONE));
        ItemStack book = c.getItem(DossierChestLayout.RECOMMENDATIONS);
        assertTrue(book.is(Items.BOOK));
        assertTrue(lore(book).get(0).startsWith("» "));
        assertTrue(lore(book).stream().allMatch(l -> l.length() <= 42), "lore is wrapped: " + lore(book));
        assertTrue(c.getItem(DossierChestLayout.CLOSE).is(Items.BARRIER));
    }

    @Test
    void starNamesTheTierInItsColour() {
        assertStar(OpenDossierPayloadTest.profile(C, 12, 0.72), "Tier MT3", 0xB794F2);
        // Too few fights: grey, whatever the Skill Score would give
        assertStar(OpenDossierPayloadTest.profile(C, 2, 0.72), "Tier UNRANKED (about MT3)", 0x77798A);
    }

    private static void assertStar(PlayerProfile p, String expected, int colour) {
        DossierView v = DossierView.of(p, PlayerReviewAnalyzer.analyze(p, C), C);
        ItemStack star = DossierChestLayout.fill(v, new ResolvableProfile(new GameProfile(p.uuid, p.name)))
                .getItem(DossierChestLayout.TIER);
        assertEquals(expected, name(star));
        var style = star.get(DataComponents.CUSTOM_NAME).getStyle();
        assertEquals(colour, style.getColor().getValue());
        assertFalse(style.isItalic(), "names are not italic");
    }

    @Test
    void nothingCanBeTakenMovedSwappedOrDropped() {
        Container c = display();
        List<ItemStack> before = snapshot(c);
        Inventory inventory = new Inventory(null);
        inventory.setItem(0, new ItemStack(Items.DIAMOND, 5));
        PvpChestMenu menu = new PvpChestMenu(1, inventory, c);
        assertEquals(PvpChestMenu.SIZE + 36, menu.slots.size());
        int hotbarSlot = PvpChestMenu.SIZE + 27;

        for (ClickType type : ClickType.values()) {
            for (int slot : new int[]{19, DossierChestLayout.HEAD, hotbarSlot, -999}) {
                for (int button : new int[]{0, 1, 2, 40}) menu.clicked(slot, button, type, null);
            }
        }
        assertTrue(menu.getCarried().isEmpty(), "nothing on the cursor");
        assertEquals(before.size(), c.getContainerSize());
        for (int i = 0; i < before.size(); i++) {
            assertTrue(ItemStack.matches(before.get(i), c.getItem(i)), "slot " + i + " changed");
        }
        assertTrue(ItemStack.matches(new ItemStack(Items.DIAMOND, 5), inventory.getItem(0)), "own items stay");
        assertTrue(menu.quickMoveStack(null, 19).isEmpty());
        assertTrue(menu.quickMoveStack(null, hotbarSlot).isEmpty());
        for (var slot : menu.slots) {
            assertFalse(slot.mayPickup(null));
            assertFalse(slot.mayPlace(new ItemStack(Items.STONE)));
        }
        assertFalse(menu.canDragTo(menu.slots.get(19)));
        assertFalse(menu.canTakeItemForPickAll(new ItemStack(Items.STONE), menu.slots.get(19)));
    }

    private static List<ItemStack> snapshot(Container c) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < c.getContainerSize(); i++) out.add(c.getItem(i).copy());
        return out;
    }
}
