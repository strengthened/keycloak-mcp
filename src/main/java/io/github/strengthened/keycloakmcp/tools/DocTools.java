package io.github.strengthened.keycloakmcp.tools;

import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Pattern;

import io.github.strengthened.keycloakmcp.docs.DocsService;
import io.github.strengthened.keycloakmcp.model.DocTopics;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;

@Singleton
public class DocTools {

    /** A release-like version, so no argument reaches a docs URL unchecked. */
    static final String VERSION = "^\\d+(\\.\\d+){1,2}([.-][A-Za-z0-9.-]+)?$";
    static final String VERSION_MESSAGE = "must be a Keycloak version such as 26.8.2";
    static final String VERSION_ARG = "Keycloak version whose docs to read, such as 26.8.2; default the connected server's";

    @Inject
    DocsService docs;

    @Tool(description = "List the Keycloak documentation topics (AsciiDoc files from the keycloak/keycloak repository) of the connected server's release, or of another version: path, set and size of each. The answer names docsTag, the release tag the docs come from; exactMatch false means the version has no tag of its own and the newest tag of its minor is used.")
    DocTopics listDocs(
            @ToolArg(description = "Words that every returned path contains, ignoring case, such as 'authentication flows'; omit for every topic") Optional<String> query,
            @ToolArg(description = VERSION_ARG) Optional<@Pattern(regexp = VERSION, message = VERSION_MESSAGE) String> version) {
        return docs.listDocs(query.orElse(null), version.orElse(null));
    }
}
