package io.github.strengthened.keycloakmcp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.info.ThemeInfoRepresentation;

import io.quarkiverse.mcp.server.ToolCallException;

class RealmThemesTest {

    static ThemeInfoRepresentation theme(String name, String... locales) {
        ThemeInfoRepresentation theme = new ThemeInfoRepresentation();
        theme.setName(name);
        theme.setLocales(locales);
        return theme;
    }

    /** Two login themes with different locales, one email theme. */
    static final Map<String, List<ThemeInfoRepresentation>> INSTALLED = Map.of(
            "login", List.of(theme("base", "en", "de"), theme("wide", "en", "de", "fr")),
            "email", List.of(theme("mail", "en")),
            "account", List.of(theme("acct")),
            "admin", List.of(theme("adm")));

    static RealmRepresentation realm(String loginTheme, String... supported) {
        RealmRepresentation realm = new RealmRepresentation();
        realm.setLoginTheme(loginTheme);
        realm.setSupportedLocales(supported.length == 0 ? null : Set.of(supported));
        return realm;
    }

    static Map<String, Object> patch(Object... pairs) {
        Map<String, Object> patch = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            patch.put((String) pairs[i], pairs[i + 1]);
        }
        return patch;
    }

    static String refusal(RealmRepresentation current, Map<String, Object> patch) {
        return assertThrows(ToolCallException.class, () -> RealmThemes.check(INSTALLED, current, patch)).getMessage();
    }

    @Test
    void installedThemesAndResetPass() {
        RealmThemes.check(INSTALLED, realm(null), patch("loginTheme", "wide", "emailTheme", "mail", "accountTheme", "",
                "adminTheme", "adm"));
    }

    @Test
    void unknownThemeListsTheInstalledOnes() {
        assertEquals("Unknown login theme nope. Installed: base, wide. Nothing was changed.",
                refusal(realm(null), patch("loginTheme", "nope")));
        assertEquals("Unknown email theme base. Installed: mail. Nothing was changed.",
                refusal(realm(null), patch("emailTheme", "base")));
    }

    @Test
    void localesMustBeShippedByTheLoginThemeAfterTheChange() {
        RealmThemes.check(INSTALLED, realm("base"), patch("loginTheme", "wide", "supportedLocales", List.of("fr")));
        assertEquals("Login theme base has no locale fr. Its locales: de, en. Nothing was changed.",
                refusal(realm("base"), patch("supportedLocales", List.of("en", "fr"))));
    }

    @Test
    void switchingTheLoginThemeChecksTheKeptLocales() {
        assertEquals("Login theme base has no locale fr. Its locales: de, en. Nothing was changed.",
                refusal(realm("wide", "en", "fr"), patch("loginTheme", "base")));
    }

    @Test
    void theDefaultThemeAllowsTheLocalesOfEveryLoginTheme() {
        RealmThemes.check(INSTALLED, realm(null), patch("supportedLocales", List.of("fr")));
        RealmThemes.check(INSTALLED, realm("base"), patch("loginTheme", "", "supportedLocales", List.of("fr")));
        assertEquals("No login theme has locale xx. Their locales: de, en, fr. Nothing was changed.",
                refusal(realm(null), patch("supportedLocales", List.of("xx"))));
    }

    @Test
    void defaultLocaleMustBeSupported() {
        assertEquals("Default locale fr is not a supported locale (de, en). Nothing was changed.",
                refusal(realm("wide", "en", "de"), patch("defaultLocale", "fr")));
        assertEquals("Default locale de is not a supported locale (en). Nothing was changed.",
                refusalWithDefault("de", patch("supportedLocales", List.of("en"))));
        RealmThemes.check(INSTALLED, realm("wide", "en", "de"), patch("defaultLocale", "de"));
        RealmThemes.check(INSTALLED, realm("wide", "en", "de"), patch("defaultLocale", ""));
    }

    String refusalWithDefault(String defaultLocale, Map<String, Object> patch) {
        RealmRepresentation current = realm("wide", "en", "de");
        current.setDefaultLocale(defaultLocale);
        return refusal(current, patch);
    }

    @Test
    void internationalizationNeedsASupportedLocale() {
        assertEquals("Internationalization needs at least one supported locale. Nothing was changed.",
                refusal(realm(null), patch("internationalizationEnabled", true)));
        RealmThemes.check(INSTALLED, realm(null), patch("internationalizationEnabled", true, "supportedLocales",
                List.of("en")));
    }
}
