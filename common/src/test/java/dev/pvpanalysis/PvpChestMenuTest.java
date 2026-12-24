package dev.pvpanalysis;

import com.mojang.authlib.GameProfile;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.mc.menu.DossierChestLayout;
import dev.pvpanalysis.mc.menu.PvpChestMenu;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PvpChestMenuTest {
    private static final PvpConfig C = new PvpConfig();
    private static final ResolvableProfile HEAD = new ResolvableProfile(new GameProfile(new UUID(0, 7), "Alex"));
    private static final int OVERALL = 45;
    private static final int CRYSTAL = 46;
    private static final int MACE = 47;
    private static final int SWORD = 52;
    private static final int SMP = 50;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Container display() {
        return DossierChestLayout.fill(KitDossiers.of(OpenDossierPayloadTest.profile(C, 12, 0.6), C, "overall"), HEAD);
    }

    /** Six crystal fights at MT3 level and two with a sword, a win and a loss. */
    private static PlayerProfile kitPlayer() {
        PlayerProfile p = KitStatsTest.player();
        KitStatsTest.add(p, CombatKit.CRYSTAL, 6, 0.72);
        KitStatsTest.add(p, CombatKit.SWORD, Outcome.WIN, 0.4, 1);
        KitStatsTest.add(p, CombatKit.SWORD, Outcome.LOSS, 0.4, 1);
        FightProcessor.recompute(p, C);
        return p;
    }

    private static PvpChestMenu kitMenu(String selected) {
        return new PvpChestMenu(1, new Inventory(null), KitDossiers.of(kitPlayer(), C, selected), HEAD);
    }

    private static void click(PvpChestMenu menu, int slot) {
        menu.clicked(slot, 0, ClickType.PICKUP, null);
    }

    private static boolean glints(ItemStack stack) {
        return stack.hasFoil();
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
        // Skill 600 is HT4, so the tab is compared with LT3
        assertEquals("Weaknesses (target LT3)", name(c.getItem(DossierChestLayout.WEAKNESSES)));
        ItemStack book = c.getItem(DossierChestLayout.RECOMMENDATIONS);
        assertTrue(book.is(Items.BOOK));
        assertEquals("Tips", name(book));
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
        ItemStack star = DossierChestLayout.fill(KitDossiers.of(p, C, "overall"), HEAD)
                .getItem(DossierChestLayout.TIER);
        assertEquals(expected, name(star));
        var style = star.get(DataComponents.CUSTOM_NAME).getStyle();
        assertEquals(colour, style.getColor().getValue());
        assertFalse(style.isItalic(), "names are not italic");
    }

    @Test
    void nothingCanBeTakenMovedSwappedOrDropped() {
        Inventory inventory = new Inventory(null);
        inventory.setItem(0, new ItemStack(Items.DIAMOND, 5));
        PvpChestMenu menu = new PvpChestMenu(1, inventory,
                KitDossiers.of(OpenDossierPayloadTest.profile(C, 12, 0.6), C, "overall"), HEAD);
        Container c = menu.display();
        List<ItemStack> before = snapshot(c);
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

    @Test
    void kitButtonsHaveFixedSlots() {
        PlayerProfile p = KitStatsTest.player();
        for (CombatKit kit : CombatKit.values()) KitStatsTest.add(p, kit, 1, 0.5);
        Container c = DossierChestLayout.fill(KitDossiers.of(p, C, "overall"), HEAD);
        Map<Integer, Item> items = Map.of(45, Items.COMPASS, 46, Items.END_CRYSTAL, 47, Items.MACE, 48, Items.TRIDENT,
                50, Items.TOTEM_OF_UNDYING, 51, Items.IRON_AXE, 52, Items.DIAMOND_SWORD);
        Map<Integer, String> names = Map.of(45, "Overall", 46, "Crystal", 47, "Mace", 48, "Spear", 50, "SMP",
                51, "Axe & Shield", 52, "Sword");
        items.forEach((slot, item) -> assertTrue(c.getItem(slot).is(item), "slot " + slot));
        names.forEach((slot, name) -> assertEquals(name, name(c.getItem(slot))));
        assertTrue(c.getItem(DossierChestLayout.CLOSE).is(Items.BARRIER));
        assertTrue(c.getItem(53).is(Items.BLACK_STAINED_GLASS_PANE));
        assertEquals(49, DossierChestLayout.CLOSE);
    }

    @Test
    void kitButtonsTellTierFightsAndConfidence() {
        Container c = DossierChestLayout.fill(KitDossiers.of(kitPlayer(), C, "overall"), HEAD);
        assertEquals(List.of("Tier: ≈MT3", "Fights: 6 valid", "Medium confidence"), lore(c.getItem(CRYSTAL)));
        assertEquals(List.of("Tier: UNRANKED (about HT5)", "Fights: 2 valid", "Low confidence"),
                lore(c.getItem(SWORD)));
        assertTrue(lore(c.getItem(OVERALL)).get(0).startsWith("Tier: ")
                && !lore(c.getItem(OVERALL)).get(0).contains("≈"), "the overall tier is exact");
        assertEquals("Fights: 8 valid", lore(c.getItem(OVERALL)).get(1));
        assertEquals("Selected", lore(c.getItem(OVERALL)).get(2), "and has no confidence");
        assertTrue(c.getItem(MACE).is(Items.GRAY_DYE));
        assertEquals("Mace", name(c.getItem(MACE)));
        List<String> mace = lore(c.getItem(MACE));
        assertEquals("No fights yet", mace.get(0));
        assertEquals("Counts when the mace does much of your damage",
                String.join(" ", mace.subList(1, mace.size())));
        assertTrue(mace.stream().allMatch(l -> l.length() <= 40), "wrapped: " + mace);
    }

    @Test
    void aRowTheTabDoesNotShowIsPlainGlass() {
        for (boolean spear : new boolean[]{true, false}) {
            PlayerProfile p = KitStatsTest.player();
            FightSample smp = KitStatsTest.add(p, CombatKit.SMP, Outcome.WIN, 0.5, 1);
            if (spear) smp.techniques = Map.of("spear_jab", 2);
            KitStatsTest.add(p, CombatKit.SWORD, 2, 0.5);
            p.techniqueTotals.putAll(Map.of("spear_jab", 2, "stun_slam", 1));
            FightProcessor.recompute(p, C);
            PvpChestMenu menu = new PvpChestMenu(1, new Inventory(null), KitDossiers.of(p, C, "overall"), HEAD);
            Container c = menu.display();
            List<ItemStack> overall = snapshot(c);
            assertTrue(c.getItem(28).is(Items.TOTEM_OF_UNDYING) && c.getItem(30).is(Items.MACE)
                    && c.getItem(31).is(Items.TRIDENT));

            click(menu, SMP);
            assertTrue(c.getItem(30).is(Items.GRAY_STAINED_GLASS_PANE), "no mace row on SMP");
            assertEquals(spear, c.getItem(31).is(Items.TRIDENT));
            assertEquals(!spear, c.getItem(31).is(Items.GRAY_STAINED_GLASS_PANE));
            click(menu, SWORD);
            assertTrue(c.getItem(28).is(Items.GRAY_STAINED_GLASS_PANE), "no totem row on Sword");
            click(menu, OVERALL);
            List<ItemStack> back = snapshot(c);
            for (int i = 0; i < back.size(); i++) {
                assertTrue(ItemStack.matches(overall.get(i), back.get(i)), "slot " + i);
            }
        }
    }

    @Test
    void onlyTheSelectedKitGlints() {
        for (String selected : List.of("overall", "crystal", "sword")) {
            Container c = kitMenu(selected).display();
            Map<String, Integer> slots = Map.of("overall", OVERALL, "crystal", CRYSTAL, "sword", SWORD);
            slots.forEach((key, slot) -> {
                // An end crystal glints by itself
                assertEquals(key.equals(selected), glints(c.getItem(slot)), key + " while " + selected + " is shown");
                assertEquals(key.equals(selected), lore(c.getItem(slot)).contains("Selected"), key);
            });
            assertFalse(glints(c.getItem(MACE)));
        }
    }

    @Test
    void clickSwitchesTheTabInPlaceAndBack() {
        PvpChestMenu menu = kitMenu("overall");
        Container display = menu.display();
        List<ItemStack> overall = snapshot(display);
        assertEquals("Fights: 8 valid, 7W / 1L / 0D", lore(display.getItem(DossierChestLayout.HEAD)).get(3));

        click(menu, CRYSTAL);
        assertSame(display, menu.display(), "the same container");
        assertSame(display, menu.getSlot(CRYSTAL).container);
        assertEquals("Tier ≈MT3", name(display.getItem(DossierChestLayout.TIER)));
        assertEquals("Medium confidence", lore(display.getItem(DossierChestLayout.TIER)).get(0));
        List<String> head = lore(display.getItem(DossierChestLayout.HEAD));
        assertEquals(List.of("Kit: Crystal", "Tier: ≈MT3, medium confidence", "Skill Score: 720 / 1000",
                "Elo (overall): 1100 (peak 1150)", "Fights: 6 valid, 6W / 0L / 0D"), head);

        menu.clicked(SWORD, 1, ClickType.PICKUP, null); // right click works too
        assertEquals("Tier UNRANKED (about HT5)", name(display.getItem(DossierChestLayout.TIER)));
        click(menu, SWORD);
        assertTrue(lore(display.getItem(SWORD)).contains("Selected"), "already shown");
        click(menu, OVERALL);
        List<ItemStack> back = snapshot(display);
        for (int i = 0; i < back.size(); i++) {
            assertTrue(ItemStack.matches(overall.get(i), back.get(i)), "slot " + i + " after switching back");
        }
        assertTrue(menu.getCarried().isEmpty());
    }

    @Test
    void everyOtherClickOnTheKitButtonsIsIgnored() {
        PvpChestMenu menu = kitMenu("overall");
        List<ItemStack> before = snapshot(menu.display());
        for (ClickType type : ClickType.values()) {
            for (int button : new int[]{0, 1, 2, 8, 40}) {
                if (type == ClickType.PICKUP && button <= 1) continue;
                for (int slot : new int[]{OVERALL, CRYSTAL, SWORD}) menu.clicked(slot, button, type, null);
            }
            // No fights with these, and glass
            for (int slot : new int[]{MACE, 48, 50, 51, 53}) {
                for (int button : new int[]{0, 1}) menu.clicked(slot, button, type, null);
            }
        }
        List<ItemStack> after = snapshot(menu.display());
        for (int i = 0; i < before.size(); i++) assertTrue(ItemStack.matches(before.get(i), after.get(i)), "slot " + i);
        assertTrue(menu.getCarried().isEmpty());
        assertFalse(menu.getSlot(CRYSTAL).mayPickup(null));
    }

    @Test
    void noRawKeysOnAnyTab() {
        KitDossiers d = KitDossiers.of(OpenDossierPayloadTest.veteran(), C, "overall");
        for (int tab : new int[]{45, 46, 47, 48, 50, 51, 52}) {
            PvpChestMenu menu = new PvpChestMenu(1, new Inventory(null), d, HEAD);
            click(menu, tab);
            for (ItemStack stack : snapshot(menu.display())) {
                if (!stack.has(DataComponents.CUSTOM_NAME) || stack.is(Items.PLAYER_HEAD)) continue;
                String text = name(stack) + lore(stack);
                assertFalse(text.contains("_") || text.contains("pvp.analysis"), "raw key: " + text);
            }
        }
    }

    private static List<ItemStack> snapshot(Container c) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < c.getContainerSize(); i++) out.add(c.getItem(i).copy());
        return out;
    }
}
