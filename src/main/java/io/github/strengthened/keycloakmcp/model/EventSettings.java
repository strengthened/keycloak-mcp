package io.github.strengthened.keycloakmcp.model;

import java.util.List;

/**
 * A realm's event settings as the admin console's events tab shows them. {@code adminEventsExpiration} (seconds) is
 * null when admin events are kept forever.
 */
public record EventSettings(
        boolean eventsEnabled,
        Long eventsExpiration,
        List<String> eventsListeners,
        List<String> enabledEventTypes,
        Boolean adminEventsEnabled,
        Boolean adminEventsDetailsEnabled,
        Long adminEventsExpiration) {
}
