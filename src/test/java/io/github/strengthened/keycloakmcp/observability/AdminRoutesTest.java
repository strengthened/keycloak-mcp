package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AdminRoutesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            /admin/realms                                                                    | /admin/realms
            /admin/serverinfo                                                                | /admin/serverinfo
            /admin/realms/acme                                                               | /admin/realms/{realm}
            /admin/realms/acme/users?search=*jdoe*&first=0&max=50                            | /admin/realms/{realm}/users
            /admin/realms/acme/users/0b2c1f9e-5d3a-4a51-9a87-2f7d4f1b6c11                    | /admin/realms/{realm}/users/{id}
            /admin/realms/acme/users/0b2c1f9e/role-mappings/realm                            | /admin/realms/{realm}/users/{id}/role-mappings/realm
            /admin/realms/acme/users/0b2c1f9e/groups                                         | /admin/realms/{realm}/users/{id}/groups
            /admin/realms/acme/users/profile                                                 | /admin/realms/{realm}/users/profile
            /admin/realms/acme/groups/9f1d/children                                          | /admin/realms/{realm}/groups/{id}/children
            /admin/realms/acme/roles/billing-admin/composites                                | /admin/realms/{realm}/roles/{id}/composites
            /admin/realms/acme/roles-by-id/77aa                                              | /admin/realms/{realm}/roles-by-id/{id}
            /admin/realms/acme/clients/5e2a/roles/viewer                                     | /admin/realms/{realm}/clients/{id}/roles/{id}
            /admin/realms/acme/clients/5e2a/protocol-mappers/models/1c3b                     | /admin/realms/{realm}/clients/{id}/protocol-mappers/models/{id}
            /admin/realms/acme/clients/5e2a/client-secret                                    | /admin/realms/{realm}/clients/{id}/client-secret
            /admin/realms/acme/clients/5e2a/service-account-user                             | /admin/realms/{realm}/clients/{id}/service-account-user
            /admin/realms/acme/client-scopes/42/scope-mappings/realm                         | /admin/realms/{realm}/client-scopes/{id}/scope-mappings/realm
            /admin/realms/acme/authentication/flows/my%20browser/executions                  | /admin/realms/{realm}/authentication/flows/{id}/executions
            /admin/realms/acme/authentication/required-actions/CONFIGURE_TOTP                | /admin/realms/{realm}/authentication/required-actions/{id}
            /admin/realms/acme/identity-provider/instances/google/mappers/8d                 | /admin/realms/{realm}/identity-provider/instances/{id}/mappers/{id}
            /admin/realms/acme/attack-detection/brute-force/users/0b2c                       | /admin/realms/{realm}/attack-detection/brute-force/users/{id}
            /admin/realms/acme/events?type=LOGIN&user=0b2c                                   | /admin/realms/{realm}/events
            /admin/realms/acme/admin-events                                                  | /admin/realms/{realm}/admin-events
            /admin/realms/acme/client-session-stats                                          | /admin/realms/{realm}/client-session-stats
            /admin/realms/acme/organizations/6a1e/members/0b2c/membership-type               | /admin/realms/{realm}/organizations/{id}/members/{id}/membership-type
            /realms/master/protocol/openid-connect/token                                     | /realms/{realm}/protocol/openid-connect/token
            /auth/admin/realms/acme/users/0b2c                                               | /admin/realms/{realm}/users/{id}
            """)
    void templates(String path, String template) {
        assertEquals(template, AdminRoutes.template(path));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "/", "/metrics", "not a path", "/realmsx/acme" })
    void pathsOutsideTheAdminApiAreOther(String path) {
        assertEquals("other", AdminRoutes.template(path));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/admin/realms/", "/admin/realms//" })
    void trailingSlashesAreIgnored(String path) {
        assertEquals("/admin/realms", AdminRoutes.template(path));
    }

    @ParameterizedTest
    @ValueSource(strings = { "acme", "users", "Ünïcode realm", "a/b" })
    void theRealmNeverAppears(String realm) {
        String template = AdminRoutes.template("/admin/realms/" + realm.replace("/", "%2F") + "/groups");
        assertEquals("/admin/realms/{realm}/groups", template);
    }
}
