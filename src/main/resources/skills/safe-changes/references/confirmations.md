# Tools that ask before they change anything

Each tool below asks the operator to confirm before it acts. All of them
except `createRealm` are refused for the `master` realm. Tell the operator
what the call removes or resets before you make it.

| Tool | What it removes or resets | Way back |
|---|---|---|
| `createRealm` | Nothing; adds a realm with Keycloak's default settings | `deleteRealm` |
| `deleteRealm` | The realm with all its users, clients, roles and groups | None |
| `deleteUser` | The user, their credentials and sessions | None; a new user gets a new id |
| `deleteClient` | The client; apps using it can no longer sign in | None; a new client gets a new secret |
| `deleteGroup` | The group and its subgroups; members lose the roles it granted | None |
| `deleteRealmRole` | The role, from every user and group that held it | None |
| `deleteClientRole` | The client role, from every user and group that held it | None |
| `addCompositeRole`, `assignClientRole`, `assignGroupRole`, `moveGroup` | Asks when the grant carries admin roles of `realm-management`; every holder or member gains them at once | Remove the composite, role or mapping, or move the group back |
| `getClientSecret` | Nothing; returns the client's live secret into the conversation | None; rotate it with `regenerateClientSecret` if it should not have been shown |
| `regenerateClientSecret` | The client's secret; apps using the old one fail to authenticate at once | None; give the apps the new secret |
| `assignRealmRole`, `addUserToGroup` | Asks when the grant carries admin roles of `realm-management`; the user gains them at once | `unassignRealmRole` or `removeUserFromGroup` |
| `deleteClientScope` | The scope, from every client that had it; its claims leave their tokens | None |
| `deleteClientScopeMapper` | The mapper; its claim leaves the tokens of every client using the scope | Add it again with `addClientScopeMapper` |
| `deleteClientMapper` | One client's own mapper; its claim leaves that client's tokens | Add it again with `addClientMapper` |
| `removeScopeMapping` | A role from the client's scope mappings; the client's tokens stop carrying it (unless fullScopeAllowed is on) | Add it again with `addScopeMapping` |
| `setRealmDefaultClientScope` | Which scopes new clients get; existing clients keep theirs | Set it back |
| `deleteIdentityProvider` | The provider and the users' links to it; it leaves the login page | None |
| `updateIdentityProvider` | Asks when the change disables an enabled provider, which stops every sign-in through it | Enable it again |
| `importIdentityProviderConfig` | Nothing; Keycloak fetches the URL from its own network | None needed |
| `reloadIdentityProviderKeys` | The cached signing keys; Keycloak fetches them again from the URL it shows | Fix the URL or the keys at the provider, then reload |
| `deleteIdentityProviderMapper` | The mapper; data it already wrote to users stays | Add it again with `addIdentityProviderMapper` |
| `deleteAuthenticationFlow` | The flow with its sub-flows and configs | Rebuild it, or copy it first with `copyAuthenticationFlow` |
| `deleteFlowExecution` | A step or sub-flow, with its steps and configs | Add it again |
| `deleteExecutionConfig` | A step's config; the step runs with its defaults | Set it again with `setExecutionConfig` |
| `bindRealmFlow` | Which flow every sign-in of that kind runs, at once | Bind the alias it returns |
| `setClientFlowOverride` | Which flow one client's sign-ins run | Set or clear the override again |
| `updateRequiredAction` | Asks when disabling an action or changing a default action; users without the matching credential may be unable to sign in | Set it back |
| `updateEventSettings` | Asks when the change stops recording events, removes a listener, or sets or lowers the admin event expiry, which deletes older admin events | Turn it back on; events not recorded meanwhile, and deleted admin events, are lost |
| `updateRealmGeneral`, `updateRealmLogin`, `updateRealmSessions`, `updateRealmTokens`, `setPasswordPolicy`, `updateBruteForce`, `updateRealmThemes`, `setUnmanagedAttributePolicy` | Always ask, listing each changed setting as old → new; the whole realm changes at once (disabling it stops every sign-in) | Set the old values from the question again |
| `addDefaultGroup`, `removeDefaultGroup` | Which groups users created from now on join; existing users keep theirs | Remove or add the group again |
| `updateSmtpSettings` | Always asks, listing each change as old → new; the password shows only as (none), (set) or (new). Wrong settings stop every email of the realm (password resets, verification) | Set the old values from the question again; a changed password must be given again |
| `clearSmtpSettings` | The realm's SMTP settings and stored password; Keycloak sends no email for the realm | Set them again with `updateSmtpSettings`, password included |
| `deleteUserCredential` | One credential of a user, such as a lost OTP device or passkey; a deleted password or only OTP device blocks that way of logging in | The user sets it up again |
| `linkUserFederatedIdentity` | Nothing; whoever signs in with the external account can sign in as the user | `unlinkUserFederatedIdentity` |
| `unlinkUserFederatedIdentity` | The user's link to an identity provider account; a user without a password or another link may be unable to sign in | Link the account again with `linkUserFederatedIdentity` |
| `revokeUserConsent` | A client's consent and offline tokens for one user; its refresh tokens stop working | The user signs in to the client and consents again |
| `clearAllLockouts` | Every brute-force lockout of the realm; during an attack the attacker can try again | None; lockouts build up again on failed logins |
| `updateOrganization` | Asks when disabling an organization: Keycloak skips it at sign-in, leaves it out of tokens and makes its managed members read-only | Enable it again |
| `removeOrganizationMember` | The membership; for a `MANAGED` member, Keycloak deletes the user account | Add an `UNMANAGED` member again with `addOrganizationMember`; a deleted account is gone |
| `setOrganizationMembershipType` | Asks when making a member `MANAGED`: Keycloak then deletes the account when the member is removed or the organization is deleted | Set the type back to `UNMANAGED` |
| `moveOrganizationGroup` | The group's place in the organization's tree; its subgroups and members move with it | Move the group back |
| `deleteOrganizationGroup` | The group and its subgroups; members stay users and organization members | Create the groups again and add the members back |
| `revokeOrganizationInvitation` | The invitation; its emailed link stops working | Invite the address again with `inviteOrganizationMember`, which sends a new email |
| `deleteOrganization` | The organization, its domains and links; Keycloak deletes the accounts of its `MANAGED` members, and `UNMANAGED` members stay users | Create it again and add the members back; deleted accounts are gone |
| `clearEvents` | Every stored event of one kind (login or admin) | None |
| `logoutUser` | All the user's sessions, including offline ones; older tokens stop working | None; the user signs in again |
| `logoutRealm` | Every session in the realm; every user and app must sign in again | None |
