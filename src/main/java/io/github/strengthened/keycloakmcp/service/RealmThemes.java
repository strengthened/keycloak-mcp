package io.github.strengthened.keycloakmcp.service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.info.ThemeInfoRepresentation;

import io.quarkiverse.mcp.server.ToolCallException;

/**
 * Checks a realm's themes and locales after a change, since Keycloak 26.8.2 stores any theme name and any locale: a
 * missing login theme breaks the login page.
 */
public final class RealmThemes {

    static final List<String> TYPES = List.of("login", "account", "admin", "email");

    private RealmThemes() {
    }

    /**
     * Refuses an uninstalled theme, a supported locale the login theme lacks (every login theme's locales count for the
     * server default), a default locale that is not supported, and internationalization without a supported locale.
     *
     * @param installed the server info's themes by type
     * @param patch realm representation JSON field to new value; an empty theme or locale means the default
     */
    @SuppressWarnings("unchecked")
    public static void check(Map<String, List<ThemeInfoRepresentation>> installed, RealmRepresentation current,
            Map<String, Object> patch) {
        for (String type : TYPES) {
            String theme = (String) patch.get(type + "Theme");
            List<String> names = installed.getOrDefault(type, List.of()).stream().map(ThemeInfoRepresentation::getName)
                    .sorted().toList();
            if (!isEmpty(theme) && !names.contains(theme)) {
                throw refused("Unknown " + type + " theme " + theme + ". Installed: " + String.join(", ", names) + ".");
            }
        }
        String loginTheme = patch.containsKey("loginTheme") ? (String) patch.get("loginTheme") : current.getLoginTheme();
        List<String> supported = (patch.containsKey("supportedLocales") ? (List<String>) patch.get("supportedLocales")
                : current.getSupportedLocales() == null ? List.<String> of() : List.copyOf(current.getSupportedLocales()))
                .stream().sorted().toList();
        if (patch.containsKey("supportedLocales") || patch.containsKey("loginTheme")) {
            List<String> offered = installed.getOrDefault("login", List.of()).stream()
                    .filter(theme -> isEmpty(loginTheme) || theme.getName().equals(loginTheme))
                    .flatMap(theme -> theme.getLocales() == null ? Stream.<String> empty() : Arrays.stream(theme.getLocales()))
                    .filter(Objects::nonNull).distinct().sorted().toList();
            List<String> missing = supported.stream().filter(locale -> !offered.contains(locale)).toList();
            if (!missing.isEmpty()) {
                throw refused(isEmpty(loginTheme)
                        ? "No login theme has locale " + String.join(", ", missing) + ". Their locales: "
                                + String.join(", ", offered) + "."
                        : "Login theme " + loginTheme + " has no locale " + String.join(", ", missing) + ". Its locales: "
                                + String.join(", ", offered) + ".");
            }
        }
        String defaultLocale = patch.containsKey("defaultLocale") ? (String) patch.get("defaultLocale")
                : current.getDefaultLocale();
        if ((patch.containsKey("defaultLocale") || patch.containsKey("supportedLocales")) && !isEmpty(defaultLocale)
                && !supported.contains(defaultLocale)) {
            throw refused("Default locale " + defaultLocale + " is not a supported locale ("
                    + (supported.isEmpty() ? "none" : String.join(", ", supported)) + ").");
        }
        boolean internationalization = patch.containsKey("internationalizationEnabled")
                ? (Boolean) patch.get("internationalizationEnabled")
                : Boolean.TRUE.equals(current.isInternationalizationEnabled());
        if ((patch.containsKey("internationalizationEnabled") || patch.containsKey("supportedLocales"))
                && internationalization && supported.isEmpty()) {
            throw refused("Internationalization needs at least one supported locale.");
        }
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    private static ToolCallException refused(String message) {
        return new ToolCallException(message + " Nothing was changed.");
    }
}
