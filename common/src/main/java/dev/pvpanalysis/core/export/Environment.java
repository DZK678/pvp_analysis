package dev.pvpanalysis.core.export;

/** What the mod runs on, for the metadata of a dataset. */
public record Environment(String modVersion, String loader, String loaderVersion, String minecraftVersion) {
}
