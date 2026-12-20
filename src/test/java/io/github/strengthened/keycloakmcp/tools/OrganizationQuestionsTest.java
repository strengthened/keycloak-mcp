package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The organization questions whose text depends on the membership type. */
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

    @Test
    void makingAMemberManagedArmsTheAccountDeletion() {
        assertEquals("Make user bob (1) a MANAGED member of organization Acme (2) in realm acme? Keycloak then deletes"
                + " the user account when bob is removed from the organization or the organization is deleted.",
                OrganizationTools.managedQuestion("user bob (1)", "bob", "organization Acme (2)", "acme"));
    }

    @Test
    void movingAGroupNamesTheDestination() {
        assertEquals("Move group /eng/backend of organization Acme (2) in realm acme under /ops? Its subgroups and"
                + " members move with it.",
                OrganizationTools.moveQuestion("/eng/backend", "/ops", "organization Acme (2)", "acme"));
        assertEquals("Move group /eng/backend of organization Acme (2) in realm acme to the top level? Its subgroups"
                + " and members move with it.",
                OrganizationTools.moveQuestion("/eng/backend", null, "organization Acme (2)", "acme"));
    }

    @Test
    void deletingAGroupCountsSubgroupsAndMembers() {
        assertEquals("Delete group /eng of organization Acme (2) in realm acme? It has 1 subgroup, deleted with it,"
                + " and 1 direct member, who stays a user. Irreversible.",
                OrganizationTools.groupDeletionQuestion("/eng", "organization Acme (2)", "acme", 1, 1));
        assertEquals("Delete group /eng of organization Acme (2) in realm acme? It has 3 subgroups, deleted with it,"
                + " and more than 500 direct members, who stay users. Irreversible.",
                OrganizationTools.groupDeletionQuestion("/eng", "organization Acme (2)", "acme", 3, 501));
        assertEquals("Delete group /eng of organization Acme (2) in realm acme? It has no subgroups and no direct"
                + " members. Irreversible.",
                OrganizationTools.groupDeletionQuestion("/eng", "organization Acme (2)", "acme", 0, 0));
    }
}
