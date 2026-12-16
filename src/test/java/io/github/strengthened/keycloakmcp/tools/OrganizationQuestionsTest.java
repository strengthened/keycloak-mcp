package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The member removal question, for both membership types; the admin API cannot make a MANAGED member. */
class OrganizationQuestionsTest {

    @Test
    void removingAnUnmanagedMemberKeepsTheAccount() {
        assertEquals("Remove user bob (1) from organization Acme (2) in realm acme? bob is an UNMANAGED member, so the"
                + " user account stays.",
                OrganizationTools.removalQuestion("user bob (1)", "bob", "organization Acme (2)", "acme",
                        "UNMANAGED"));
    }

    @Test
    void removingAManagedMemberDeletesTheAccount() {
        assertEquals("Remove user bob (1) from organization Acme (2) in realm acme? bob is a MANAGED member, so"
                + " Keycloak deletes the user account. Irreversible.",
                OrganizationTools.removalQuestion("user bob (1)", "bob", "organization Acme (2)", "acme", "MANAGED"));
    }

    @Test
    void deletingWithoutManagedMembersKeepsEveryAccount() {
        assertEquals("Delete organization Acme (2) in realm acme? It has 1 member, none MANAGED, so every member stays"
                + " a user. Linked identity providers are unlinked, not deleted. Irreversible.",
                OrganizationTools.deletionQuestion("organization Acme (2)", "acme", 1, 0));
    }

    @Test
    void deletingWithManagedMembersDeletesTheirAccounts() {
        assertEquals("Delete organization Acme (2) in realm acme? It has 3 members; Keycloak deletes the user accounts"
                + " of the 2 MANAGED ones, and the others stay users. Linked identity providers are unlinked, not"
                + " deleted. Irreversible.",
                OrganizationTools.deletionQuestion("organization Acme (2)", "acme", 3, 2));
        assertEquals("Delete organization Acme (2) in realm acme? It has 900 members; Keycloak deletes the user"
                + " accounts of the more than 500 MANAGED ones, and the others stay users. Linked identity providers"
                + " are unlinked, not deleted. Irreversible.",
                OrganizationTools.deletionQuestion("organization Acme (2)", "acme", 900, 501));
    }
}
