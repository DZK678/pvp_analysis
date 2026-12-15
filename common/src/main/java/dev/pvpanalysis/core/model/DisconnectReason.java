package dev.pvpanalysis.core.model;

/** Why a player left the server in the middle of a fight. */
public enum DisconnectReason {
    SERVER_SHUTDOWN,
    /** Any disconnect decided by the server: /kick, ban, idling, flying, spam... */
    KICK,
    /** Connection lost: the server stopped hearing from the client or the socket broke. */
    TIMEOUT,
    MANUAL;

    /** @param key translation key of the disconnect message, or null for a plain text one */
    public static DisconnectReason fromKey(String key) {
        return switch (key) {
            case "multiplayer.disconnect.server_shutdown" -> SERVER_SHUTDOWN;
            // genericReason wraps network exceptions such as "Connection reset". A duplicate login is normally
            // the player coming back before the server noticed that the old connection is dead.
            case "disconnect.timeout", "disconnect.genericReason", "multiplayer.disconnect.duplicate_login" -> TIMEOUT;
            case "disconnect.endOfStream", "multiplayer.disconnect.generic" -> MANUAL;
            case null, default -> KICK;
        };
    }
}
