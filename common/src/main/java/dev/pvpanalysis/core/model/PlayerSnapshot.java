package dev.pvpanalysis.core.model;

import java.util.List;

/** Player name and equipment (armour, hotbar, offhand) at the moment a fight starts. */
public record PlayerSnapshot(String name, List<ItemInfo> gear) {
}
