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
}
