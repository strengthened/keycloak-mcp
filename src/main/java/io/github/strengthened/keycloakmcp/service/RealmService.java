package io.github.strengthened.keycloakmcp.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.WebApplicationException;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.userprofile.config.UPConfig.UnmanagedAttributePolicy;

import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.github.strengthened.keycloakmcp.model.RealmSummary;

@Singleton
public class RealmService {

    @Inject
    @Caller
    Keycloak keycloak;

    public List<RealmSummary> list() {
        return KeycloakErrors.call(() -> keycloak.realms().findAll().stream().map(RealmService::summary).toList());
    }

    public RealmDetail get(String realm) {
        return KeycloakErrors.call(() -> read(realm));
    }

    /** Like {@link #get}, but an unknown realm gives an empty result instead of Keycloak's 404. */
    public Optional<RealmDetail> find(String realm) {
        return KeycloakErrors.call(() -> {
            try {
                return Optional.of(read(realm));
            } catch (WebApplicationException e) {
                if (e.getResponse().getStatus() == 404) {
                    return Optional.empty();
                }
                throw e;
            }
        });
    }

    /** The Keycloak server's version, such as {@code 26.8.3}. */
    public String version() {
        return KeycloakErrors.call(() -> keycloak.serverInfo().getInfo().getSystemInfo().getVersion());
    }

    /** Realm names starting with {@code prefix}, sorted. */
    public List<String> namesStartingWith(String prefix) {
        return list().stream().map(RealmSummary::name).filter(name -> name.startsWith(prefix)).sorted().toList();
    }

    public RealmDetail create(String realm, String displayName, boolean enabled) {
        RealmRepresentation representation = new RealmRepresentation();
        representation.setRealm(realm);
        representation.setDisplayName(displayName);
        representation.setEnabled(enabled);
        KeycloakErrors.run(() -> keycloak.realms().create(representation));
        return get(realm);
    }

    public void delete(String realm) {
        KeycloakErrors.run(() -> keycloak.realm(realm).remove());
    }

    private RealmDetail read(String realm) {
        RealmResource resource = keycloak.realm(realm);
        RealmRepresentation representation = resource.toRepresentation();
        UnmanagedAttributePolicy policy = resource.users().userProfile().getConfiguration().getUnmanagedAttributePolicy();
        return detail(representation, policy == null ? null : policy.name());
    }

    static RealmSummary summary(RealmRepresentation realm) {
        return new RealmSummary(realm.getId(), realm.getRealm(), realm.getDisplayName(), isTrue(realm.isEnabled()));
    }

    /** {@code unmanagedAttributePolicy} comes from the realm's user profile, which the realm representation lacks. */
    static RealmDetail detail(RealmRepresentation realm, String unmanagedAttributePolicy) {
        return new RealmDetail(
                realm.getId(),
                realm.getRealm(),
                new RealmDetail.General(
                        realm.getDisplayName(),
                        realm.getDisplayNameHtml(),
                        isTrue(realm.isEnabled()),
                        realm.getSslRequired(),
                        isTrue(realm.isUserManagedAccessAllowed()),
                        isTrue(realm.isOrganizationsEnabled()),
                        isTrue(realm.isAdminPermissionsEnabled())),
                new RealmDetail.Login(
                        isTrue(realm.isRegistrationAllowed()),
                        isTrue(realm.isRegistrationEmailAsUsername()),
                        isTrue(realm.isEditUsernameAllowed()),
                        isTrue(realm.isResetPasswordAllowed()),
                        isTrue(realm.isRememberMe()),
                        isTrue(realm.isVerifyEmail()),
                        isTrue(realm.isLoginWithEmailAllowed()),
                        isTrue(realm.isDuplicateEmailsAllowed())),
                new RealmDetail.Sessions(
                        realm.getSsoSessionIdleTimeout(),
                        realm.getSsoSessionMaxLifespan(),
                        realm.getSsoSessionIdleTimeoutRememberMe(),
                        realm.getSsoSessionMaxLifespanRememberMe(),
                        realm.getClientSessionIdleTimeout(),
                        realm.getClientSessionMaxLifespan(),
                        realm.getOfflineSessionIdleTimeout(),
                        isTrue(realm.getOfflineSessionMaxLifespanEnabled()),
                        realm.getOfflineSessionMaxLifespan(),
                        realm.getClientOfflineSessionIdleTimeout(),
                        realm.getClientOfflineSessionMaxLifespan(),
                        realm.getAccessCodeLifespanLogin(),
                        realm.getAccessCodeLifespanUserAction()),
                new RealmDetail.Tokens(
                        realm.getDefaultSignatureAlgorithm(),
                        isTrue(realm.getRevokeRefreshToken()),
                        realm.getRefreshTokenMaxReuse(),
                        realm.getAccessTokenLifespan(),
                        realm.getAccessTokenLifespanForImplicitFlow(),
                        realm.getAccessCodeLifespan(),
                        realm.getOAuth2DeviceCodeLifespan(),
                        realm.getOAuth2DevicePollingInterval(),
                        realm.getActionTokenGeneratedByUserLifespan(),
                        realm.getActionTokenGeneratedByAdminLifespan()),
                realm.getPasswordPolicy(),
                new RealmDetail.BruteForce(
                        isTrue(realm.isBruteForceProtected()),
                        realm.getBruteForceStrategy() == null ? null : realm.getBruteForceStrategy().name(),
                        isTrue(realm.isPermanentLockout()),
                        realm.getMaxTemporaryLockouts(),
                        realm.getFailureFactor(),
                        realm.getWaitIncrementSeconds(),
                        realm.getMaxFailureWaitSeconds(),
                        realm.getMaxDeltaTimeSeconds(),
                        realm.getMinimumQuickLoginWaitSeconds(),
                        realm.getQuickLoginCheckMilliSeconds()),
                new RealmDetail.Themes(
                        theme(realm.getLoginTheme()),
                        theme(realm.getAccountTheme()),
                        theme(realm.getAdminTheme()),
                        theme(realm.getEmailTheme())),
                new RealmDetail.Localization(
                        isTrue(realm.isInternationalizationEnabled()),
                        realm.getSupportedLocales() == null ? List.of()
                                : realm.getSupportedLocales().stream().sorted().toList(),
                        realm.getDefaultLocale()),
                adminEventsExpiration(realm.getAttributes()),
                unmanagedAttributePolicy,
                realm.getDefaultGroups() == null ? List.of() : realm.getDefaultGroups().stream().sorted().toList(),
                RealmDetail.Smtp.of(realm.getSmtpServer()));
    }

    /** Keycloak stores a reset theme as an empty string; both mean the server default. */
    private static String theme(String name) {
        return name == null || name.isEmpty() ? null : name;
    }

    /** Keycloak keeps the admin event expiry (seconds) as a realm attribute, absent when no expiry is set. */
    static Long adminEventsExpiration(Map<String, String> attributes) {
        String value = attributes == null ? null : attributes.get("adminEventsExpiration");
        return value == null || value.isBlank() ? null : Long.valueOf(value);
    }

    private static boolean isTrue(Boolean value) {
        return Boolean.TRUE.equals(value);
    }
}
